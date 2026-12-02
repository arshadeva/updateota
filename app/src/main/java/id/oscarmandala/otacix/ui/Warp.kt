package id.oscarmandala.otacix.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.data.PlayLog
import id.oscarmandala.otacix.data.Warp
import id.oscarmandala.otacix.util.PosterRenderer
import id.oscarmandala.otacix.util.WarpRenderer
import kotlinx.coroutines.launch

/** Otacix Warp: rekap bulanan ala Wrapped. Poster 4 halaman, bisa memakai foto sendiri dan tema warna apa pun. */
@Composable
fun WarpScreen(ui: UiState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = OtacixApp.store
    val db by store.db.collectAsStateWithLifecycle()
    val themeIdx by store.theme.collectAsStateWithLifecycle()

    val evs = remember { PlayLog.read(ctx) }
    val months = remember(evs) { Warp.monthsWithData(evs) }
    var monthSel by remember { mutableIntStateOf(months.firstOrNull() ?: PlayLog.currentMonthKey()) }
    val hasAnything = months.isNotEmpty() || db.history.isNotEmpty()
    val stats = remember(evs, monthSel, db.history.size) {
        if (months.isEmpty()) Warp.fromHistory(db) else Warp.compute(evs, monthSel)
    }

    var palIdx by remember { mutableIntStateOf(themeIdx) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var previews by remember { mutableStateOf<List<Bitmap?>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val pager = rememberPagerState { WarpRenderer.PAGES }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? -> if (u != null) photoUri = u }

    LaunchedEffect(photoUri) {
        val u = photoUri
        photo = if (u == null) null else runCatching { PosterRenderer.loadPhoto(ctx, u) }.getOrNull()
    }
    LaunchedEffect(stats, palIdx, photo) {
        if (!hasAnything) return@LaunchedEffect
        busy = true
        val out = ArrayList<Bitmap?>()
        val th = AppTheme.values()[palIdx.coerceIn(0, AppTheme.values().lastIndex)]
        for (p in 0 until WarpRenderer.PAGES) {
            out += runCatching { WarpRenderer.render(ctx, stats, p, th, photo, 0.5f) }.getOrNull()
            previews = out.toList()
        }
        busy = false
    }

    fun export(all: Boolean, share: Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            val th = AppTheme.values()[palIdx.coerceIn(0, AppTheme.values().lastIndex)]
            val pages = if (all) (0 until WarpRenderer.PAGES).toList() else listOf(pager.currentPage)
            var ok = 0
            var last: Bitmap? = null
            for (p in pages) {
                val bmp = runCatching { WarpRenderer.render(ctx, stats, p, th, photo, 1f) }.getOrNull() ?: continue
                last = bmp
                if (share && !all) { PosterRenderer.share(ctx, bmp, "Bagikan Warp"); ok++ }
                else if (PosterRenderer.saveToGallery(ctx, bmp, "otacix-warp-${stats.key}-${p + 1}.png")) ok++
            }
            if (!share || all) {
                if (ok == 0 && last != null) PosterRenderer.share(ctx, last, "Bagikan Warp")
                else toast(ctx, if (ok == pages.size) "Tersimpan di Galeri › Pictures/Otacix" else "Sebagian gagal disimpan")
            }
            saving = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBtn(Ic.Close, 44.dp, 22.dp, glass = true) { ui.warp = false }
            Column(Modifier.weight(1f)) {
                Txt("Otacix Warp", 22.sp, FontWeight.ExtraBold)
                Txt(PlayLog.monthLabel(stats.key) + if (stats.sample) " · contoh" else "", 12.5.sp, color = Color.White.copy(alpha = 0.65f))
            }
        }

        if (!hasAnything) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Txt(
                    "Belum ada data. Putar beberapa lagu (dihitung setelah 30 detik), lalu kembali ke sini. Posternya terisi otomatis sepanjang bulan.",
                    14.sp, color = Color.White.copy(alpha = 0.7f), align = TextAlign.Center,
                )
            }
            return@Column
        }

        if (months.size > 1) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(months) { m -> Chip(PlayLog.monthLabel(m), m == monthSel) { monthSel = m } }
            }
        }
        if (stats.sample) Txt(
            "Belum ada catatan bulanan, jadi ini contoh dari riwayat lamamu. Warp asli mulai terkumpul sejak versi ini.",
            12.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
        )

        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 40.dp), pageSpacing = 14.dp) { page ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val b = previews.getOrNull(page)
                if (b != null) {
                    Image(
                        b.asImageBitmap(), "Halaman Warp ${page + 1}",
                        Modifier.fillMaxHeight().aspectRatio(9f / 16f).clip(RoundedCornerShape(22.dp)),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Box(Modifier.fillMaxHeight().aspectRatio(9f / 16f).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Yellow, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
            for (i in 0 until WarpRenderer.PAGES) {
                Box(Modifier.padding(3.dp).size(if (pager.currentPage == i) 9.dp else 7.dp).clip(CircleShape).background(if (pager.currentPage == i) Yellow else Color.White.copy(alpha = 0.35f)))
            }
        }

        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AppTheme.values().toList()) { th -> Chip(th.label, th.ordinal == palIdx) { palIdx = th.ordinal } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(if (photoUri == null) "Pakai fotoku" else "Ganti foto", Ic.Image, modifier = Modifier.weight(1f)) { picker.launch("image/*") }
            if (photoUri != null) PillButton("Hapus foto", Ic.Delete) { photoUri = null }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(if (saving) "Memproses…" else "Simpan", Ic.Download, primary = true, modifier = Modifier.weight(1f)) { export(all = false, share = false) }
            PillButton("Semua", Ic.Library) { export(all = true, share = false) }
            PillButton("Bagikan", Ic.Share) { export(all = false, share = true) }
        }
    }
}

/** Kartu di Beranda: pintasan ke Warp. Tampil menonjol di awal bulan saat rekap bulan lalu siap. */
@Composable
fun WarpCard(ui: UiState) {
    val ctx = LocalContext.current
    val (title, sub) = remember {
        val evs = PlayLog.read(ctx)
        val cur = PlayLog.currentMonthKey()
        val prev = PlayLog.prevMonthKey()
        val day = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH)
        val months = Warp.monthsWithData(evs)
        when {
            day <= 10 && prev in months -> {
                val m = Warp.compute(evs, prev).minutes
                "Warp ${PlayLog.monthLabel(prev)} sudah siap" to "$m menit mendengarkan. Lihat artis & lagu teratasmu, lalu bagikan posternya."
            }
            cur in months -> {
                val m = Warp.compute(evs, cur).minutes
                "Warp bulan ini" to "$m menit sejauh ini. Posternya terus diperbarui."
            }
            else -> "Otacix Warp" to "Rekap musik bulananmu ala Wrapped: artis & lagu teratas, poster dengan fotomu sendiri."
        }
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().tap { ui.warp = true }
            .glass(RoundedCornerShape(28.dp), strength = 1.4f).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Txt(title, 18.sp, FontWeight.ExtraBold, Yellow)
            Txt(sub, 13.sp, color = Color.White.copy(alpha = 0.75f), modifier = Modifier.padding(top = 4.dp))
        }
        androidx.compose.material3.Icon(Ic.Sparkle, null, Modifier.size(34.dp), tint = YellowSoft)
    }
}
