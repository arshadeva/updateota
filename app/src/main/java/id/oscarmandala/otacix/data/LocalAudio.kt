package id.oscarmandala.otacix.data

import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import id.oscarmandala.otacix.OtacixApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Pustaka lokal: memutar file musik di perangkat (FLAC, WAV, AIFF, ALAC, MP3, dst.) tanpa disalin.
 * Ini satu-satunya jalur lossless sungguhan di Otacix, karena YouTube hanya menyediakan audio lossy (AAC/Opus).
 */
object LocalAudio {
    private const val KEY = "localinfo"
    private val info = ConcurrentHashMap<String, String>()   // id -> "L|FLAC · 44,1 kHz · 912 kbps" (L = lossless, N = lossy)
    @Volatile private var loaded = false

    fun isLocal(id: String) = id.startsWith("loc")

    private fun ensure() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                val o = JSONObject(OtacixApp.store.prefString(KEY) ?: "{}")
                o.keys().forEach { k -> info[k] = o.getString(k) }
            }
            loaded = true
        }
    }

    /** Pasangan (lossless?, keterangan format) untuk lagu lokal, atau null bila bukan lagu lokal. */
    fun info(id: String): Pair<Boolean, String>? {
        if (!isLocal(id)) return null
        ensure()
        val v = info[id] ?: return null
        return (v.startsWith("L|")) to v.substring(2)
    }

    private fun save() {
        val o = JSONObject()
        info.forEach { (k, v) -> o.put(k, v) }
        OtacixApp.store.putPrefString(KEY, o.toString())
    }

    private fun displayName(ctx: Context, u: Uri): String =
        runCatching {
            ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: (u.lastPathSegment ?: "lagu")

    suspend fun import(ctx: Context, uris: List<Uri>): List<Track> = withContext(Dispatchers.IO) {
        ensure()
        val out = ArrayList<Track>()
        for (u in uris) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val t = runCatching { read(ctx, u) }.getOrNull() ?: continue
            out += t
        }
        save()
        out
    }

    private fun read(ctx: Context, u: Uri): Track? {
        val name = displayName(ctx, u)
        val ext = name.substringAfterLast('.', "").lowercase()
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, u)
        } catch (e: Exception) {
            runCatching { mmr.release() }
            return null
        }
        try {
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.')
            val artist = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
                ?.takeIf { it.isNotBlank() } ?: "Artis tidak diketahui"
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            val bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0

            var codec = mime
            var sr = 0
            runCatching {
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(ctx, u, null)
                    if (ex.trackCount > 0) {
                        val f = ex.getTrackFormat(0)
                        f.getString(MediaFormat.KEY_MIME)?.let { codec = it }
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                } finally { ex.release() }
            }

            val id = "loc" + u.toString().hashCode().toUInt().toString(36)
            val lossless = codec == "audio/flac" || codec == "audio/x-flac" || codec == "audio/alac" || codec == "audio/raw" ||
                mime.contains("wav") || mime.contains("aiff") || ext in setOf("flac", "wav", "aif", "aiff", "alac")
            val fmt = when {
                codec.contains("flac") || ext == "flac" -> "FLAC"
                codec == "audio/alac" || ext == "alac" -> "ALAC"
                codec == "audio/raw" || ext == "wav" || mime.contains("wav") -> "WAV"
                ext == "aif" || ext == "aiff" || mime.contains("aiff") -> "AIFF"
                codec == "audio/mpeg" -> "MP3"
                codec == "audio/mp4a-latm" -> "AAC"
                codec.contains("opus") -> "Opus"
                codec.contains("vorbis") -> "OGG"
                else -> codec.substringAfter('/').uppercase().ifEmpty { ext.uppercase().ifEmpty { "AUDIO" } }
            }
            val srText = if (sr > 0) " · " + (if (sr % 1000 == 0) "${sr / 1000} kHz" else String.format(Locale.US, "%.1f kHz", sr / 1000f)) else ""
            val brText = if (bitrate > 0) " · ${bitrate / 1000} kbps" else ""
            info[id] = (if (lossless) "L|" else "N|") + fmt + srText + brText

            var cover = ""
            runCatching {
                mmr.embeddedPicture?.let { bytes ->
                    val dir = File(ctx.filesDir, "covers").apply { mkdirs() }
                    val f = File(dir, "$id.jpg")
                    f.writeBytes(bytes)
                    cover = Uri.fromFile(f).toString()
                }
            }
            return Track(id, title, artist, (durMs / 1000L).toInt(), cover, src = u.toString())
        } finally {
            runCatching { mmr.release() }
        }
    }
}
