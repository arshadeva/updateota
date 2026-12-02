package id.oscarmandala.otacix.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * Pembuat video H.264 dari rangkaian gambar. Setiap frame digambar ke Bitmap oleh pemanggil, lalu dikirim ke
 * Surface encoder perangkat keras (MediaCodec). Frame dikirim mengikuti waktu nyata supaya encoder tidak
 * membuang frame; cap waktu di berkas hasil dibuat sendiri (frameKe / fps) jadi durasinya pasti.
 */
object Mp4Encoder {
    /** [draw] mengisi bitmap untuk frame ke-i. [w] dan [h] harus genap. */
    suspend fun encode(
        out: File, w: Int, h: Int, fps: Int, frames: Int, bitrate: Int,
        draw: (Int, Bitmap) -> Unit, onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        out.parentFile?.mkdirs()
        if (out.exists()) out.delete()
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        var surface: android.view.Surface? = null
        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val info = MediaCodec.BufferInfo()
            var track = -1
            var started = false
            var written = 0

            // mengambil hasil encode yang sudah siap; [end] = tunggu sampai akhir aliran
            fun drain(end: Boolean) {
                var idleLoops = 0
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    when {
                        i == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!end) return
                            if (++idleLoops > 500) return          // ~5 detik tanpa kemajuan: menyerah
                        }
                        i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = muxer!!.addTrack(codec.outputFormat)
                            muxer!!.start()
                            started = true
                        }
                        i >= 0 -> {
                            idleLoops = 0
                            val buf: ByteBuffer? = codec.getOutputBuffer(i)
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && started && buf != null) {
                                info.presentationTimeUs = written * 1_000_000L / fps
                                written++
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer!!.writeSampleData(track, buf, info)
                            }
                            codec.releaseOutputBuffer(i, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }

            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val t0 = SystemClock.elapsedRealtime()
            for (i in 0 until frames) {
                currentCoroutineContext().ensureActive()
                draw(i, bmp)
                val canvas = if (Build.VERSION.SDK_INT >= 23) surface.lockHardwareCanvas() else surface.lockCanvas(null)
                try {
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                drain(false)
                onProgress((i + 1f) / frames * 0.9f)
                // ikuti waktu nyata
                val due = t0 + i * 1000L / fps
                val wait = due - SystemClock.elapsedRealtime()
                if (wait > 0) Thread.sleep(wait)
            }
            codec.signalEndOfInputStream()
            drain(true)
            if (!started) throw IllegalStateException("Encoder tidak menghasilkan video")
            onProgress(0.95f)
        } finally {
            try { codec.stop() } catch (_: Exception) { }
            try { codec.release() } catch (_: Exception) { }
            try { surface?.release() } catch (_: Exception) { }
            try { muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
        }
    }

    /**
     * Menggabungkan video [video] dengan potongan audio [audio] (dari detik [startUs], sepanjang [durUs]) ke [out].
     * Hanya audio AAC yang bisa dimasukkan; mengembalikan false bila audio tidak cocok (video tanpa suara tetap utuh).
     */
    suspend fun addAudio(video: File, audio: File, startUs: Long, durUs: Long, out: File): Boolean = withContext(Dispatchers.IO) {
        val vEx = MediaExtractor()
        val aEx = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            vEx.setDataSource(video.path)
            aEx.setDataSource(audio.path)
            val vt = (0 until vEx.trackCount).firstOrNull { vEx.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: return@withContext false
            val at = (0 until aEx.trackCount).firstOrNull { aEx.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm" } ?: return@withContext false
            vEx.selectTrack(vt)
            aEx.selectTrack(at)
            if (out.exists()) out.delete()
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vi = muxer.addTrack(vEx.getTrackFormat(vt))
            val ai = muxer.addTrack(aEx.getTrackFormat(at))
            muxer.start()

            val buf = ByteBuffer.allocate(1 shl 20)
            val info = MediaCodec.BufferInfo()

            // video apa adanya
            while (true) {
                buf.clear()
                val n = vEx.readSampleData(buf, 0)
                if (n < 0) break
                info.set(0, n, vEx.sampleTime, if (vEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(vi, buf, info)
                vEx.advance()
            }

            // audio: potong mulai startUs, geser ke 0
            aEx.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            while (true) {
                buf.clear()
                val n = aEx.readSampleData(buf, 0)
                if (n < 0) break
                val t = aEx.sampleTime
                if (t > startUs + durUs) break
                if (t >= startUs) {
                    info.set(0, n, t - startUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(ai, buf, info)
                }
                aEx.advance()
            }
            true
        } catch (e: Exception) {
            false
        } finally {
            try { muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            vEx.release()
            aEx.release()
        }
    }

    /** Menyimpan video ke Galeri (Movies/Otacix). Android 10+ saja. */
    fun saveVideoToGallery(ctx: Context, f: File, name: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Otacix")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        return try {
            ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            true
        } catch (e: Exception) { false }
    }
}

/**
 * Foto Live format "Motion Photo" (standar Google, dibaca Google Foto dan galeri Android modern):
 * satu berkas .jpg berisi gambar diam + metadata XMP + video MP4 yang ditempel di akhir berkas.
 */
object MotionPhoto {
    /** Membuat berkas Motion Photo dari gambar diam [still] dan video [mp4]. [stillUs] = cap waktu gambar diam di dalam video. */
    fun build(still: Bitmap, mp4: File, out: File, stillUs: Long): File {
        val jpg = ByteArrayOutputStream().also { still.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        val video = mp4.readBytes()
        val xmp = """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Otacix">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
    xmlns:Container="http://ns.google.com/photos/1.0/container/"
    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
    GCamera:MotionPhoto="1"
    GCamera:MotionPhotoVersion="1"
    GCamera:MotionPhotoPresentationTimestampUs="$stillUs"
    GCamera:MicroVideo="1"
    GCamera:MicroVideoVersion="1"
    GCamera:MicroVideoOffset="${video.size}"
    GCamera:MicroVideoPresentationTimestampUs="$stillUs">
   <Container:Directory>
    <rdf:Seq>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/>
     </rdf:li>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${video.size}" Item:Padding="0"/>
     </rdf:li>
    </rdf:Seq>
   </Container:Directory>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>""".toByteArray(Charsets.UTF_8)
        val ns = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)
        val segLen = 2 + ns.size + xmp.size
        require(segLen <= 65535) { "XMP terlalu besar" }

        out.parentFile?.mkdirs()
        out.outputStream().buffered().use { o ->
            o.write(jpg, 0, 2)                        // SOI
            o.write(0xFF); o.write(0xE1)              // APP1
            o.write(segLen shr 8); o.write(segLen and 0xFF)
            o.write(ns); o.write(xmp)
            o.write(jpg, 2, jpg.size - 2)             // sisa JPEG
            o.write(video)                            // video menempel di akhir berkas
        }
        return out
    }

    fun saveToGallery(ctx: Context, f: File, name: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Otacix")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        return try {
            ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            true
        } catch (e: Exception) { false }
    }
}
