package id.oscarmandala.otacix.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import id.oscarmandala.otacix.R
import id.oscarmandala.otacix.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Membuat poster 1080x1620 bergaya liquid glass dari sebuah playlist (digambar langsung dengan Canvas). */
object PosterRenderer {
    private const val W = 1080f
    private const val H = 1620f
    private const val NAVY = 0xFF040B1E.toInt()
    private const val BLUE = 0xFF064A94.toInt()
    private const val BLUE_BRIGHT = 0xFF2B7BFF.toInt()
    private const val YELLOW = 0xFFFDC12B.toInt()

    internal suspend fun load(ctx: Context, url: String): Bitmap? {
        val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(540).allowHardware(false).build())
        return ((r as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
    }

    /** Memuat foto pengguna (maks 1080x1620). Dipakai juga untuk pemisah latar agar ukurannya sama. */
    suspend fun loadPhoto(ctx: Context, uri: Uri): Bitmap? {
        val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(uri).size(1080, 1620).allowHardware(false).build())
        return ((r as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
    }

    /** style: 0 = kartu pemutar miring (default), 1 = grid 3x3, 2 = tumpukan miring. lite = resolusi lebih kecil (hemat RAM). cardStyle = jenis kartu (lihat [cardStyleNames]). */
    suspend fun render(ctx: Context, title: String, tracks: List<Track>, style: Int, lite: Boolean, bg: Uri? = null, poses: List<CardPose>? = null, cutout: Bitmap? = null, cardStyle: Int = 0): Bitmap =
        withContext(Dispatchers.Default) {
            if (style == 0) {
                val sc = prepare(ctx, title, tracks, cardStyle, if (lite) 2f / 3f else 1f, bg, poses, cutout)
                val out = Bitmap.createBitmap(sc.w, sc.h, Bitmap.Config.ARGB_8888)
                frame(sc, STILL_T, out)
                return@withContext out
            }
            val s = if (lite) 2f / 3f else 1f
            val bmp = Bitmap.createBitmap((W * s).toInt(), (H * s).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.scale(s, s)

            val shown = tracks.take(if (style == 1) 9 else 5)
            val covers: List<Pair<Bitmap?, String>> = coroutineScope {
                shown.map { t -> async { load(ctx, t.cover) to t.cover } }.awaitAll()
            }
            drawBackground(c)
            drawHeader(ctx, c, title, tracks.size)
            if (style == 1) drawGrid(c, covers) else drawStack(c, covers)
            drawList(c, tracks, if (style == 1) 3 else 5, if (style == 1) 1400f else 1230f)
            drawFooter(c)
            bmp
        }

    private fun drawBackground(c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(0xFF0B2F6B.toInt(), NAVY), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        fun blob(color: Int, cx: Float, cy: Float, r: Float) {
            p.shader = RadialGradient(cx, cy, r, color, 0x00000000, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, p)
        }
        blob(0x66FDC12B, W * 0.95f, 140f, 700f)
        blob(0x882B7BFF.toInt(), 80f, 520f, 760f)
        blob(0x77064A94, W * 0.8f, H * 0.95f, 800f)
    }

    /** Huruf pilihan (biasa, tebal) untuk satu utas penggambaran, dipakai Video Lirik gaya Kartu pemutar. */
    internal val cardFont = ThreadLocal<Pair<Typeface, Typeface>?>()

    internal fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, center: Boolean = false, maxW: Float = 920f, right: Boolean = false) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.textSize = size; tp.color = color
        val cf = cardFont.get()
        tp.typeface = if (cf != null) (if (bold) cf.second else cf.first) else Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        val t = TextUtils.ellipsize(s, tp, maxW, TextUtils.TruncateAt.END).toString()
        tp.textAlign = when {
            center -> Paint.Align.CENTER
            right -> Paint.Align.RIGHT
            else -> Paint.Align.LEFT
        }
        c.drawText(t, x, y, tp)
    }

    private fun drawHeader(ctx: Context, c: Canvas, title: String, count: Int) {
        // kartu logo putih (seperti di aplikasi)
        val tile = RectF(W - 60f - 230f, 70f, W - 60f, 70f + 112f)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        c.drawRoundRect(tile, 30f, 30f, bg)
        BitmapFactory.decodeResource(ctx.resources, R.drawable.logo)?.let { logo ->
            val dst = RectF(tile.left + 18f, tile.top + 12f, tile.right - 18f, tile.bottom - 12f)
            val sc = minOf(dst.width() / logo.width, dst.height() / logo.height)
            val w = logo.width * sc; val h = logo.height * sc
            val d = RectF(dst.centerX() - w / 2, dst.centerY() - h / 2, dst.centerX() + w / 2, dst.centerY() + h / 2)
            c.drawBitmap(logo, null, d, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        text(c, "OTACIX", 60f, 120f, 56f, 0xFFFFFFFF.toInt(), bold = true)
        text(c, "by Oscar Mandala", 60f, 168f, 30f, YELLOW, bold = true)
        text(c, title, 60f, 290f, 92f, 0xFFFFFFFF.toInt(), bold = true)
        text(c, "$count lagu", 60f, 342f, 36f, 0xCCFFE08A.toInt())
    }

    internal fun drawCover(c: Canvas, bmp: Bitmap?, url: String, r: RectF, radius: Float) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        if (bmp == null) {
            fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, BLUE_BRIGHT, BLUE, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, radius, radius, fill)
        } else {
            val crop = if (url.contains("ytimg.com")) 1.34f else 1f
            val sc = maxOf(r.width() / bmp.width, r.height() / bmp.height) * crop
            val m = Matrix()
            m.setScale(sc, sc)
            m.postTranslate(r.left + (r.width() - bmp.width * sc) / 2f, r.top + (r.height() - bmp.height * sc) / 2f)
            val sh = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            sh.setLocalMatrix(m)
            fill.shader = sh
            c.drawRoundRect(r, radius, radius, fill)
        }
        // tepi kaca
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4f
            shader = LinearGradient(r.left, r.top, r.left, r.bottom, 0xAAFFFFFF.toInt(), 0x22FFFFFF, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(r, radius, radius, edge)
    }

    private fun drawGrid(c: Canvas, covers: List<Pair<Bitmap?, String>>) {
        // panel kaca di belakang grid
        val panel = RectF(40f, 380f, W - 40f, 1360f)
        c.drawRoundRect(panel, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22FFFFFF })
        c.drawRoundRect(panel, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f; color = 0x55FFFFFF
        })
        val size = 296f; val gap = 28f
        val left = (W - (3 * size + 2 * gap)) / 2f
        for (i in 0 until 9) {
            val row = i / 3; val col = i % 3
            val x = left + col * (size + gap); val y = 410f + row * (size + gap)
            val (b, u) = covers.getOrNull(i) ?: (null to "")
            drawCover(c, b, u, RectF(x, y, x + size, y + size), 38f)
        }
    }

    private fun drawStack(c: Canvas, covers: List<Pair<Bitmap?, String>>) {
        val angles = floatArrayOf(-15f, 10f, -7f, 13f, 0f)
        val dx = floatArrayOf(-140f, 150f, -90f, 90f, 0f)
        val dy = floatArrayOf(-30f, 10f, 60f, 70f, 40f)
        val n = covers.size.coerceAtLeast(1)
        for (k in 0 until n) {
            val i = n - 1 - k                    // gambar dari belakang ke depan
            val (b, u) = covers.getOrNull(i) ?: (null to "")
            val size = if (i == 0) 600f else 480f
            c.save()
            c.translate(W / 2f + dx[i], 730f + dy[i])
            c.rotate(angles[i])
            drawCover(c, b, u, RectF(-size / 2, -size / 2, size / 2, size / 2), 52f)
            c.restore()
        }
    }

    private fun drawList(c: Canvas, tracks: List<Track>, max: Int, y0: Float) {
        tracks.take(max).forEachIndexed { i, t ->
            val y = y0 + i * 52f
            text(c, String.format("%02d", i + 1), 60f, y, 32f, YELLOW, bold = true)
            text(c, "${t.title} — ${t.artist}", 130f, y, 32f, 0xEEFFFFFF.toInt(), maxW = 880f)
        }
        if (tracks.size > max) text(c, "+ ${tracks.size - max} lagu lainnya", 130f, y0 + max * 52f, 28f, 0x99FFFFFF.toInt())
    }

    private fun drawFooter(c: Canvas) {
        text(c, "Dibuat dengan Otacix · by Oscar Mandala", W / 2f, H - 44f, 28f, 0x99FFFFFF.toInt(), center = true)
    }

    // ---- gaya "Kartu pemutar": 4 kartu kaca miring (seperti tampilan pemutar), latar sampul diburamkan ----
    private const val P_PAUSE = "M6,19h4V5H6v14zm8,-14v14h4V5h-4z"
    private const val P_FF = "M4,18l8.5,-6L4,6v12zM13,6v12l8.5,-6L13,6z"
    private const val P_RW = "M11,18V6l-8.5,6 8.5,6zM11.5,12l8.5,6V6l-8.5,6z"
    private const val P_HEART = "M16.5,3c-1.74,0 -3.41,0.81 -4.5,2.09C10.91,3.81 9.24,3 7.5,3 4.42,3 2,5.42 2,8.5c0,3.78 3.4,6.86 8.55,11.54L12,21.35l1.45,-1.32C18.6,15.36 22,12.28 22,8.5 22,5.42 19.58,3 16.5,3zM12.1,18.55l-0.1,0.1 -0.1,-0.1C7.14,14.24 4,11.39 4,8.5 4,6.5 5.5,5 7.5,5c1.54,0 3.04,0.99 3.57,2.36h1.87C13.46,5.99 14.96,5 16.5,5c2,0 3.5,1.5 3.5,3.5 0,2.89 -3.14,5.74 -7.9,10.05z"
    private const val P_CHECK = "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z"

    internal val pausePath: Path by lazy { PathParser.createPathFromPathData(P_PAUSE) }
    internal val ffPath: Path by lazy { PathParser.createPathFromPathData(P_FF) }
    internal val rwPath: Path by lazy { PathParser.createPathFromPathData(P_RW) }
    internal val heartPath: Path by lazy { PathParser.createPathFromPathData(P_HEART) }
    internal val checkPath: Path by lazy { PathParser.createPathFromPathData(P_CHECK) }

    /** Gambar ikon path SVG 24x24 berpusat di (cx, cy) dengan ukuran sisi `size`. */
    internal fun drawIcon(c: Canvas, p: Path, cx: Float, cy: Float, size: Float, argb: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = argb
        paint.style = Paint.Style.FILL
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        val sc = size / 24f
        c.scale(sc, sc)
        c.drawPath(p, paint)
        c.restore()
    }

    internal fun fmtSec(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    /** Menggambar foto memenuhi poster (dipotong tengah), sama persis dengan latar agar cutout pas menimpa foto. */
    private fun drawPhotoLayer(c: Canvas, photo: Bitmap, tinted: Boolean) {
        if (photo.width <= 0 || photo.height <= 0) return
        val sc = maxOf(W / photo.width, H / photo.height)
        val m = Matrix()
        m.setScale(sc, sc)
        m.postTranslate((W - photo.width * sc) / 2f, (H - photo.height * sc) / 2f)
        c.drawBitmap(photo, m, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (tinted) {
            val tint = Paint(Paint.ANTI_ALIAS_FLAG)
            tint.shader = LinearGradient(0f, 0f, 0f, H, 0x44040B1E, 0x99040B1E.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, tint)
        }
    }

    internal fun drawCardsBackground(c: Canvas, first: Pair<Bitmap?, String>?, photo: Bitmap?) {
        drawBackground(c)
        if (photo != null && photo.width > 0 && photo.height > 0) {
            // foto sendiri: dipotong tengah memenuhi poster, ditutup bayangan tipis agar kartu tetap terbaca
            drawPhotoLayer(c, photo, tinted = true)
            return
        }
        val src = first?.first
        if (src != null && src.width > 8 && src.height > 8) {
            // sampul dipotong persegi lalu dikecilkan ke 24px dan diperbesar lagi = latar buram lembut
            val crop = if (first?.second.orEmpty().contains("ytimg.com")) 1.34f else 1f
            val side = (minOf(src.width, src.height) / crop).toInt().coerceIn(8, minOf(src.width, src.height))
            val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
            val tiny = Bitmap.createScaledBitmap(sq, 24, 24, true)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            c.drawBitmap(tiny, null, RectF(-W * 0.25f, -H * 0.1f, W * 1.25f, H * 1.1f), p)
        }
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        shade.shader = LinearGradient(0f, 0f, 0f, H, 0x99040B1E.toInt(), 0xDD040B1E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, shade)
    }

    /** Posisi satu kartu di kanvas poster 1080x1620: pusat (x, y), sudut putar (derajat) dan skala. */
    class CardPose(val x: Float, val y: Float, val angle: Float, val scale: Float) {
        fun copy(x: Float = this.x, y: Float = this.y, angle: Float = this.angle, scale: Float = this.scale) = CardPose(x, y, angle, scale)
    }

    const val CARD_W = 450f
    const val CARD_H = 700f
    const val POSTER_W = 1080f
    const val POSTER_H = 1620f

    val templateNames = listOf("Miring", "Lurus", "Tumpuk", "Fokus")

    /** Template tata letak kartu untuk [n] kartu (1..4). Template 0 = tampilan awal. */
    fun template(id: Int, n: Int): List<CardPose> {
        if (n <= 0) return emptyList()
        val k = 0.92f
        return when (id) {
            1 -> listOf(CardPose(295f, 430f, 0f, k), CardPose(785f, 430f, 0f, k), CardPose(295f, 1050f, 0f, k), CardPose(785f, 1050f, 0f, k)).take(n)
            2 -> listOf(CardPose(330f, 430f, -8f, 0.82f), CardPose(750f, 660f, 7f, 0.82f), CardPose(330f, 980f, -6f, 0.82f), CardPose(750f, 1210f, 6f, 0.82f)).take(n)
            3 -> listOf(CardPose(540f, 700f, 0f, 1.05f), CardPose(190f, 1290f, -6f, 0.5f), CardPose(540f, 1300f, 0f, 0.5f), CardPose(890f, 1290f, 6f, 0.5f)).take(n)
            else -> when (n) {
                1 -> listOf(CardPose(540f, 740f, -4f, k))
                2 -> listOf(CardPose(295f, 424f, -7f, k), CardPose(785f, 1068f, 5f, k))
                3 -> listOf(CardPose(295f, 424f, -7f, k), CardPose(785f, 406f, 6f, k), CardPose(295f, 1040f, -5f, k))
                else -> listOf(CardPose(295f, 424f, -7f, k), CardPose(785f, 406f, 6f, k), CardPose(295f, 1040f, -5f, k), CardPose(785f, 1068f, 5f, k))
            }
        }
    }

    // ======================= v1.2: jenis kartu + kilau + foto live =======================
    val cardStyleNames = listOf("Gelap", "Kaca", "Bening", "Warna", "Terang", "Gradasi")

    /** Lama satu putaran animasi foto live (detik). Semua gerakan berulang mulus pada durasi ini. */
    const val LIVE_SEC = 3f

    /** Detik animasi yang dipakai sebagai gambar diam (poster biasa & foto sampul foto live). */
    const val STILL_T = 0.45f

    /** Satu kartu yang sudah digambar jadi sprite (badan + isi); digerakkan/dikilaukan per frame. */
    class CardSprite(val pose: CardPose, val sprite: Bitmap, val style: Int, val phase: Float)

    /** Semua bahan poster kartu yang sudah siap. [frame] menggambar satu momen animasi darinya. */
    class Scene(
        val w: Int, val h: Int, val s: Float,
        val bg: Bitmap, val blur: Bitmap, val cutout: Bitmap?, val cards: List<CardSprite>, val brand: Bitmap,
    )

    private val coverCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 24
    }

    internal suspend fun loadCover(ctx: Context, url: String): Bitmap? {
        synchronized(coverCache) { coverCache[url] }?.let { return it }
        val b = load(ctx, url) ?: return null
        synchronized(coverCache) { coverCache[url] = b }
        return b
    }

    private fun even(v: Float): Int = (Math.round(v) / 2) * 2

    /** Mengaburkan bitmap dengan memperkecil bertahap (murah, tanpa RenderScript). */
    internal fun blurOf(src: Bitmap, divisor: Int = 14): Bitmap {
        val target = (src.width / divisor).coerceAtLeast(8)
        var b = src
        var ww = src.width
        while (ww > target) {
            ww = maxOf(ww / 2, target)
            val hh = maxOf(1, (ww.toLong() * src.height / src.width).toInt())
            b = Bitmap.createScaledBitmap(b, ww, hh, true)
        }
        return b
    }

    internal fun accentOf(b: Bitmap?): Int {
        if (b == null) return BLUE_BRIGHT
        return try {
            val p = Palette.from(b).maximumColorCount(10).generate()
            p.getVibrantColor(p.getDominantColor(BLUE_BRIGHT))
        } catch (e: Exception) { BLUE_BRIGHT }
    }

    /** Menyiapkan semua bahan (sampul, latar, buram, kartu, orang hasil hapus latar). [scale] 1 = 1080x1620. */
    suspend fun prepare(
        ctx: Context, title: String, tracks: List<Track>, cardStyle: Int, scale: Float,
        bg: Uri?, poses: List<CardPose>?, cutout: Bitmap?,
    ): Scene = withContext(Dispatchers.Default) {
        val w = even(W * scale)
        val h = even(H * scale)
        val s = w / W
        val shown = tracks.take(4)
        val covers: List<Pair<Bitmap?, String>> = coroutineScope {
            shown.map { t -> async { loadCover(ctx, t.cover) to t.cover } }.awaitAll()
        }
        val photo = if (bg != null) try { loadPhoto(ctx, bg) } catch (e: Exception) { null } else null

        val bgBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bgBmp)
        c.scale(s, s)
        drawCardsBackground(c, covers.firstOrNull(), photo)
        text(c, "$title · ${tracks.size} lagu", W / 2f, 50f, 32f, 0xDDFFFFFF.toInt(), bold = true, center = true)
        val blur = blurOf(bgBmp)

        val cut = cutout?.let {
            val l = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val lc = Canvas(l)
            lc.scale(s, s)
            drawPhotoLayer(lc, it, tinted = false)
            l
        }

        val ps = poses?.takeIf { it.size == shown.size } ?: template(0, shown.size)
        val progress = floatArrayOf(0.62f, 0.18f, 0.08f, 0.34f)
        val cards = shown.indices.map { i ->
            val (b, u) = covers[i]
            val p = ps[i]
            val sprite = renderCardSprite(b, u, shown[i], p.scale * s, cardStyle, accentOf(b), progress[i % progress.size])
            CardSprite(p, sprite, cardStyle, i * 0.27f)
        }

        val pillW = 540f
        val pill = Bitmap.createBitmap((pillW * s).toInt().coerceAtLeast(2), (100f * s).toInt().coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val pc = Canvas(pill)
        pc.scale(s, s)
        pc.translate(-(W / 2f - 270f), -1452f)
        drawBrandPill(ctx, pc)

        Scene(w, h, s, bgBmp, blur, cut, cards, pill)
    }

    private const val CARD_PAD = 80f

    private fun renderCardSprite(bmp: Bitmap?, url: String, t: Track, k: Float, style: Int, accent: Int, progress: Float): Bitmap {
        val wu = CARD_W + 2 * CARD_PAD
        val hu = CARD_H + 2 * CARD_PAD
        val bm = Bitmap.createBitmap(Math.ceil((wu * k).toDouble()).toInt().coerceAtLeast(2), Math.ceil((hu * k).toDouble()).toInt().coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        c.scale(k, k)
        c.translate(wu / 2f, hu / 2f)
        drawCardFace(c, bmp, url, t, style, accent, progress)
        return bm
    }

    /**
     * Menggambar satu kartu pemutar berpusat di (0,0), ukuran CARD_W x CARD_H. [style] = jenis kartu.
     * Bila [lyric] diisi, baris lirik tampil di bawah artis (dipakai Video Lirik).
     */
    internal fun drawCardFace(
        c: Canvas, bmp: Bitmap?, url: String, t: Track, style: Int, accent: Int, progress: Float,
        lyric: String? = null, elapsedSec: Int = -1,
    ) {
        val cw = CARD_W
        val ch = CARD_H
        val pad = 28f
        val light = style == 4
        val main = if (light) 0xFF12151C.toInt() else 0xFFFFFFFF.toInt()
        val sub = if (light) 0xAA12151C.toInt() else 0xAAFFFFFF.toInt()
        val card = RectF(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f)

        // badan kartu
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style) {
            0 -> { body.color = 0xCC1E2230.toInt(); body.setShadowLayer(46f, 0f, 22f, 0x80000000.toInt()) }
            1 -> body.color = 0x30FFFFFF
            2 -> body.color = 0x12FFFFFF
            3 -> body.color = (accent and 0x00FFFFFF) or 0x99000000.toInt()
            4 -> body.color = 0xB8FFFFFF.toInt()
            else -> body.shader = LinearGradient(
                card.left, card.top, card.right, card.bottom,
                (accent and 0x00FFFFFF) or 0xE0000000.toInt(),
                (ColorUtils.blendARGB(accent, 0xFF000000.toInt(), 0.6f) and 0x00FFFFFF) or 0xE6000000.toInt(),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRoundRect(card, 52f, 52f, body)

        // tepi kaca: kilau kiri-atas + pantulan kanan-bawah (lebih tegas pada kartu bening)
        val strong = style == 2 || style == 1
        val edge = Paint(Paint.ANTI_ALIAS_FLAG)
        edge.style = Paint.Style.STROKE
        edge.strokeWidth = if (strong) 4f else 3f
        edge.shader = LinearGradient(card.left, card.top, card.right, card.bottom, intArrayOf(if (strong) 0xDDFFFFFF.toInt() else 0x77FFFFFF, 0x14FFFFFF, if (strong) 0x88FFFFFF.toInt() else 0x33FFFFFF), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(card, 52f, 52f, edge)
        if (strong) {
            val inner = Paint(Paint.ANTI_ALIAS_FLAG)
            inner.style = Paint.Style.STROKE
            inner.strokeWidth = 2f
            inner.shader = LinearGradient(card.left, card.top, card.left, card.bottom, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(card.left + 7f, card.top + 7f, card.right - 7f, card.bottom - 7f), 46f, 46f, inner)
        }

        // sampul
        val side = cw - 2f * pad
        val cover = RectF(card.left + pad, card.top + pad, card.right - pad, card.top + pad + side)
        drawCover(c, bmp, url, cover, 30f)

        val x0 = card.left + pad
        val x1 = card.right - pad
        val y0 = cover.bottom

        drawIcon(c, checkPath, x0 + 11f, y0 + 26f, 22f, sub)
        text(c, "Otacix", x0 + 28f, y0 + 33f, 21f, sub)

        val barY: Float
        val tyTime: Float
        val cyCtl: Float
        if (lyric == null) {
            text(c, t.title, x0, y0 + 82f, 40f, main, bold = true, maxW = side - 62f)
            text(c, t.artist, x0, y0 + 120f, 30f, sub, maxW = side - 62f)
            drawIcon(c, heartPath, x1 - 22f, y0 + 62f, 44f, main)
            barY = y0 + 148f; tyTime = y0 + 186f; cyCtl = y0 + 226f
        } else {
            text(c, t.title, x0, y0 + 72f, 36f, main, bold = true, maxW = side - 62f)
            text(c, t.artist, x0, y0 + 102f, 26f, sub, maxW = side - 62f)
            drawIcon(c, heartPath, x1 - 22f, y0 + 54f, 40f, main)
            text(c, lyric, x0, y0 + 142f, 27f, if (light) 0xFF12151C.toInt() else 0xFFFFE08A.toInt(), bold = true, maxW = side)
            barY = y0 + 168f; tyTime = y0 + 200f; cyCtl = y0 + 240f
        }

        // bilah progres
        val track = Paint(Paint.ANTI_ALIAS_FLAG)
        track.color = if (light) 0x33000000 else 0x44FFFFFF
        track.strokeWidth = 7f
        track.strokeCap = Paint.Cap.ROUND
        c.drawLine(x0, barY, x1, barY, track)
        val px = x0 + (x1 - x0) * progress.coerceIn(0f, 1f)
        val active = Paint(Paint.ANTI_ALIAS_FLAG)
        active.color = main
        active.strokeWidth = 7f
        active.strokeCap = Paint.Cap.ROUND
        c.drawLine(x0, barY, px, barY, active)
        c.drawCircle(px, barY, 12f, active)

        val elapsed = if (elapsedSec >= 0) elapsedSec else (t.dur * progress).toInt()
        text(c, fmtSec(elapsed), x0, tyTime, 21f, sub)
        text(c, "-" + fmtSec(t.dur - elapsed), x1, tyTime, 21f, sub, right = true)

        drawIcon(c, rwPath, -112f, cyCtl, 52f, main)
        drawIcon(c, pausePath, 0f, cyCtl, 56f, main)
        drawIcon(c, ffPath, 112f, cyCtl, 52f, main)
    }

    /** Bintang kilau 4 sudut berpendar, dipusatkan di (cx, cy) dengan jari-jari [r]. [a] 0..1 = kecerahan. */
    internal fun drawSparkle(c: Canvas, cx: Float, cy: Float, r: Float, a: Float, rot: Float = 0f) {
        if (a <= 0.02f || r < 1f) return
        val alpha = (a * 255f).toInt().coerceIn(0, 255)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(cx, cy, r * 1.25f, (alpha / 3 shl 24) or 0x00FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.25f, glow)
        val star = Path()
        star.moveTo(0f, -r)
        star.quadTo(0f, 0f, r * 0.62f, 0f)
        star.quadTo(0f, 0f, 0f, r)
        star.quadTo(0f, 0f, -r * 0.62f, 0f)
        star.quadTo(0f, 0f, 0f, -r)
        star.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = (alpha shl 24) or 0x00FFFFFF
        c.save()
        c.translate(cx, cy)
        c.rotate(rot)
        c.drawPath(star, p)
        c.save()
        c.rotate(45f)
        c.scale(0.55f, 0.55f)
        c.drawPath(star, p)
        c.restore()
        c.restore()
        val core = Paint(Paint.ANTI_ALIAS_FLAG)
        core.color = (alpha shl 24) or 0x00FFFFFF
        c.drawCircle(cx, cy, r * 0.12f, core)
    }

    /**
     * Menggambar satu momen animasi ke [out] (ukuran harus sama dengan scene).
     * Kartu melayang pelan & sedikit berayun, ada kilau cahaya yang menyapu kaca dan bintang berkelip.
     * Semua gerak periodik dalam [LIVE_SEC] detik, jadi video bisa diputar berulang mulus.
     */
    fun frame(sc: Scene, tSec: Float, out: Bitmap) {
        val c = Canvas(out)
        c.drawBitmap(sc.bg, 0f, 0f, null)
        val tau = (Math.PI * 2).toFloat()
        val ph = tSec / LIVE_SEC * tau
        val s = sc.s
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val mask = Paint(Paint.ANTI_ALIAS_FLAG)
        mask.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)   // dipakai dengan jalur terbalik: menghapus semua yang di luar kartu
        val unit = RectF(-CARD_W / 2f, -CARD_H / 2f, CARD_W / 2f, CARD_H / 2f)
        val bounds = RectF()
        val dst = RectF(0f, 0f, sc.w.toFloat(), sc.h.toFloat())

        val corners = ArrayList<FloatArray>()
        for (cs in sc.cards) {
            val p = cs.pose
            val ph0 = cs.phase * tau
            val dx = 7f * Math.sin((ph + ph0 + 1.3f).toDouble()).toFloat()
            val dy = 15f * Math.sin((ph + ph0).toDouble()).toFloat()
            val da = 1.7f * Math.sin((ph + ph0 + 0.7f).toDouble()).toFloat()
            val ks = 1f + 0.008f * Math.sin((2f * ph + ph0).toDouble()).toFloat()
            val cx = (p.x + dx) * s
            val cy = (p.y + dy) * s
            val ang = p.angle + da

            // matriks satuan-kartu -> piksel
            val m = Matrix()
            m.postScale(p.scale * ks * s, p.scale * ks * s)
            m.postRotate(ang)
            m.postTranslate(cx, cy)
            val path = Path()
            path.addRoundRect(unit, 52f, 52f, Path.Direction.CW)
            path.transform(m)
            path.computeBounds(bounds, true)
            val outside = Path(path)
            outside.fillType = Path.FillType.INVERSE_WINDING
            val lb = RectF(bounds.left - 4f, bounds.top - 4f, bounds.right + 4f, bounds.bottom + 4f)

            // latar kaca: bagian poster di belakang kartu diburamkan (tepi halus lewat mask)
            if (cs.style != 2) {
                val layer = c.saveLayer(lb, null)
                c.drawBitmap(sc.blur, null, dst, paint)
                c.drawPath(outside, mask)
                c.restoreToCount(layer)
            }

            // badan + isi kartu
            c.save()
            c.translate(cx, cy)
            c.rotate(ang)
            c.scale(ks, ks)
            c.drawBitmap(cs.sprite, -cs.sprite.width / 2f, -cs.sprite.height / 2f, paint)
            c.restore()

            // kilau cahaya menyapu kaca
            val u = ((tSec / LIVE_SEC) + cs.phase * 0.6f) % 1f
            val x0 = -CARD_W * 0.9f + u * CARD_W * 1.8f
            val layer2 = c.saveLayer(lb, null)
            c.save()
            c.concat(m)
            val band = Paint(Paint.ANTI_ALIAS_FLAG)
            band.shader = LinearGradient(x0 - 120f, -90f, x0 + 120f, 90f, intArrayOf(0x00FFFFFF, if (cs.style == 4) 0x66FFFFFF else 0x4DFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(unit, band)
            c.restore()
            c.drawPath(outside, mask)
            c.restoreToCount(layer2)

            // titik sudut untuk bintang (kanan-atas besar, kiri-bawah kecil)
            val pts = floatArrayOf(CARD_W / 2f - 34f, -CARD_H / 2f + 44f, -CARD_W / 2f + 64f, CARD_H / 2f - 150f)
            m.mapPoints(pts)
            corners.add(floatArrayOf(pts[0], pts[1], p.scale * ks * s, cs.phase))
            corners.add(floatArrayOf(pts[2], pts[3], p.scale * ks * s * 0.55f, cs.phase + 0.5f))
        }

        // bintang berkelip (di bawah orang hasil hapus latar, di atas kartu)
        for (cr in corners) {
            val tw = 0.5f + 0.5f * Math.sin((2f * ph + cr[3] * tau * 1.7f).toDouble()).toFloat()
            val a = Math.pow(tw.toDouble(), 1.6).toFloat()
            drawSparkle(c, cr[0], cr[1], 52f * cr[2] * (0.45f + 0.55f * a), 0.25f + 0.75f * a, rot = 6f * Math.sin((ph + cr[3] * tau).toDouble()).toFloat())
        }

        sc.cutout?.let { c.drawBitmap(it, 0f, 0f, null) }
        c.drawBitmap(sc.brand, (W / 2f - 270f) * s, 1452f * s, null)
    }

    internal fun drawBrandPill(ctx: Context, c: Canvas) {
        val pill = RectF(W / 2f - 270f, 1452f, W / 2f + 270f, 1552f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = 0x33FFFFFF
        c.drawRoundRect(pill, 50f, 50f, fill)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = 3f
        stroke.color = 0x77FFFFFF
        c.drawRoundRect(pill, 50f, 50f, stroke)

        val tile = RectF(pill.left + 14f, pill.top + 14f, pill.left + 14f + 150f, pill.bottom - 14f)
        val white = Paint(Paint.ANTI_ALIAS_FLAG)
        white.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(tile, 26f, 26f, white)
        BitmapFactory.decodeResource(ctx.resources, R.drawable.logo)?.let { logo ->
            val dst = RectF(tile.left + 12f, tile.top + 8f, tile.right - 12f, tile.bottom - 8f)
            val sc = minOf(dst.width() / logo.width, dst.height() / logo.height)
            val w = logo.width * sc
            val h = logo.height * sc
            val d = RectF(dst.centerX() - w / 2f, dst.centerY() - h / 2f, dst.centerX() + w / 2f, dst.centerY() + h / 2f)
            c.drawBitmap(logo, null, d, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        text(c, "Otacix", tile.right + 28f, pill.top + 52f, 44f, 0xFFFFFFFF.toInt(), bold = true, maxW = 300f)
        text(c, "by Oscar Mandala", tile.right + 29f, pill.top + 82f, 25f, YELLOW, bold = true, maxW = 320f)
    }

    class LiveFiles(val photo: File, val video: File)

    /**
     * Membuat Foto Live: gambar diam resolusi penuh + video animasi 3 detik, digabung jadi satu berkas Motion Photo (.jpg).
     * Video MP4-nya juga dikembalikan terpisah (untuk Status/Reels).
     */
    suspend fun exportLive(
        ctx: Context, title: String, tracks: List<Track>, cardStyle: Int, lite: Boolean,
        bg: Uri?, poses: List<CardPose>?, cutout: Bitmap?, onProgress: (Float) -> Unit,
    ): LiveFiles = withContext(Dispatchers.Default) {
        onProgress(0.02f)
        val still = render(ctx, title, tracks, 0, lite, bg, poses, cutout, cardStyle)
        val sc = prepare(ctx, title, tracks, cardStyle, if (lite) 2f / 3f else 0.8f, bg, poses, cutout)
        val dir = File(ctx.cacheDir, "posters").apply { mkdirs() }
        val mp4 = File(dir, "otacix-live.mp4")
        val fps = 30
        val n = (LIVE_SEC * fps).toInt()
        Mp4Encoder.encode(mp4, sc.w, sc.h, fps, n, 6_000_000, { i, b -> frame(sc, i / fps.toFloat(), b) }, { onProgress(0.05f + it * 0.9f) })
        val photo = MotionPhoto.build(still, mp4, File(dir, "otacix-live.jpg"), (STILL_T * 1_000_000f).toLong())
        onProgress(1f)
        LiveFiles(photo, mp4)
    }

    fun shareFile(ctx: Context, f: File, mime: String, chooser: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, chooser).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---- simpan & bagikan ----
    fun saveToGallery(ctx: Context, bmp: Bitmap, name: String = "otacix-poster-${System.currentTimeMillis()}.png"): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Otacix")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        return try {
            ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
        } catch (e: Exception) { false }
    }

    fun share(ctx: Context, bmp: Bitmap, chooser: String = "Bagikan poster") {
        val dir = File(ctx.cacheDir, "posters").apply { mkdirs() }
        val f = File(dir, "otacix-poster.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val i = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, chooser))
    }
}
