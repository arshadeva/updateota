package id.oscarmandala.otacix.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.content.res.ResourcesCompat
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.R
import id.oscarmandala.otacix.data.LyricLine
import id.oscarmandala.otacix.data.Track
import id.oscarmandala.otacix.data.Yt
import id.oscarmandala.otacix.data.isItunesId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** Video Lirik: potongan lirik bertanda waktu + sampul lagu -> video MP4 (dengan suara bila bisa) untuk Status/Reels. */
object LyricVideo {
    val styleNames = listOf("Fokus", "Lirik", "Kartu pemutar")
    val ratioNames = listOf("1:1", "4:5", "9:16", "16:9")
    val bgNames = listOf("Kaca", "Polos", "Buram", "Gradasi")
    val fontNames = listOf("Plus Jakarta Sans", "Rubik", "Sans", "Ramping", "Serif", "Santai", "Mono")
    val weightNames = listOf("Biasa", "Sedang", "Tebal", "Sangat tebal")
    val alignNames = listOf("Otomatis", "Kiri", "Tengah", "Kanan")

    const val FPS = 30
    const val MAX_SEC = 45

    class Params(val style: Int, val ratio: Int, val bg: Int, val font: Int, val weight: Int, val align: Int = 0)

    class Assets(val track: Track, val cover: Bitmap?, val accent: Int)

    /** Ukuran video (genap). [f] = faktor kecil untuk pratinjau. */
    fun dims(ratio: Int, f: Float = 1f): Pair<Int, Int> {
        val (w, h) = when (ratio) { 0 -> 720 to 720; 1 -> 720 to 900; 2 -> 720 to 1280; else -> 1280 to 720 }
        fun ev(v: Float) = (Math.round(v) / 2 * 2).coerceAtLeast(2)
        return ev(w * f) to ev(h * f)
    }

    // ------------------------------------------------------------------ AUTO EDIT
    /** Memilih bagian paling menarik: baris yang paling sering diulang (reff). Hasil: (waktu mulai ms, durasi ms). */
    fun autoSegment(lines: List<LyricLine>): Pair<Long, Long> {
        val timed = lines.filter { it.timeMs >= 0 && it.text.isNotBlank() }
        if (timed.isEmpty()) return 0L to 15_000L
        val norm = timed.map { l -> l.text.lowercase().filter { it.isLetterOrDigit() } }
        val rep = norm.groupingBy { it }.eachCount().filter { it.key.length >= 8 && it.value >= 2 }
        var i0 = if (rep.isNotEmpty()) norm.indexOf(rep.maxByOrNull { it.value }!!.key) else (timed.size * 0.3f).toInt()
        i0 = i0.coerceIn(0, timed.lastIndex)
        var s = i0
        while (s > 0 && s > i0 - 4 && norm[s - 1] in rep) s--
        val start = timed[s].timeMs
        var e = s
        while (e + 1 < timed.size && timed[e + 1].timeMs - start < 18_000L) e++
        val end = if (e + 1 < timed.size) timed[e + 1].timeMs else timed[e].timeMs + 4_000L
        val dur = (end - start).coerceIn(6_000L, MAX_SEC * 1000L)
        return start to dur
    }

    // ------------------------------------------------------------------ RENDER
    private fun typeface(font: Int, weight: Int): Typeface {
        val w = weight.coerceIn(0, 3)
        // huruf yang disertakan di aplikasi (res/font): 0 = Plus Jakarta Sans, 1 = Rubik
        val res = when (font) {
            0 -> intArrayOf(R.font.plusjakartasans_regular, R.font.plusjakartasans_medium, R.font.plusjakartasans_bold, R.font.plusjakartasans_extrabold)[w]
            1 -> intArrayOf(R.font.rubik_regular, R.font.rubik_medium, R.font.rubik_bold, R.font.rubik_black)[w]
            else -> 0
        }
        if (res != 0) {
            try { ResourcesCompat.getFont(OtacixApp.instance, res)?.let { return it } } catch (_: Exception) { }
        }
        val fam = when (font) { 3 -> "sans-serif-condensed"; 4 -> "serif"; 5 -> "casual"; 6 -> "monospace"; else -> "sans-serif" }
        val base = Typeface.create(fam, Typeface.NORMAL)
        val wt = intArrayOf(400, 500, 700, 900)[w]
        return if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, wt, false)
        else Typeface.create(base, if (wt >= 700) Typeface.BOLD else Typeface.NORMAL)
    }

    /** Penggambar satu frame video. Dibuat sekali per ukuran, lalu [draw] dipanggil untuk tiap waktu. */
    class Renderer(
        private val p: Params, private val a: Assets, val w: Int, val h: Int,
        private val startMs: Long, private val durMs: Long, allLines: List<LyricLine>,
    ) {
        private val u = minOf(w, h) / 720f
        private val lines = allLines.filter { it.timeMs >= startMs - 1 && it.timeMs < startMs + durMs && it.text.isNotBlank() }
        private val bg: Bitmap = makeBg()
        private val tf = typeface(p.font, p.weight)
        private val tfReg = typeface(p.font, 0)
        private val cardStyle = when (p.bg) { 0 -> 2; 1 -> 0; 2 -> 1; else -> 5 }

        // rata teks: 0 kiri, 1 tengah, 2 kanan (Otomatis: gaya Fokus kiri, lainnya tengah)
        private val al = when (p.align) { 1 -> 0; 2 -> 1; 3 -> 2; else -> if (p.style == 0) 0 else 1 }
        private val textSize = (if (p.style == 0) 56f else 44f) * u
        private val textW = ((if (p.style == 2) 0.8f else 1f) * w - 2 * 56f * u).toInt().coerceAtLeast(40)
        private val layouts: List<StaticLayout> = lines.map { l ->
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            tp.textSize = textSize
            tp.typeface = tf
            tp.color = 0xFFFFFFFF.toInt()
            StaticLayout.Builder.obtain(l.text, 0, l.text.length, tp, textW)
                .setAlignment(when (al) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL })
                .setLineSpacing(0f, 1.05f)
                .build()
        }
        private val gap = 30f * u
        private val tops: FloatArray = FloatArray(layouts.size + 1).also { t ->
            var y = 0f
            for (i in layouts.indices) { t[i] = y; y += layouts[i].height + gap }
            t[layouts.size] = y
        }

        private fun makeBg(): Bitmap {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val dark = ColorUtils.blendARGB(a.accent, 0xFF000000.toInt(), 0.62f)
            val darker = ColorUtils.blendARGB(a.accent, 0xFF000000.toInt(), 0.85f)
            fun blurredCover() {
                val src = a.cover
                if (src != null && src.width > 8 && src.height > 8) {
                    val crop = if (a.track.cover.contains("ytimg.com")) 1.34f else 1f
                    val side = (minOf(src.width, src.height) / crop).toInt().coerceIn(8, minOf(src.width, src.height))
                    val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
                    val tiny = Bitmap.createScaledBitmap(sq, 24, 24, true)
                    val m = maxOf(w, h)
                    c.drawBitmap(tiny, null, RectF(w / 2f - m * 0.75f, h / 2f - m * 0.75f, w / 2f + m * 0.75f, h / 2f + m * 0.75f), Paint(Paint.FILTER_BITMAP_FLAG))
                } else c.drawColor(dark)
            }
            val shade = Paint()
            when (p.bg) {
                1 -> c.drawColor(dark)
                3 -> {
                    val g = Paint()
                    g.shader = LinearGradient(0f, 0f, w * 0.6f, h.toFloat(), intArrayOf(ColorUtils.blendARGB(a.accent, 0xFF000000.toInt(), 0.3f), darker), null, Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), g)
                }
                else -> {
                    blurredCover()
                    shade.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0x77000000, 0xCC000000.toInt(), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shade)
                }
            }
            if (p.bg == 0 && p.style != 2) {
                // panel kaca besar di belakang lirik
                val r = RectF(36f * u, 120f * u, w - 36f * u, h - 130f * u)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG); fill.color = 0x22FFFFFF
                c.drawRoundRect(r, 48f * u, 48f * u, fill)
                val edge = Paint(Paint.ANTI_ALIAS_FLAG)
                edge.style = Paint.Style.STROKE; edge.strokeWidth = 2.5f * u
                edge.shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(0x99FFFFFF.toInt(), 0x10FFFFFF, 0x55FFFFFF), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.drawRoundRect(r, 48f * u, 48f * u, edge)
            }
            return b
        }

        private val blurBg: Bitmap by lazy { PosterRenderer.blurOf(bg, 10) }

        private fun ease(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

        fun draw(out: Bitmap, tMs: Long) {
            val c = Canvas(out)
            c.drawBitmap(bg, 0f, 0f, null)
            val songMs = startMs + tMs
            val cur = lines.indexOfLast { it.timeMs <= songMs }
            // posisi gulir pecahan: bergeser halus ke baris berikutnya saat baris baru mulai
            val pos = if (cur < 0) 0f else (cur - 1).coerceAtLeast(0) + (if (cur == 0) 0f else ease((songMs - lines[cur].timeMs) / 420f))
            if (p.style == 2) drawCardMode(c, cur, tMs) else drawLyricsMode(c, cur, pos, songMs)
            drawHeaderAndMark(c)
        }

        private fun drawLyricsMode(c: Canvas, cur: Int, pos: Float, songMs: Long) {
            if (layouts.isEmpty()) return
            val anchor = if (p.style == 0) h * 0.34f else h * 0.42f
            val lo = pos.toInt().coerceIn(0, layouts.lastIndex)
            val hi = (lo + 1).coerceAtMost(layouts.lastIndex)
            val frac = pos - lo
            val y0 = tops[lo] + (tops[hi] - tops[lo]) * frac
            val x = when (al) { 1 -> (w - textW) / 2f; 2 -> w - 56f * u - textW; else -> 56f * u }
            val top = 130f * u
            val bottom = h - 120f * u
            for (i in layouts.indices) {
                val y = anchor - y0 + tops[i]
                val lay = layouts[i]
                if (y + lay.height < top || y > bottom) continue
                val d = Math.abs(i - pos)
                // baris aktif terang penuh; baris lain makin jauh makin redup
                val alpha = if (cur >= 0 && i == cur) 1f else (0.62f - 0.18f * (d - 1f)).coerceIn(0.14f, 0.6f)
                // memudar di tepi atas/bawah area lirik
                val edgeFade = ((y - top) / (60f * u)).coerceIn(0f, 1f) * ((bottom - (y + lay.height)) / (60f * u)).coerceIn(0f, 1f)
                lay.paint.alpha = (alpha * edgeFade.coerceAtLeast(0.15f) * 255f).toInt().coerceIn(0, 255)
                c.save()
                c.translate(x, y)
                lay.draw(c)
                c.restore()
            }
        }

        private fun drawCardMode(c: Canvas, cur: Int, tMs: Long) {
            val k = minOf(w * 0.84f / PosterRenderer.CARD_W, h * 0.80f / PosterRenderer.CARD_H)
            val cx = w / 2f
            val cy = h * 0.49f
            val unit = RectF(-PosterRenderer.CARD_W / 2f, -PosterRenderer.CARD_H / 2f, PosterRenderer.CARD_W / 2f, PosterRenderer.CARD_H / 2f)
            val path = android.graphics.Path()
            path.addRoundRect(unit, 52f, 52f, android.graphics.Path.Direction.CW)
            val m = android.graphics.Matrix()
            m.postScale(k, k); m.postTranslate(cx, cy)
            path.transform(m)
            val bounds = RectF(); path.computeBounds(bounds, true)
            if (cardStyle != 2) {
                // kaca: latar di belakang kartu diburamkan
                val outside = android.graphics.Path(path); outside.fillType = android.graphics.Path.FillType.INVERSE_WINDING
                val mask = Paint(Paint.ANTI_ALIAS_FLAG); mask.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                val layer = c.saveLayer(RectF(bounds.left - 4, bounds.top - 4, bounds.right + 4, bounds.bottom + 4), null)
                c.drawBitmap(blurBg, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                c.drawPath(outside, mask)
                c.restoreToCount(layer)
            }
            val line = if (cur >= 0) lines[cur].text.replace('\n', ' ') else ""
            val progress = ((startMs + tMs) / 1000f / a.track.dur.coerceAtLeast(1)).coerceIn(0f, 1f)
            c.save()
            c.translate(cx, cy); c.scale(k, k)
            PosterRenderer.cardFont.set(tfReg to tf)
            try {
                PosterRenderer.drawCardFace(c, a.cover, a.track.cover, a.track, cardStyle, a.accent, progress, lyric = line, elapsedSec = ((startMs + tMs) / 1000L).toInt())
            } finally { PosterRenderer.cardFont.set(null) }
            c.restore()
        }

        private fun drawHeaderAndMark(c: Canvas) {
            if (p.style != 2) {
                // sampul kecil + judul di kiri atas
                val cv = 84f * u
                val r = RectF(56f * u, 36f * u, 56f * u + cv, 36f * u + cv)
                PosterRenderer.drawCover(c, a.cover, a.track.cover, r, 18f * u)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
                tp.typeface = tf
                tp.color = 0xFFFFFFFF.toInt(); tp.textSize = 30f * u
                val maxW = w - r.right - 56f * u - 24f * u
                c.drawText(android.text.TextUtils.ellipsize(a.track.title, tp, maxW, android.text.TextUtils.TruncateAt.END).toString(), r.right + 24f * u, r.top + 36f * u, tp)
                tp.color = 0xAAFFFFFF.toInt(); tp.textSize = 24f * u
                c.drawText(android.text.TextUtils.ellipsize(a.track.artist, tp, maxW, android.text.TextUtils.TruncateAt.END).toString(), r.right + 24f * u, r.top + 70f * u, tp)
            }
            // tanda kecil "Otacix" di bawah
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            tp.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            tp.textSize = 24f * u
            val label = "Otacix · by Oscar Mandala"
            val tw = tp.measureText(label)
            val pill = RectF(w / 2f - tw / 2f - 26f * u, h - 96f * u, w / 2f + tw / 2f + 26f * u, h - 44f * u)
            val f = Paint(Paint.ANTI_ALIAS_FLAG); f.color = 0x33FFFFFF
            c.drawRoundRect(pill, 26f * u, 26f * u, f)
            tp.color = 0xEEFFFFFF.toInt()
            c.drawText(label, pill.left + 26f * u, pill.centerY() + 8f * u, tp)
        }
    }

    // ------------------------------------------------------------------ AUDIO
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    /** Mengunduh audio lagu (per potongan 1 MiB seperti pemutar) ke berkas sementara. Null bila gagal. */
    suspend fun fetchAudio(ctx: Context, t: Track): File? = withContext(Dispatchers.IO) {
        try {
            val s = Yt.resolve(t.id, false, if (isItunesId(t.id)) "${t.artist} ${t.title}" else null) ?: return@withContext null
            val f = File(ctx.cacheDir, "lyricvideo/audio.m4a")
            f.parentFile?.mkdirs()
            var pos = 0L
            var total = -1L
            val chunk = 1L shl 20
            FileOutputStream(f).use { out ->
                while (total < 0 || pos < total) {
                    currentCoroutineContext().ensureActive()
                    val req = Request.Builder().url(s.url).header("User-Agent", s.ua)
                        .header("Range", "bytes=$pos-${pos + chunk - 1}").build()
                    http.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        val body = r.body ?: throw java.io.IOException("kosong")
                        if (r.code == 200) {                       // server mengabaikan Range: berkas penuh
                            val n = body.byteStream().copyTo(out)
                            pos += n; total = pos
                        } else {
                            total = r.header("Content-Range")?.substringAfter('/', "")?.toLongOrNull() ?: -1L
                            val n = body.byteStream().copyTo(out)
                            if (n <= 0L) total = pos else pos += n
                            if (total < 0) total = pos            // tidak tahu ukuran total: berhenti di sini
                        }
                    }
                    if (pos > 60L shl 20) break
                }
            }
            if (pos > 0) f else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ EKSPOR
    class Result(val file: File, val withAudio: Boolean)

    /** Membuat video lengkap. [audio] boleh null (video tanpa suara). */
    suspend fun export(ctx: Context, p: Params, a: Assets, lines: List<LyricLine>, startMs: Long, durMs: Long, audio: File?, onProgress: (Float) -> Unit): Result {
        val (w, h) = dims(p.ratio, 1f)
        val r = Renderer(p, a, w, h, startMs, durMs, lines)
        val dir = File(ctx.cacheDir, "posters").apply { mkdirs() }
        val raw = File(dir, "otacix-lirik-raw.mp4")
        val frames = (durMs / 1000f * FPS).toInt().coerceAtLeast(FPS)
        Mp4Encoder.encode(raw, w, h, FPS, frames, 5_000_000, { i, bmp -> r.draw(bmp, i * 1000L / FPS) }, { onProgress(it * 0.92f) })
        val out = File(dir, "otacix-lirik.mp4")
        var ok = false
        if (audio != null) {
            ok = Mp4Encoder.addAudio(raw, audio, startMs * 1000L, durMs * 1000L, out)
        }
        if (!ok) {
            if (out.exists()) out.delete()
            raw.copyTo(out, overwrite = true)
        }
        raw.delete()
        onProgress(1f)
        return Result(out, ok)
    }

    /** Satu gambar diam beresolusi penuh pada detik ke-[atMs] (dari awal bagian) -> untuk tombol gambar. */
    suspend fun renderStill(p: Params, a: Assets, lines: List<LyricLine>, startMs: Long, durMs: Long, atMs: Long): Bitmap = withContext(Dispatchers.Default) {
        val (w, h) = dims(p.ratio, 1f)
        val r = Renderer(p, a, w, h, startMs, durMs, lines)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        r.draw(b, atMs.coerceIn(0L, durMs))
        b
    }

    /** Membagikan gambar PNG; [pkg] = paket aplikasi tujuan (null = pilih sendiri). False bila aplikasi tidak terpasang. */
    fun shareImage(ctx: Context, bmp: Bitmap, pkg: String? = null): Boolean {
        val f = File(File(ctx.cacheDir, "posters").apply { mkdirs() }, "otacix-lirik.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return share(ctx, f, pkg, "Bagikan gambar", "image/png")
    }

    /** Membagikan video; [pkg] = paket aplikasi tujuan (null = pilih sendiri). Mengembalikan false bila aplikasi tidak terpasang. */
    fun share(ctx: Context, f: File, pkg: String? = null, chooser: String = "Bagikan video", mime: String = "video/mp4"): Boolean {
        val uri: Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            if (pkg != null) ctx.startActivity(i.setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else ctx.startActivity(Intent.createChooser(i, chooser).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) { false }
    }
}
