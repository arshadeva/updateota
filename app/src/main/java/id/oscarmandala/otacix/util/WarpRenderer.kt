package id.oscarmandala.otacix.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import id.oscarmandala.otacix.R
import id.oscarmandala.otacix.data.PlayLog
import id.oscarmandala.otacix.data.WarpStats
import id.oscarmandala.otacix.ui.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/** Menggambar poster Otacix Warp (1080x1920) langsung dengan Canvas. Halaman: 0 ringkasan, 1 artis, 2 lagu, 3 kepribadian. */
object WarpRenderer {
    const val PAGES = 4
    private const val W = 1080f
    private const val H = 1920f
    private const val WHITE = 0xFFFFFFFF.toInt()

    private class Pal(val bg1: Int, val bg2: Int, val blob1: Int, val blob2: Int, val accent: Int, val soft: Int, val comic: Boolean)

    private fun palOf(t: AppTheme) = Pal(
        t.navyMid.toArgb(), t.navy.toArgb(), t.blue.toArgb(), t.blueBright.toArgb(),
        t.accent.toArgb(), t.accentSoft.toArgb(), t == AppTheme.KOMIK,
    )

    private fun withAlpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)
    private fun num(n: Int): String = NumberFormat.getIntegerInstance(Locale("id", "ID")).format(n)

    private class Fonts(val black: Typeface, val bold: Typeface, val med: Typeface)

    private fun fonts(ctx: Context): Fonts {
        fun f(id: Int, fb: Typeface) = try { ResourcesCompat.getFont(ctx, id) ?: fb } catch (e: Exception) { fb }
        return Fonts(
            f(R.font.rubik_black, Typeface.DEFAULT_BOLD),
            f(R.font.plusjakartasans_bold, Typeface.DEFAULT_BOLD),
            f(R.font.plusjakartasans_medium, Typeface.DEFAULT),
        )
    }

    suspend fun render(ctx: Context, st: WarpStats, page: Int, theme: AppTheme, photo: Bitmap?, scale: Float = 1f): Bitmap =
        withContext(Dispatchers.Default) {
            val pal = palOf(theme)
            val fn = fonts(ctx)
            val urls = (st.artists.take(5).map { it.cover } + st.tracks.take(5).map { it.cover }).filter { it.isNotEmpty() }.distinct()
            val covers = HashMap<String, Bitmap?>()
            coroutineScope { urls.map { u -> async { u to PosterRenderer.loadCover(ctx, u) } }.awaitAll() }.forEach { covers[it.first] = it.second }

            val bmp = Bitmap.createBitmap((W * scale).toInt(), (H * scale).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.scale(scale, scale)
            background(c, pal, photo)
            header(ctx, c, st, pal, fn)
            when (page) {
                0 -> pageSummary(c, st, pal, fn, covers, photo != null)
                1 -> pageArtists(c, st, pal, fn, covers, photo != null)
                2 -> pageTracks(c, st, pal, fn, covers, photo != null)
                else -> pagePersona(c, st, pal, fn, photo != null)
            }
            tx(c, "Dibuat dengan Otacix · by Oscar Mandala", W / 2f, H - 50f, 28f, 0x99FFFFFF.toInt(), fn.med, Paint.Align.CENTER)
            bmp
        }

    // ------------------------------------------------------------------ dasar gambar

    private fun tx(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface, align: Paint.Align = Paint.Align.LEFT, maxW: Float = 960f) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.textSize = size; tp.color = color; tp.typeface = tf; tp.textAlign = align
        c.drawText(TextUtils.ellipsize(s, tp, maxW, TextUtils.TruncateAt.END).toString(), x, y, tp)
    }

    /** Membungkus teks per kata agar muat [maxW]; maksimal [maxLines] baris. */
    private fun wrap(s: String, size: Float, tf: Typeface, maxW: Float, maxLines: Int): List<String> {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).also { it.textSize = size; it.typeface = tf }
        val out = ArrayList<String>()
        var line = ""
        for (w in s.split(" ")) {
            val t = if (line.isEmpty()) w else "$line $w"
            if (tp.measureText(t) <= maxW || line.isEmpty()) line = t else { out += line; line = w }
        }
        if (line.isNotEmpty()) out += line
        return out.take(maxLines)
    }

    private fun background(c: Canvas, pal: Pal, photo: Bitmap?) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(pal.bg1, pal.bg2), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        if (photo != null && photo.width > 0 && photo.height > 0) {
            val sc = maxOf(W / photo.width, H / photo.height)
            val m = Matrix()
            m.setScale(sc, sc)
            m.postTranslate((W - photo.width * sc) / 2f, (H - photo.height * sc) / 2f)
            c.drawBitmap(photo, m, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            val tint = Paint(Paint.ANTI_ALIAS_FLAG)
            tint.shader = LinearGradient(0f, 0f, 0f, H, withAlpha(pal.bg2, 0x66), withAlpha(pal.bg2, 0xDD), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, tint)
            return
        }
        fun blob(color: Int, cx: Float, cy: Float, r: Float) {
            p.shader = RadialGradient(cx, cy, r, withAlpha(color, 0x99), withAlpha(color, 0), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, p)
        }
        blob(pal.blob2, 120f, 300f, 900f)
        blob(pal.accent, W - 60f, 120f, 640f)
        blob(pal.blob1, W * 0.85f, H * 0.78f, 900f)
        if (pal.comic) {
            // titik halftone
            p.shader = null
            val step = 44f
            var row = 0
            var y = 0f
            while (y < H + step) {
                var x = if (row % 2 == 0) 0f else step / 2f
                while (x < W + step) {
                    val t = ((x + y) / (W + H)).coerceIn(0f, 1f)
                    val r = 17f * (1f - t) * (1f - t) + 2f * (1f - t)
                    if (r > 1f) { p.color = withAlpha(if (t < 0.5f) pal.blob1 else pal.blob2, 0x55); c.drawCircle(x, y, r, p) }
                    x += step
                }
                y += step * 0.86f
                row++
            }
        }
    }

    private fun panel(c: Canvas, r: RectF, rad: Float, pal: Pal, photo: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (pal.comic) {
            p.color = 0xFF000000.toInt()
            c.drawRoundRect(RectF(r.left + 12f, r.top + 12f, r.right + 12f, r.bottom + 12f), rad, rad, p)
            p.color = withAlpha(pal.bg1, 0xF2)
            c.drawRoundRect(r, rad, rad, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = WHITE
            c.drawRoundRect(r, rad, rad, p)
        } else {
            p.color = if (photo) 0x66000000 else 0x26FFFFFF
            c.drawRoundRect(r, rad, rad, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f
            p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(0xCCFFFFFF.toInt(), 0x22FFFFFF, 0x66FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, rad, rad, p)
        }
    }

    private fun header(ctx: Context, c: Canvas, st: WarpStats, pal: Pal, fn: Fonts) {
        val tile = RectF(W - 60f - 200f, 70f, W - 60f, 70f + 96f)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE }
        c.drawRoundRect(tile, 28f, 28f, bg)
        BitmapFactory.decodeResource(ctx.resources, R.drawable.logo)?.let { logo ->
            val dst = RectF(tile.left + 16f, tile.top + 10f, tile.right - 16f, tile.bottom - 10f)
            val sc = minOf(dst.width() / logo.width, dst.height() / logo.height)
            val w = logo.width * sc
            val h = logo.height * sc
            c.drawBitmap(logo, null, RectF(dst.centerX() - w / 2, dst.centerY() - h / 2, dst.centerX() + w / 2, dst.centerY() + h / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        tx(c, "OTACIX WARP", 70f, 120f, 54f, pal.accent, fn.black)
        tx(c, PlayLog.monthLabel(st.key).uppercase(Locale("id", "ID")), 70f, 172f, 34f, 0xDDFFFFFF.toInt(), fn.bold)
        if (st.sample) tx(c, "CONTOH DARI RIWAYAT", 70f, 214f, 26f, pal.soft, fn.bold)
    }

    private fun cover(c: Canvas, covers: Map<String, Bitmap?>, url: String, r: RectF, radius: Float) =
        PosterRenderer.drawCover(c, covers[url], url, r, radius)

    private fun empty(c: Canvas, fn: Fonts, msg: String) {
        tx(c, msg, W / 2f, 900f, 40f, 0xCCFFFFFF.toInt(), fn.bold, Paint.Align.CENTER)
    }

    // ------------------------------------------------------------------ halaman

    private fun pageSummary(c: Canvas, st: WarpStats, pal: Pal, fn: Fonts, covers: Map<String, Bitmap?>, photo: Boolean) {
        tx(c, num(st.minutes), 70f, 470f, 190f, WHITE, fn.black)
        val hours = st.minutes / 60
        tx(c, "menit mendengarkan" + if (hours >= 1) "  ·  ± $hours jam" else "", 70f, 536f, 40f, pal.soft, fn.bold)

        val pa = RectF(60f, 600f, W - 60f, 1060f)
        panel(c, pa, 44f, pal, photo)
        tx(c, "ARTIS TERATAS", 100f, 666f, 34f, pal.accent, fn.black)
        st.artists.take(5).forEachIndexed { i, a ->
            val y0 = 700f + i * 70f
            tx(c, "${i + 1}", 100f, y0 + 40f, 36f, pal.accent, fn.black)
            cover(c, covers, a.cover, RectF(150f, y0, 150f + 56f, y0 + 56f), 28f)
            tx(c, a.name, 228f, y0 + 40f, 36f, WHITE, fn.bold, maxW = 560f)
            tx(c, "${num(a.minutes)} mnt", W - 100f, y0 + 38f, 28f, pal.soft, fn.med, Paint.Align.RIGHT, 200f)
        }
        if (st.artists.isEmpty()) tx(c, "Belum ada data artis", 100f, 760f, 32f, 0xAAFFFFFF.toInt(), fn.med)

        val pt = RectF(60f, 1090f, W - 60f, 1560f)
        panel(c, pt, 44f, pal, photo)
        tx(c, "LAGU TERATAS", 100f, 1156f, 34f, pal.accent, fn.black)
        st.tracks.take(5).forEachIndexed { i, t ->
            val y0 = 1190f + i * 70f
            tx(c, "${i + 1}", 100f, y0 + 40f, 36f, pal.accent, fn.black)
            cover(c, covers, t.cover, RectF(150f, y0, 150f + 56f, y0 + 56f), 12f)
            tx(c, t.title, 228f, y0 + 26f, 30f, WHITE, fn.bold, maxW = 560f)
            tx(c, t.artist, 228f, y0 + 54f, 23f, 0xAAFFFFFF.toInt(), fn.med, maxW = 560f)
            tx(c, "${t.plays}×", W - 100f, y0 + 38f, 28f, pal.soft, fn.med, Paint.Align.RIGHT, 160f)
        }
        if (st.tracks.isEmpty()) tx(c, "Belum ada data lagu", 100f, 1250f, 32f, 0xAAFFFFFF.toInt(), fn.med)

        val labels = listOf("LAGU UNIK" to st.uniqueTracks, "ARTIS" to st.uniqueArtists, "HARI AKTIF" to st.activeDays)
        labels.forEachIndexed { i, (l, v) ->
            val x = 60f + i * 330f
            panel(c, RectF(x, 1600f, x + 300f, 1790f), 36f, pal, photo)
            tx(c, num(v), x + 150f, 1690f, 70f, WHITE, fn.black, Paint.Align.CENTER, 270f)
            tx(c, l, x + 150f, 1750f, 26f, pal.soft, fn.bold, Paint.Align.CENTER, 270f)
        }
    }

    private fun pageArtists(c: Canvas, st: WarpStats, pal: Pal, fn: Fonts, covers: Map<String, Bitmap?>, photo: Boolean) {
        tx(c, "ARTIS TERATASMU", 70f, 330f, 66f, WHITE, fn.black)
        val top = st.artists.firstOrNull()
        if (top == null) { empty(c, fn, "Belum ada data artis bulan ini"); return }
        cover(c, covers, top.cover, RectF(280f, 400f, 800f, 920f), 260f)
        tx(c, "#1", 540f, 1010f, 54f, pal.accent, fn.black, Paint.Align.CENTER)
        val lines = wrap(top.name, 84f, fn.black, 940f, 2)
        lines.forEachIndexed { i, l -> tx(c, l, 540f, 1090f + i * 92f, 84f, WHITE, fn.black, Paint.Align.CENTER, 960f) }
        val sy = 1090f + lines.size * 92f - 20f
        tx(c, "${num(top.minutes)} menit · ${top.plays}× diputar", 540f, sy + 20f, 38f, pal.soft, fn.bold, Paint.Align.CENTER)

        val rest = st.artists.drop(1).take(4)
        if (rest.isNotEmpty()) {
            val y0 = 1310f
            val h = rest.size * 100f + 40f
            panel(c, RectF(60f, y0, W - 60f, y0 + h), 44f, pal, photo)
            rest.forEachIndexed { i, a ->
                val y = y0 + 30f + i * 100f
                tx(c, "${i + 2}", 100f, y + 58f, 40f, pal.accent, fn.black)
                cover(c, covers, a.cover, RectF(160f, y, 160f + 80f, y + 80f), 40f)
                tx(c, a.name, 270f, y + 54f, 40f, WHITE, fn.bold, maxW = 500f)
                tx(c, "${num(a.minutes)} mnt", W - 100f, y + 52f, 30f, pal.soft, fn.med, Paint.Align.RIGHT, 220f)
            }
        }
    }

    private fun pageTracks(c: Canvas, st: WarpStats, pal: Pal, fn: Fonts, covers: Map<String, Bitmap?>, photo: Boolean) {
        tx(c, "LAGU TERATASMU", 70f, 330f, 66f, WHITE, fn.black)
        val top = st.tracks.firstOrNull()
        if (top == null) { empty(c, fn, "Belum ada data lagu bulan ini"); return }
        cover(c, covers, top.cover, RectF(280f, 400f, 800f, 920f), 56f)
        tx(c, "#1", 540f, 1010f, 54f, pal.accent, fn.black, Paint.Align.CENTER)
        val lines = wrap(top.title, 70f, fn.black, 940f, 2)
        lines.forEachIndexed { i, l -> tx(c, l, 540f, 1085f + i * 78f, 70f, WHITE, fn.black, Paint.Align.CENTER, 960f) }
        val sy = 1085f + lines.size * 78f - 18f
        tx(c, top.artist, 540f, sy + 22f, 40f, 0xCCFFFFFF.toInt(), fn.bold, Paint.Align.CENTER)
        tx(c, "diputar ${top.plays}×", 540f, sy + 76f, 36f, pal.soft, fn.bold, Paint.Align.CENTER)

        val rest = st.tracks.drop(1).take(4)
        if (rest.isNotEmpty()) {
            val y0 = 1330f
            val h = rest.size * 100f + 40f
            panel(c, RectF(60f, y0, W - 60f, y0 + h), 44f, pal, photo)
            rest.forEachIndexed { i, t ->
                val y = y0 + 30f + i * 100f
                tx(c, "${i + 2}", 100f, y + 58f, 40f, pal.accent, fn.black)
                cover(c, covers, t.cover, RectF(160f, y, 160f + 80f, y + 80f), 16f)
                tx(c, t.title, 270f, y + 38f, 34f, WHITE, fn.bold, maxW = 560f)
                tx(c, t.artist, 270f, y + 70f, 26f, 0xAAFFFFFF.toInt(), fn.med, maxW = 560f)
                tx(c, "${t.plays}×", W - 100f, y + 52f, 32f, pal.soft, fn.med, Paint.Align.RIGHT, 150f)
            }
        }
    }

    private fun pagePersona(c: Canvas, st: WarpStats, pal: Pal, fn: Fonts, photo: Boolean) {
        tx(c, "KEPRIBADIAN MUSIKMU", 70f, 330f, 56f, WHITE, fn.black)
        val lines = wrap(st.persona.uppercase(Locale("id", "ID")), 120f, fn.black, 940f, 3)
        lines.forEachIndexed { i, l -> tx(c, l, 540f, 620f + i * 130f, 120f, pal.accent, fn.black, Paint.Align.CENTER, 980f) }
        val dy = 620f + lines.size * 130f
        wrap(st.personaDesc, 40f, fn.med, 900f, 4).forEachIndexed { i, l ->
            tx(c, l, 540f, dy + i * 56f, 40f, 0xE6FFFFFF.toInt(), fn.med, Paint.Align.CENTER, 960f)
        }
        val rows = listOf(
            "Jam puncak" to String.format(Locale.US, "%02d.00 – %02d.00", st.peakHour, (st.peakHour + 1) % 24),
            "Hari terbaik" to if (st.bestDayMinutes > 0) "${st.bestDayLabel} · ${num(st.bestDayMinutes)} mnt" else "-",
            "Total putaran" to num(st.plays),
            "Hari aktif" to "${st.activeDays} hari",
        )
        val y0 = 1300f
        panel(c, RectF(60f, y0, W - 60f, y0 + 4 * 100f + 40f), 44f, pal, photo)
        rows.forEachIndexed { i, (l, v) ->
            val y = y0 + 80f + i * 100f
            tx(c, l, 100f, y, 36f, pal.soft, fn.bold, maxW = 380f)
            tx(c, v, W - 100f, y, 38f, WHITE, fn.black, Paint.Align.RIGHT, 520f)
        }
    }
}
