package id.oscarmandala.otacix.data

import android.content.Context
import id.oscarmandala.otacix.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class ChatMsg(val id: String, val uid: String, val name: String, val text: String, val t: Long)

data class RoomState(
    val id: String,
    val name: String,
    val host: Boolean,
    val tracks: List<Track> = emptyList(),
    val chat: List<ChatMsg> = emptyList(),
    val members: Map<String, String> = emptyMap(),   // uid -> nama, yang terlihat sejak terhubung
    val connected: Boolean = false,
    val sync: Boolean = true,
)

/**
 * "Jam bareng": playlist bersama. Perangkat dalam satu ruang memutar lagu yang sama secara otomatis dan bisa saling chat.
 * Tanpa server sendiri: pesan lewat relay publik berbasis topik (bawaan ntfy.sh, bisa diganti di Kamu ▸ Jam bareng).
 * Kode ruang = nama topik, jadi siapa pun yang tahu kodenya bisa masuk. Pesan tidak dienkripsi.
 * Audio TIDAK dikirim: tiap perangkat memutar lagunya sendiri, hanya perintah (lagu, posisi, putar/jeda) yang disinkronkan.
 */
class JamManager(private val ctx: Context, private val store: Store, private val player: PlayerController) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wsClient = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).connectTimeout(15, TimeUnit.SECONDS).build()
    private val pubClient = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS).build()

    private val _state = MutableStateFlow<RoomState?>(null)
    val state: StateFlow<RoomState?> = _state

    private var ws: WebSocket? = null
    private var generation = 0
    private var backoff = 2000L
    private var lastId: String? = null
    private var joinStart = 0L
    private var suppressUntil = 0L
    private var debounceJob: Job? = null
    private var pendingState: JSONObject? = null
    private var needPublishList = false
    private var lastHostReply = 0L
    private var plVersion = 0L
    private var plParts = arrayOfNulls<JSONArray>(0)

    private val me: String get() = store.uid
    private val myName: String get() = store.db.value.name.ifBlank { "Pendengar" }

    // ------------------------------------------------------------------ API untuk UI

    fun eligible(t: Track) = !isItunesId(t.id) && !LocalAudio.isLocal(t.id)

    fun create(name: String, tracks: List<Track>): String {
        leave()
        val id = randomId()
        val list = tracks.filter { eligible(it) }.map { fix(it) }.distinctBy { it.id }.take(MAX_TRACKS)
        _state.value = RoomState(id, name.ifBlank { "Jam bareng" }, host = true, tracks = list)
        lastId = null; joinStart = System.currentTimeMillis(); needPublishList = true
        persist(); hook(); connect()
        return id
    }

    fun join(code: String): Boolean {
        val id = parseCode(code) ?: return false
        if (_state.value?.id == id) return true
        leave()
        _state.value = RoomState(id, "Jam bareng", host = false)
        lastId = null; joinStart = System.currentTimeMillis(); needPublishList = false
        persist(); hook(); connect()
        return true
    }

    fun leave() {
        generation++
        runCatching { ws?.close(1000, "bye") }
        ws = null
        debounceJob?.cancel()
        pendingState = null
        plVersion = 0L; plParts = arrayOfNulls(0)
        player.onLocalChange = null
        _state.value = null
        store.putPrefString(PREF, null)
    }

    fun restore() {
        val raw = store.prefString(PREF) ?: return
        runCatching {
            val o = JSONObject(raw)
            val tracks = o.optJSONArray("tracks")?.let { a -> (0 until a.length()).mapNotNull { rowToTrack(a.optJSONArray(it)) } }.orEmpty()
            val chat = o.optJSONArray("chat")?.let { a ->
                (0 until a.length()).map { i ->
                    val c = a.getJSONObject(i)
                    ChatMsg(c.getString("id"), c.optString("u"), c.optString("n"), c.optString("x"), c.optLong("t"))
                }
            }.orEmpty()
            _state.value = RoomState(o.getString("id"), o.optString("name", "Jam bareng"), o.optBoolean("host"), tracks, chat, sync = o.optBoolean("sync", true))
            lastId = o.optString("last").ifEmpty { null }
            joinStart = System.currentTimeMillis()
            hook(); connect()
        }
    }

    fun setSync(v: Boolean) {
        mutate { it.copy(sync = v) }
        persist()
        if (v) publishHello()
    }

    fun sendChat(text: String) {
        val t = text.trim().take(500)
        if (t.isEmpty() || _state.value == null) return
        val m = ChatMsg(randomId(), me, myName, t, System.currentTimeMillis())
        addChat(m)
        publish(JSONObject().put("k", "ch").put("id", m.id).put("u", me).put("n", myName).put("x", t).put("t", m.t), cache = true)
    }

    fun addTrack(t: Track): Boolean {
        val st = _state.value ?: return false
        if (!eligible(t)) return false
        if (st.tracks.any { it.id == t.id } || st.tracks.size >= MAX_TRACKS) return false
        mutate { it.copy(tracks = it.tracks + fix(t)) }
        persist()
        publish(JSONObject().put("k", "add").put("u", me).put("n", myName).put("r", trackToRow(t)), cache = true)
        return true
    }

    /** Tautan + kode untuk dibagikan. */
    fun shareText(): String {
        val st = _state.value ?: return ""
        return "Gabung Jam \"${st.name}\" di Otacix!\n" +
            "Kode: ${displayCode(st.id)}\n" +
            "Tautan: ${linkOf(st.id)}\n" +
            "(Buka tautan di HP yang sudah ada Otacix, atau masukkan kode di Pustaka ▸ Gabung Jam)"
    }

    // ------------------------------------------------------------------ koneksi

    private fun hook() {
        player.onLocalChange = { kind -> onLocal(kind) }
    }

    private fun connect() {
        val st = _state.value ?: return
        runCatching { ws?.cancel() }
        val gen = ++generation
        val since = lastId ?: "all"
        val req = try {
            Request.Builder().url("${store.relayUrl}/otacix-${st.id}/ws?since=$since").build()
        } catch (e: Exception) { return }
        ws = wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                scope.launch {
                    if (gen != generation) return@launch
                    backoff = 2000L
                    mutate { it.copy(connected = true) }
                    if (needPublishList) { needPublishList = false; publishPlaylist() }
                    publishHello()
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch { if (gen == generation) onEvent(text) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { lost(gen) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { lost(gen) }
        })
    }

    private fun lost(gen: Int) {
        scope.launch {
            if (gen != generation || _state.value == null) return@launch
            mutate { it.copy(connected = false) }
            val wait = backoff
            backoff = (backoff * 2).coerceAtMost(30_000L)
            delay(wait)
            if (gen == generation && _state.value != null) connect()
        }
    }

    private fun publish(o: JSONObject, cache: Boolean) {
        val st = _state.value ?: return
        val body = o.toString().toRequestBody("text/plain; charset=utf-8".toMediaType())
        val url = "${store.relayUrl}/otacix-${st.id}"
        scope.launch(Dispatchers.IO) {
            runCatching {
                val rb = Request.Builder().url(url).post(body)
                if (!cache) rb.header("Cache", "no")
                pubClient.newCall(rb.build()).execute().close()
            }
        }
    }

    private fun publishHello() {
        publish(JSONObject().put("k", "hi").put("u", me).put("n", myName), cache = false)
    }

    private fun publishPlaylist() {
        val st = _state.value ?: return
        if (!st.host) return
        val v = System.currentTimeMillis()
        val chunks = st.tracks.chunked(CHUNK)
        if (chunks.isEmpty()) {
            publish(JSONObject().put("k", "pl").put("u", me).put("v", v).put("i", 0).put("c", 1).put("nm", st.name).put("t", JSONArray()), cache = true)
            return
        }
        chunks.forEachIndexed { i, part ->
            val arr = JSONArray()
            part.forEach { arr.put(trackToRow(it)) }
            publish(JSONObject().put("k", "pl").put("u", me).put("v", v).put("i", i).put("c", chunks.size).put("nm", st.name).put("t", arr), cache = true)
        }
    }

    private fun publishState() {
        val st = _state.value ?: return
        val p = player.ui.value
        val t = p.track ?: return
        if (st.tracks.none { it.id == t.id }) return   // lagu di luar daftar Jam tidak disinkronkan
        publish(
            JSONObject().put("k", "st").put("u", me).put("n", myName).put("ti", t.id)
                .put("pos", player.positionMs()).put("pl", if (p.playing || p.buffering) 1 else 0).put("at", System.currentTimeMillis()),
            cache = false,
        )
    }

    // ------------------------------------------------------------------ pesan masuk

    private fun onEvent(text: String) {
        val ev = try { JSONObject(text) } catch (e: Exception) { return }
        if (ev.optString("event") != "message") return
        ev.optString("id").takeIf { it.isNotEmpty() }?.let { lastId = it }
        val timeMs = ev.optLong("time") * 1000L
        val p = try { JSONObject(ev.optString("message")) } catch (e: Exception) { return }
        handle(p, timeMs)
    }

    private fun handle(p: JSONObject, timeMs: Long) {
        val st = _state.value ?: return
        val k = p.optString("k")
        val u = p.optString("u")
        val history = timeMs < joinStart - 3000L
        if (u.isNotEmpty() && u != me && !history) {
            val n = p.optString("n").ifBlank { "Pendengar" }
            if (st.members[u] != n) mutate { it.copy(members = it.members + (u to n)) }
        }
        if (k != "ch" && u == me) return
        when (k) {
            "hi" -> if (!history && st.host && System.currentTimeMillis() - lastHostReply > 12_000L) {
                lastHostReply = System.currentTimeMillis()
                publishPlaylist()
                scope.launch { delay(600); publishState() }
            }
            "pl" -> if (!st.host) onPlaylistChunk(p)
            "st" -> if (!history) applyRemote(p)
            "ch" -> addChat(ChatMsg(p.optString("id").ifEmpty { randomId() }, u, p.optString("n"), p.optString("x"), p.optLong("t", timeMs)))
            "add" -> rowToTrack(p.optJSONArray("r"))?.let { t ->
                if (st.tracks.none { it.id == t.id } && st.tracks.size < MAX_TRACKS) { mutate { it.copy(tracks = it.tracks + t) }; persist() }
            }
        }
    }

    private fun onPlaylistChunk(p: JSONObject) {
        val v = p.optLong("v")
        if (v < plVersion) return
        val c = p.optInt("c", 1).coerceIn(1, 20)
        if (v > plVersion || plParts.size != c) { plVersion = v; plParts = arrayOfNulls(c) }
        val i = p.optInt("i")
        if (i !in 0 until c) return
        plParts[i] = p.optJSONArray("t") ?: JSONArray()
        if (plParts.any { it == null }) return
        val list = ArrayList<Track>()
        plParts.forEach { a -> if (a != null) for (j in 0 until a.length()) rowToTrack(a.optJSONArray(j))?.let { list += it } }
        val nm = p.optString("nm").ifBlank { "Jam bareng" }
        mutate { it.copy(name = nm, tracks = list.distinctBy { t -> t.id }) }
        persist()
        pendingState?.let { s -> pendingState = null; applyRemote(s) }
    }

    private fun applyRemote(p: JSONObject) {
        val st = _state.value ?: return
        if (!st.sync) return
        val now = System.currentTimeMillis()
        val at = p.optLong("at", now)
        val playing = p.optInt("pl") == 1
        if (playing && now - at > 90_000L) return          // pesan lama, abaikan
        if (st.tracks.isEmpty()) { pendingState = p; return }
        val ti = p.optString("ti")
        val idx = st.tracks.indexOfFirst { it.id == ti }
        if (idx < 0) return
        val base = p.optLong("pos")
        val target = if (playing) base + (now - at).coerceIn(0L, 120_000L) else base
        suppressUntil = now + 1800L
        val cur = player.ui.value.track?.id
        if (cur != ti) {
            player.playAt(st.tracks, idx, target, playing)
        } else {
            if (abs(player.positionMs() - target) > 2500L) player.seekTo(target)
            player.setPlaying(playing)
        }
    }

    // ------------------------------------------------------------------ perubahan lokal -> kirim

    private fun onLocal(kind: String) {
        val st = _state.value ?: return
        if (!st.sync || !st.connected) return
        if (System.currentTimeMillis() < suppressUntil) return
        if (kind == "auto" && !st.host) return             // pindah lagu otomatis: cukup host yang mengabarkan
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(if (kind == "seek") 600L else 350L)
            publishState()
        }
    }

    // ------------------------------------------------------------------ util

    private fun addChat(m: ChatMsg) {
        val st = _state.value ?: return
        if (m.text.isBlank() || st.chat.any { it.id == m.id }) return
        mutate { it.copy(chat = (it.chat + m).sortedBy { c -> c.t }.takeLast(150)) }
        persist()
    }

    private fun mutate(f: (RoomState) -> RoomState) {
        val s = _state.value ?: return
        _state.value = f(s)
    }

    private fun persist() {
        val st = _state.value ?: return
        val o = JSONObject().put("id", st.id).put("name", st.name).put("host", st.host).put("sync", st.sync)
            .put("tracks", JSONArray().also { a -> st.tracks.forEach { a.put(trackToRow(it)) } })
            .put("chat", JSONArray().also { a -> st.chat.forEach { c -> a.put(JSONObject().put("id", c.id).put("u", c.uid).put("n", c.name).put("x", c.text).put("t", c.t)) } })
        lastId?.let { o.put("last", it) }
        store.putPrefString(PREF, o.toString())
    }

    private fun fix(t: Track) = t.copy(cover = coverOf(t.id), src = null)

    companion object {
        private const val PREF = "jam"
        const val MAX_TRACKS = 100
        private const val CHUNK = 20
        private const val ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"

        fun coverOf(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        fun randomId(): String = (1..10).map { ALPHABET.random() }.joinToString("")
        fun displayCode(id: String) = id.uppercase().chunked(5).joinToString("-")
        fun linkOf(id: String) = "otacix://jam/$id"

        /** Menerima tautan (otacix://jam/xxxx), kode (ABCDE-FGHJK), atau id mentah. */
        fun parseCode(input: String): String? {
            val s = input.trim().lowercase().substringBefore('?').substringAfterLast('/').replace("-", "").replace(" ", "")
            return s.takeIf { it.length == 10 && it.all { c -> c in ALPHABET || c in '0'..'9' || c in 'a'..'z' } }
        }

        private fun trackToRow(t: Track): JSONArray = JSONArray().put(t.id).put(t.title).put(t.artist).put(t.dur)

        private fun rowToTrack(a: JSONArray?): Track? {
            if (a == null) return null
            val id = a.optString(0)
            if (id.isEmpty()) return null
            return Track(id, a.optString(1), a.optString(2), a.optInt(3), coverOf(id))
        }
    }
}
