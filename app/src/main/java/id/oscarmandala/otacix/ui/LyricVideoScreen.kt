package id.oscarmandala.otacix.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import id.oscarmandala.otacix.data.LyricLine
import id.oscarmandala.otacix.data.Lyrics
import id.oscarmandala.otacix.util.LyricVideo
import id.oscarmandala.otacix.util.Mp4Encoder
import id.oscarmandala.otacix.util.PosterRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Video Lirik + Auto Edit: pilih bagian lirik, gaya, rasio, latar, huruf, rata -> video MP4 atau gambar untuk Status/Reels. */
@Composable
fun LyricVideoScreen(ui: UiState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p by OtacixApp.player.ui.collectAsStateWithLifecycle()
    val t = p.track

    // lirik
    var loading by remember(t?.id) { mutableStateOf(true) }
    var failed by remember(t?.id) { mutableStateOf(false) }
    var lines by remember(t?.id) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(t?.id, retry) {
        val tr = t ?: return@LaunchedEffect
        loading = true; failed = false
        try {
            val d = Lyrics.load(tr, force = retry > 0)
            lines = d?.lines?.filter { it.timeMs >= 0 && it.text.isNotBlank() }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true; lines = emptyList()
        }
        loading = false
    }

    // pengaturan
    var style by remember { mutableIntStateOf(2) }
    var ratio by remember { mutableIntStateOf(2) }
    var bgMode by remember { mutableIntStateOf(0) }
    var font by remember { mutableIntStateOf(0) }
    var weight by remember { mutableIntStateOf(2) }
    var align by remember { mutableIntStateOf(0) }
    var fontMenu by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(true) }
    val previewPos = remember { LongArray(1) }          // posisi pratinjau (ms dari awal bagian), dipakai tombol gambar
    var startMs by remember(t?.id) { mutableLongStateOf(0L) }
    var durMs by remember(t?.id) { mutableLongStateOf(15_000L) }
    var anchor by remember(t?.id) { mutableIntStateOf(-1) }

    fun autoEdit() {
        if (lines.isEmpty()) return
        val (s, d) = LyricVideo.autoSegment(lines)
        startMs = s; durMs = d; anchor = -1
        style = 2; ratio = 2; bgMode = 0
        toast(ctx, "Auto edit: bagian reff dipilih, gaya Kartu pemutar, 9:16")
    }
    // pertama kali lirik ada -> langsung pilih bagian terbaik
    LaunchedEffect(lines) {
        if (lines.isNotEmpty()) {
            val sel = ui.lyricSel
            if (sel != null) { startMs = sel.first; durMs = sel.second; ui.lyricSel = null }   // dipilih dari pemutar (tombol Bagikan)
            else { val (s, d) = LyricVideo.autoSegment(lines); startMs = s; durMs = d }
        }
    }

    fun tapLine(i: Int) {
        fun endOf(k: Int) = if (k + 1 < lines.size) lines[k + 1].timeMs else lines[k].timeMs + 4_000L
        if (anchor < 0) {
            anchor = i
            startMs = lines[i].timeMs
            durMs = (endOf(i) - startMs).coerceIn(3_000L, LyricVideo.MAX_SEC * 1000L)
        } else {
            val a = minOf(anchor, i); val b = maxOf(anchor, i)
            startMs = lines[a].timeMs
            durMs = (endOf(b) - startMs).coerceIn(3_000L, LyricVideo.MAX_SEC * 1000L)
            anchor = -1
        }
    }

    // sampul + warna
    var cover by remember(t?.cover) { mutableStateOf<Bitmap?>(null) }
    var accent by remember(t?.cover) { mutableIntStateOf(0xFF2B7BFF.toInt()) }
    LaunchedEffect(t?.cover) {
        val u = t?.cover ?: return@LaunchedEffect
        val b = try { PosterRenderer.loadCover(ctx, u) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        cover = b
        accent = withContext(Dispatchers.Default) { PosterRenderer.accentOf(b) }
    }

    // pratinjau bergerak (diputar berulang; ketuk untuk jeda)
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(t?.id, lines, style, ratio, bgMode, font, weight, align, startMs, durMs, cover, accent) {
        val tr = t
        if (tr == null || lines.isEmpty()) { preview = null; return@LaunchedEffect }
        val (pw, ph) = LyricVideo.dims(ratio, 0.4f)
        val r = withContext(Dispatchers.Default) {
            LyricVideo.Renderer(LyricVideo.Params(style, ratio, bgMode, font, weight, align), LyricVideo.Assets(tr, cover, accent), pw, ph, startMs, durMs, lines)
        }
        val bufs = arrayOf(Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888))
        var k = 0
        var posMs = 0L
        var last = System.nanoTime()
        var first = true
        while (isActive) {
            val now = System.nanoTime()
            if (playing) posMs = (posMs + (now - last) / 1_000_000L) % durMs.coerceAtLeast(1000L)
            last = now
            previewPos[0] = posMs
            if (playing || first) {
                withContext(Dispatchers.Default) { r.draw(bufs[k], posMs) }
                preview = bufs[k]
                k = k xor 1
                first = false
            }
            delay(50)
        }
    }

    // pembuatan video / gambar
    var progress by remember { mutableStateOf<Float?>(null) }
    var stage by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var resVideo by remember { mutableStateOf<LyricVideo.Result?>(null) }
    var resPreview by remember { mutableStateOf<Bitmap?>(null) }       // gambar hasil / cuplikan video hasil

    fun params() = LyricVideo.Params(style, ratio, bgMode, font, weight, align)

    fun make() {
        val tr = t ?: return
        if (progress != null || lines.isEmpty()) return
        job = scope.launch {
            progress = 0f; resVideo = null; resPreview = null
            try {
                stage = "Menyiapkan audio…"
                val audio = LyricVideo.fetchAudio(ctx, tr)
                stage = "Membuat video…"
                val res = LyricVideo.export(
                    ctx, params(), LyricVideo.Assets(tr, cover, accent),
                    lines, startMs, durMs, audio,
                ) { progress = it }
                resPreview = LyricVideo.renderStill(params(), LyricVideo.Assets(tr, cover, accent), lines, startMs, durMs, durMs / 2)
                resVideo = res
                when {
                    audio == null -> toast(ctx, "Audio tidak bisa diunduh, video dibuat tanpa suara")
                    !res.withAudio -> toast(ctx, "Format audio tidak cocok, video dibuat tanpa suara")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast(ctx, "Gagal membuat video: " + (e.message ?: e.javaClass.simpleName).take(80))
            } finally {
                progress = null
            }
        }
    }

    /** Tombol gambar: satu gambar diam dari momen pratinjau saat ini (jeda dulu untuk memilih momennya). */
    fun makeImage() {
        val tr = t ?: return
        if (progress != null || lines.isEmpty()) return
        scope.launch {
            try {
                val bmp = LyricVideo.renderStill(params(), LyricVideo.Assets(tr, cover, accent), lines, startMs, durMs, previewPos[0])
                resVideo = null; resPreview = bmp
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast(ctx, "Gagal membuat gambar: " + (e.message ?: e.javaClass.simpleName).take(80))
            }
        }
    }

    fun shareOut(pkg: String?, missing: String) {
        val v = resVideo
        val b = resPreview
        val ok = if (v != null) LyricVideo.share(ctx, v.file, pkg) else if (b != null) LyricVideo.shareImage(ctx, b, pkg) else true
        if (!ok) toast(ctx, missing)
    }

    fun saveOut() {
        val v = resVideo
        val b = resPreview
        val ok = if (v != null) Mp4Encoder.saveVideoToGallery(ctx, v.file, "otacix-lirik-${System.currentTimeMillis()}.mp4")
        else if (b != null) PosterRenderer.saveToGallery(ctx, b, "otacix-lirik-${System.currentTimeMillis()}.png") else false
        toast(ctx, if (ok) (if (v != null) "Tersimpan di Galeri › Movies/Otacix" else "Tersimpan di Galeri › Pictures/Otacix") else "Simpan langsung butuh Android 10+. Gunakan Bagikan.")
    }

    val ready = t != null && !loading && !failed && lines.isNotEmpty()
    val pr = progress
    val rp = resPreview

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                t == null -> Msg("Putar lagu dulu, lalu buka Video Lirik dari pemutar.")
                loading -> Msg("Memuat lirik…")
                failed -> Msg("Gagal memuat lirik. Periksa koneksi internetmu.\nKetuk untuk coba lagi.", Modifier.tap { retry++ })
                lines.isEmpty() -> Msg("Lagu ini belum punya lirik bertanda waktu, jadi belum bisa dibuat video.\nKetuk untuk coba lagi.", Modifier.tap { retry++ })
                else -> {
                    // ---------------- pratinjau (atau hasil)
                    val (dw, dh) = LyricVideo.dims(ratio)
                    Box(
                        Modifier.padding(top = 12.dp).widthIn(max = if (ratio == 3) 380.dp else 290.dp).fillMaxWidth(if (ratio == 3) 0.92f else 0.7f)
                            .clip(RoundedCornerShape(28.dp)).background(Panel).padding(10.dp)
                            .tap { if (rp == null && pr == null) playing = !playing },
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(dw.toFloat() / dh).clip(RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            val b = rp ?: preview
                            if (b != null) Image(b.asImageBitmap(), "Pratinjau", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            else Txt("Menyiapkan pratinjau…", 13.sp, color = Color.White.copy(alpha = 0.7f))
                            if (rp == null && pr == null && !playing && b != null) {
                                Box(Modifier.size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                                    Icon(Ic.Play, null, Modifier.size(28.dp), tint = Color.White)
                                }
                            }
                        }
                    }

                    when {
                        pr != null -> {
                            // ---------------- progres
                            Txt("$stage ${(pr * 100).toInt()}%", 16.sp, FontWeight.ExtraBold, modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp, top = 18.dp))
                            Box(Modifier.padding(horizontal = 24.dp, vertical = 10.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.2f))) {
                                Box(Modifier.fillMaxWidth(pr.coerceIn(0.02f, 1f)).fillMaxHeight().background(Color.White))
                            }
                            Txt("Jangan tutup layar ini dulu. Video dibuat sepanjang durasinya.", 12.sp, color = Color.White.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
                        }
                        rp != null -> {
                            // ---------------- hasil siap
                            val v = resVideo
                            Txt(
                                if (v == null) "Gambar siap" else if (v.withAudio) "Video siap (dengan suara)" else "Video siap (tanpa suara)",
                                17.sp, FontWeight.ExtraBold, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
                            )
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                item { WhiteBtn("Status WA") { shareOut("com.whatsapp", "WhatsApp tidak terpasang") } }
                                item { DarkBtn("Status WA Bisnis") { shareOut("com.whatsapp.w4b", "WhatsApp Bisnis tidak terpasang") } }
                                item { DarkBtn("Instagram") { shareOut("com.instagram.android", "Instagram tidak terpasang") } }
                                item { DarkBtn("Simpan") { saveOut() } }
                                item { DarkBtn("Lainnya") { shareOut(null, "") } }
                            }
                        }
                        else -> {
                            // ---------------- pengaturan (urutan sama dengan video)
                            Label("Gaya")
                            Seg(LyricVideo.styleNames, style) { style = it }
                            Label("Rasio")
                            Seg(LyricVideo.ratioNames, ratio) { ratio = it }

                            Label("Mulai")
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Txt("${fmtTime(startMs)} · ${fmt1(durMs).removeSuffix(",0")} dtk", 18.sp, FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                                Stepper({ startMs = (startMs - 500L).coerceAtLeast(0L) }, { startMs = (startMs + 500L).coerceAtMost(maxOf(0L, (t.dur * 1000L) - 3_000L)) })
                            }

                            Label("Latar")
                            Seg(LyricVideo.bgNames, bgMode) { bgMode = it }

                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Txt("Huruf", 12.sp, FontWeight.SemiBold, Muted, modifier = Modifier.weight(1f))
                                Box {
                                    Row(
                                        Modifier.tap { fontMenu = true }.clip(RoundedCornerShape(20.dp)).background(Panel).padding(horizontal = 18.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Txt(LyricVideo.fontNames[font], 15.sp, FontWeight.ExtraBold, family = if (font == 1) Rubik else Jakarta)
                                        Icon(Ic.Down, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = 0.8f))
                                    }
                                    DropdownMenu(expanded = fontMenu, onDismissRequest = { fontMenu = false }) {
                                        LyricVideo.fontNames.forEachIndexed { i, n ->
                                            DropdownMenuItem(text = { Text(n, fontFamily = if (i == 1) Rubik else Jakarta) }, onClick = { font = i; fontMenu = false })
                                        }
                                    }
                                }
                            }

                            Label("Ketebalan")
                            Seg(LyricVideo.weightNames, weight) { weight = it }
                            Label("Rata")
                            Seg(LyricVideo.alignNames, align) { align = it }

                            // ---- tambahan (di bawah, di luar tampilan awal): Durasi, Auto edit, pilih bagian lirik
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Txt("Durasi  ${fmt1(durMs).removeSuffix(",0")} dtk", 14.sp, FontWeight.SemiBold, Muted, modifier = Modifier.weight(1f))
                                Stepper({ durMs = (durMs - 500L).coerceAtLeast(3_000L) }, { durMs = (durMs + 500L).coerceAtMost(LyricVideo.MAX_SEC * 1000L) })
                            }
                            WhiteBtn("Auto edit") { autoEdit() }

                            // pilih bagian lirik
                            Label("Bagian lirik (ketuk baris awal, lalu baris akhir)")
                            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(210.dp).clip(RoundedCornerShape(22.dp)).background(Panel)) {
                                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    itemsIndexed(lines) { i, l ->
                                        val inRange = l.timeMs >= startMs - 1 && l.timeMs < startMs + durMs
                                        Txt(
                                            l.text, 16.sp, FontWeight.Bold,
                                            if (inRange) Yellow else Color.White.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth().tap { tapLine(i) },
                                        )
                                    }
                                }
                            }
                            if (anchor >= 0) Txt("Sekarang ketuk baris terakhir bagian yang kamu mau.", 12.sp, color = YellowSoft, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    Box(Modifier.height(24.dp))
                }
            }
        }

        // ---------------- bilah bawah
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                pr != null -> {
                    Spacer(Modifier.weight(1f))
                    Txt("Batal", 15.sp, FontWeight.ExtraBold, Muted, modifier = Modifier.tap { job?.cancel() }.padding(12.dp))
                }
                rp != null -> {
                    Txt("Ubah", 15.sp, FontWeight.ExtraBold, Muted, modifier = Modifier.tap { resVideo = null; resPreview = null; playing = true }.padding(12.dp))
                    Spacer(Modifier.weight(1f))
                    Txt("Selesai", 15.sp, FontWeight.ExtraBold, modifier = Modifier.tap { ui.lyricVideo = false }.padding(12.dp))
                }
                else -> {
                    Txt("Batal", 15.sp, FontWeight.ExtraBold, Muted, modifier = Modifier.tap { ui.lyricVideo = false }.padding(12.dp))
                    Spacer(Modifier.weight(1f))
                    if (ready) {
                        IconBtn(Ic.Image, 44.dp, 22.dp) { makeImage() }
                        IconBtn(if (playing) Ic.Pause else Ic.Play, 44.dp, 22.dp) { playing = !playing }
                        WhiteBtn("Buat video") { make() }
                    }
                }
            }
        }
    }
}

private val Panel = Color(0xFF1C1E23)
private val PanelSel = Color(0xFF5C5F66)
private val Muted = Color(0xFF9EA1A8)

@Composable
private fun WhiteBtn(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.tap(onClick).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(horizontal = 22.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Txt(text, 15.sp, FontWeight.ExtraBold, Color.Black, maxLines = 1)
    }
}

@Composable
private fun DarkBtn(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.tap(onClick).clip(RoundedCornerShape(24.dp)).background(Panel).padding(horizontal = 22.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Txt(text, 15.sp, FontWeight.ExtraBold, Color.White, maxLines = 1)
    }
}

private fun fmt1(ms: Long): String = String.format("%.1f", ms / 1000f).replace('.', ',')

@Composable
private fun Msg(text: String, modifier: Modifier = Modifier) {
    Txt(text, 14.sp, color = Color.White.copy(alpha = 0.7f), align = TextAlign.Center, modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 60.dp))
}

@Composable
private fun Label(text: String) {
    Txt(text, 12.sp, FontWeight.SemiBold, Muted, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 6.dp))
}

/** Kontrol segmen seperti di video: satu baris, pilihan aktif disorot. */
@Composable
private fun Seg(names: List<String>, sel: Int, onSel: (Int) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(3.dp),
    ) {
        names.forEachIndexed { i, n ->
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                    .background(if (i == sel) PanelSel else Color.Transparent)
                    .tap { onSel(i) }.padding(vertical = 11.dp, horizontal = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Txt(n, 13.sp, if (i == sel) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, align = TextAlign.Center)
            }
        }
    }
}

/** Pasangan tombol −0,5 dtk | +0,5 dtk. */
@Composable
private fun Stepper(minus: () -> Unit, plus: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(16.dp)).background(Panel), verticalAlignment = Alignment.CenterVertically) {
        Txt("−0,5 dtk", 14.sp, FontWeight.Bold, modifier = Modifier.tap(minus).padding(horizontal = 16.dp, vertical = 12.dp))
        Box(Modifier.width(1.dp).height(20.dp).background(Color.White.copy(alpha = 0.2f)))
        Txt("+0,5 dtk", 14.sp, FontWeight.Bold, modifier = Modifier.tap(plus).padding(horizontal = 16.dp, vertical = 12.dp))
    }
}
