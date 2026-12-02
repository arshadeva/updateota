package id.oscarmandala.otacix.data

import android.content.Context
import id.oscarmandala.otacix.ui.ThemeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.util.Calendar

/** Penyimpanan lokal sederhana (SharedPreferences + JSON). Tanpa login, semua data di perangkat. */
class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences("otacix", Context.MODE_PRIVATE)
    private val _db = MutableStateFlow(load())
    val db: StateFlow<Db> = _db

    // ---- pengaturan terpisah dari Db (tidak ikut file cadangan, supaya kunci API tidak bocor) ----
    private val _lockLyrics = MutableStateFlow(sp.getBoolean("lock_lyrics", false))
    val lockLyrics: StateFlow<Boolean> = _lockLyrics
    fun setLockLyrics(v: Boolean) { _lockLyrics.value = v; sp.edit().putBoolean("lock_lyrics", v).apply() }

    // ---- Dynamic Island (jendela melayang di atas aplikasi lain) ----
    private val _island = MutableStateFlow(sp.getBoolean("island", false))
    val island: StateFlow<Boolean> = _island
    fun setIsland(v: Boolean) { _island.value = v; sp.edit().putBoolean("island", v).apply() }

    /** Tinggi posisi pulau: 0 = paling atas, 1 = tengah, 2 = agak turun (menyesuaikan letak kamera depan). */
    private val _islandY = MutableStateFlow(sp.getInt("island_y", 1))
    val islandY: StateFlow<Int> = _islandY
    fun setIslandY(v: Int) { _islandY.value = v; sp.edit().putInt("island_y", v).apply() }

    // ---- tema tampilan (0 Liquid Glass, 1 Komik, 2 Neon, 3 Senja) ----
    private val _theme = MutableStateFlow(sp.getInt("theme", 0))
    val theme: StateFlow<Int> = _theme
    fun setTheme(i: Int) { _theme.value = i; ThemeState.set(i); sp.edit().putInt("theme", i).apply() }

    // ---- kualitas audio streaming: 0 hemat, 1 normal, 2 tertinggi ----
    private val _quality = MutableStateFlow(sp.getInt("quality", 1))
    val quality: StateFlow<Int> = _quality
    fun setQuality(q: Int) { _quality.value = q; sp.edit().putInt("quality", q).apply(); Yt.clearStreams() }

    // ---- Jam bareng (playlist bersama): server relay + identitas perangkat ----
    var relayUrl: String
        get() = sp.getString("relay_url", DEFAULT_RELAY).orEmpty().ifBlank { DEFAULT_RELAY }
        set(v) { sp.edit().putString("relay_url", v.trim().trimEnd('/')).apply() }

    val uid: String
        get() = sp.getString("uid", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(10).also { sp.edit().putString("uid", it).apply() }

    fun prefString(key: String): String? = sp.getString(key, null)
    fun putPrefString(key: String, v: String?) { sp.edit().apply { if (v == null) remove(key) else putString(key, v) }.apply() }

    val removeBgKey: String get() = sp.getString("removebg_key", "").orEmpty()
    fun setRemoveBgKey(k: String) { sp.edit().putString("removebg_key", k.trim()).apply() }

    private fun load(): Db = try {
        sp.getString("db", null)?.let { Db.from(JSONObject(it)) } ?: Db()
    } catch (e: Exception) {
        Db()
    }

    fun update(f: (Db) -> Db) {
        val n = f(_db.value)
        _db.value = n
        sp.edit().putString("db", n.toJson().toString()).apply()
    }

    // ---- riwayat & streak ----
    fun recordPlay(t: Track) = update { d ->
        val now = System.currentTimeMillis()
        val old = d.history.firstOrNull { it.track.id == t.id }
        val rest = d.history.filter { it.track.id != t.id }
        val h = (listOf(Played(t, (old?.n ?: 0) + 1, now)) + rest).take(200)
        d.copy(history = h, plays = d.plays + 1, days = d.days + dayKey(Calendar.getInstance()))
    }

    // ---- suka ----
    fun isLiked(d: Db, id: String) = d.liked.any { it.id == id }
    fun toggleLike(t: Track) = update { d ->
        if (d.liked.any { it.id == t.id }) d.copy(liked = d.liked.filter { it.id != t.id })
        else d.copy(liked = listOf(t) + d.liked)
    }

    // ---- playlist ----
    fun addPlaylist(name: String): String {
        val id = "pl" + System.currentTimeMillis().toString(36)
        update { it.copy(playlists = it.playlists + Playlist(id, name.trim().ifEmpty { "Playlist baru" }, emptyList())) }
        return id
    }
    /** Membuat playlist baru berisi [tracks] (tanpa duplikat) dan mengembalikan id-nya. */
    fun addPlaylistWithTracks(name: String, tracks: List<Track>): String {
        val id = "pl" + System.currentTimeMillis().toString(36)
        update { it.copy(playlists = it.playlists + Playlist(id, name.trim().ifEmpty { "Playlist impor" }, tracks.distinctBy { t -> t.id })) }
        return id
    }
    fun renamePlaylist(id: String, name: String) = update { d ->
        d.copy(playlists = d.playlists.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }) else it })
    }
    fun deletePlaylist(id: String) = update { d -> d.copy(playlists = d.playlists.filter { it.id != id }) }
    fun addToPlaylist(pid: String, t: Track) = update { d ->
        d.copy(playlists = d.playlists.map {
            if (it.id == pid && it.tracks.none { x -> x.id == t.id }) it.copy(tracks = it.tracks + t) else it
        })
    }
    fun removeFromPlaylist(pid: String, index: Int) = update { d ->
        d.copy(playlists = d.playlists.map {
            if (it.id == pid) it.copy(tracks = it.tracks.filterIndexed { i, _ -> i != index }) else it
        })
    }

    /** Menambahkan lagu lokal (file di perangkat) ke playlist tetap "Lokal & Lossless". */
    fun addLocalTracks(tracks: List<Track>) = update { d ->
        val exist = d.playlists.firstOrNull { it.id == LOCAL_PLAYLIST }
        if (exist == null) d.copy(playlists = d.playlists + Playlist(LOCAL_PLAYLIST, "Lokal & Lossless", tracks.distinctBy { it.id }))
        else d.copy(playlists = d.playlists.map {
            if (it.id == LOCAL_PLAYLIST) it.copy(tracks = it.tracks + tracks.filter { n -> it.tracks.none { o -> o.id == n.id } }.distinctBy { n -> n.id }) else it
        })
    }

    // ---- lain-lain ----
    fun pushRecent(q: String) = update { d -> d.copy(recent = (listOf(q) + d.recent.filter { it != q }).take(8)) }
    fun setName(n: String) = update { it.copy(name = n.trim()) }
    fun setPerf(p: Int) = update { it.copy(perf = p) }

    fun exportJson(): String = _db.value.toJson().toString(2)
    fun importJson(s: String): Boolean = try {
        val d = Db.from(JSONObject(s))
        update { d }
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val LOCAL_PLAYLIST = "plocal"
        const val DEFAULT_RELAY = "https://ntfy.sh"
        fun dayKey(c: Calendar) = String.format("%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))

        fun streak(days: Set<String>): Int {
            val c = Calendar.getInstance()
            if (dayKey(c) !in days) c.add(Calendar.DAY_OF_MONTH, -1)
            var n = 0
            while (dayKey(c) in days) { n++; c.add(Calendar.DAY_OF_MONTH, -1) }
            return n
        }
    }
}
