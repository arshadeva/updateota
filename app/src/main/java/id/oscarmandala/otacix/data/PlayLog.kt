package id.oscarmandala.otacix.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Catatan pemutaran per segmen (dasar fitur Warp). Disimpan sebagai file baris-JSON di penyimpanan internal,
 * terpisah dari data utama supaya tidak memberatkan SharedPreferences.
 * t = waktu (ms), sec = detik yang benar-benar didengar, play = true bila segmen ini membuat lagu dihitung sebagai 1 putaran (>= 30 dtk).
 */
data class PlayEv(val t: Long, val id: String, val title: String, val artist: String, val cover: String, val trackDur: Int, val sec: Int, val play: Boolean)

object PlayLog {
    private val io = Executors.newSingleThreadExecutor()
    private val lock = Any()
    private fun file(ctx: Context) = File(ctx.filesDir, "playlog.jsonl")

    fun add(ctx: Context, t: Track, sec: Int, play: Boolean) {
        if (sec <= 0 || t.id.isEmpty()) return
        val line = JSONObject().put("t", System.currentTimeMillis()).put("i", t.id).put("n", t.title).put("a", t.artist)
            .put("c", t.cover).put("d", t.dur).put("s", sec).put("p", if (play) 1 else 0).toString()
        val app = ctx.applicationContext
        io.execute { synchronized(lock) { runCatching { file(app).appendText(line + "\n") } } }
    }

    fun read(ctx: Context): List<PlayEv> = synchronized(lock) {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        val out = ArrayList<PlayEv>()
        runCatching {
            f.forEachLine { l ->
                if (l.isNotBlank()) runCatching {
                    val o = JSONObject(l)
                    out += PlayEv(o.getLong("t"), o.getString("i"), o.optString("n"), o.optString("a"), o.optString("c"), o.optInt("d"), o.optInt("s"), o.optInt("p") == 1)
                }
            }
        }
        out
    }

    fun clear(ctx: Context) { synchronized(lock) { runCatching { file(ctx).delete() } } }

    /** Kunci bulan berbentuk tahun*100 + bulan (mis. 202612). */
    fun monthKey(t: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return c.get(Calendar.YEAR) * 100 + (c.get(Calendar.MONTH) + 1)
    }
    fun currentMonthKey(): Int = monthKey(System.currentTimeMillis())
    fun prevMonthKey(): Int {
        val c = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
        return c.get(Calendar.YEAR) * 100 + (c.get(Calendar.MONTH) + 1)
    }
    private val BULAN = listOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober", "November", "Desember")
    fun monthLabel(key: Int): String = BULAN[(key % 100 - 1).coerceIn(0, 11)] + " " + (key / 100)
}

data class RankedArtist(val name: String, val minutes: Int, val plays: Int, val cover: String)
data class RankedTrack(val id: String, val title: String, val artist: String, val cover: String, val plays: Int, val minutes: Int)

data class WarpStats(
    val key: Int,
    val sample: Boolean,
    val minutes: Int,
    val plays: Int,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
    val activeDays: Int,
    val bestDayLabel: String,
    val bestDayMinutes: Int,
    val peakHour: Int,
    val persona: String,
    val personaDesc: String,
    val artists: List<RankedArtist>,
    val tracks: List<RankedTrack>,
)

object Warp {
    fun monthsWithData(evs: List<PlayEv>): List<Int> = evs.map { PlayLog.monthKey(it.t) }.distinct().sortedDescending()

    fun compute(evs: List<PlayEv>, key: Int, sample: Boolean = false): WarpStats {
        val m = evs.filter { PlayLog.monthKey(it.t) == key }
        val totalSec = m.sumOf { it.sec }
        val plays = m.count { it.play }

        val byTrack = m.groupBy { it.id }
        val tracks = byTrack.map { (id, l) ->
            val last = l.last()
            RankedTrack(id, last.title, last.artist, last.cover, l.count { it.play }, l.sumOf { it.sec } / 60)
        }.filter { it.plays > 0 || it.minutes > 0 }
            .sortedWith(compareByDescending<RankedTrack> { it.plays }.thenByDescending { it.minutes }).take(10)

        val byArtist = m.filter { it.artist.isNotBlank() }.groupBy { it.artist }
        val artists = byArtist.map { (a, l) ->
            val topCover = l.groupBy { it.id }.maxByOrNull { e -> e.value.sumOf { it.sec } }?.value?.last()?.cover.orEmpty()
            RankedArtist(a, l.sumOf { it.sec } / 60, l.count { it.play }, topCover)
        }.sortedWith(compareByDescending<RankedArtist> { it.minutes }.thenByDescending { it.plays }).take(10)

        val perDay = m.groupBy { Calendar.getInstance().apply { timeInMillis = it.t }.get(Calendar.DAY_OF_MONTH) }
        val best = perDay.maxByOrNull { e -> e.value.sumOf { it.sec } }
        val bestLabel = if (best == null) "-" else "${best.key} ${PlayLog.monthLabel(key).substringBefore(' ')}"
        val hours = IntArray(24)
        m.forEach { hours[Calendar.getInstance().apply { timeInMillis = it.t }.get(Calendar.HOUR_OF_DAY)] += it.sec }
        val peak = hours.indices.maxByOrNull { hours[it] } ?: 0

        val (persona, desc) = personaOf(peak, plays, byTrack.size, artists.firstOrNull()?.plays ?: 0, totalSec)
        return WarpStats(
            key, sample, totalSec / 60, plays, byTrack.size, byArtist.size, perDay.size, bestLabel,
            (best?.value?.sumOf { it.sec } ?: 0) / 60, peak, persona, desc, artists, tracks,
        )
    }

    private fun personaOf(peak: Int, plays: Int, unique: Int, topArtistPlays: Int, totalSec: Int): Pair<String, String> {
        if (plays == 0 || totalSec < 60) return "Pendatang Baru" to "Baru mulai. Putar lebih banyak lagu supaya Warp-mu makin seru."
        val loyal = plays > 0 && topArtistPlays.toFloat() / plays > 0.4f
        val explorer = unique.toFloat() / plays > 0.7f && unique >= 15
        return when {
            loyal -> "Pendengar Setia" to "Satu artis mendominasi bulanmu. Kamu tahu persis apa yang kamu suka."
            explorer -> "Sang Penjelajah" to "Hampir tiap lagu yang kamu putar berbeda. Telingamu selalu lapar hal baru."
            peak >= 22 || peak < 4 -> "Burung Hantu Malam" to "Puncak dengarmu ada larut malam. Lagu terbaik memang muncul saat sepi."
            peak in 4..9 -> "Si Pagi Semangat" to "Harimu dimulai dengan musik. Pagi terasa lebih ringan dengan playlist."
            peak in 10..15 -> "Pejuang Siang" to "Musik menemani jam-jam sibukmu dari siang sampai sore."
            else -> "Anak Senja" to "Sore sampai malam adalah waktu emasmu mendengarkan musik."
        }
    }

    /** Contoh dari riwayat lama (belum ada catatan per bulan): hanya agar pengguna bisa melihat bentuk posternya. */
    fun fromHistory(db: Db): WarpStats {
        val now = System.currentTimeMillis()
        val evs = ArrayList<PlayEv>()
        db.history.forEach { h ->
            val n = h.n.coerceIn(1, 30)
            val dur = h.track.dur.coerceAtLeast(120)
            repeat(n) { evs += PlayEv(now - it * 3_600_000L, h.track.id, h.track.title, h.track.artist, h.track.cover, dur, dur, true) }
        }
        return compute(evs, PlayLog.monthKey(now), sample = true)
    }
}
