package id.oscarmandala.otacix.island

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.data.LyricsData
import id.oscarmandala.otacix.data.Lyrics
import id.oscarmandala.otacix.data.Track
import id.oscarmandala.otacix.player.PlayerUi
import id.oscarmandala.otacix.player.Progress
import id.oscarmandala.otacix.ui.Cover
import id.oscarmandala.otacix.ui.IconBtn
import id.oscarmandala.otacix.ui.Ic
import id.oscarmandala.otacix.ui.PaletteUtil
import id.oscarmandala.otacix.ui.ThinBar
import id.oscarmandala.otacix.ui.Txt
import id.oscarmandala.otacix.ui.fmtTime
import id.oscarmandala.otacix.ui.rainbowRim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val ExpandedH = 236.dp
private val CollapsedW = 138.dp
private val CollapsedH = 34.dp

/**
 * Isi jendela Dynamic Island. Kaca bening (liquid glass) bergaya iPhone: kecil (sampul + bar equalizer), diketuk membesar
 * melayang dengan pegas. Geser ke atas / ketuk di luar / diam 8 detik -> mengecil lagi.
 */
@Composable
fun IslandRoot(expanded: Boolean, setExpanded: (Boolean) -> Unit, openApp: () -> Unit) {
    val player = OtacixApp.player
    val p by player.ui.collectAsState()
    val t = p.track ?: return
    val prog by player.progress.collectAsState()
    val ctx = LocalContext.current

    var accent by remember { mutableStateOf(Color(0xFF7FD8FF)) }
    LaunchedEffect(t.cover) { PaletteUtil.accentFor(ctx, t.cover)?.let { accent = it } }

    val screenW = LocalConfiguration.current.screenWidthDp
    val maxW = (screenW - 24).coerceIn(240, 380)
    val spec = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.72f, stiffness = 380f)
    val w by animateDpAsState(if (expanded) maxW.dp else CollapsedW, spec, label = "w")
    val h by animateDpAsState(if (expanded) ExpandedH else CollapsedH, spec, label = "h")
    val r by animateDpAsState(if (expanded) 38.dp else 17.dp, spec, label = "r")
    val shape = RoundedCornerShape(r)

    // diam 8 detik -> mengecil
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(expanded, touches) {
        if (expanded) { delay(8_000); setExpanded(false) }
    }

    Box(
        Modifier
            .width(w).height(h)
            .clip(shape)
            // liquid glass: kaca bening keabu-abuan, bukan hitam pekat. Dasar gelap tipis supaya teks tetap terbaca di atas aplikasi apa pun.
            .background(Color.Black.copy(alpha = 0.38f))
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.10f))))
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.22f, size.height * 0.08f), radius = size.maxDimension * 0.7f,
                    )
                )
            }
            .rainbowRim(shape, 0.55f)
            .border(
                1.dp,
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.50f))),
                shape,
            )
            .then(
                if (!expanded) Modifier.pointerInput(Unit) {
                    detectTapGestures(onTap = { setExpanded(true) }, onLongPress = { openApp() })
                } else Modifier
                    .pointerInput(Unit) {
                        awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touches++ } }
                    }
                    .pointerInput(Unit) {
                        var acc = 0f
                        detectVerticalDragGestures(
                            onDragStart = { acc = 0f },
                            onDragEnd = { if (acc < -40f) setExpanded(false); acc = 0f },
                            onDragCancel = { acc = 0f },
                        ) { _, d -> acc += d }
                    }
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Crossfade(targetState = expanded, animationSpec = tween(220), label = "island") { ex ->
            if (ex) {
                Box(Modifier.requiredSize(maxW.dp, ExpandedH)) { ExpandedBody(t, p, prog, accent, openApp) }
            } else {
                Row(
                    Modifier.requiredSize(CollapsedW, CollapsedH).padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(t.cover, Modifier.size(22.dp), 11.dp)
                    Spacer(Modifier.weight(1f))
                    EqBars(p.playing, accent, Modifier.padding(end = 6.dp).size(20.dp, 14.dp))
                }
            }
        }
    }
}

@Composable
private fun ExpandedBody(t: Track, p: PlayerUi, prog: Progress, accent: Color, openApp: () -> Unit) {
    val player = OtacixApp.player

    // posisi lagu yang dihaluskan (progres dari pemutar hanya masuk tiap 500 ms)
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(p.playing, prog.pos, p.speed) {
        val t0 = SystemClock.elapsedRealtime()
        pos = prog.pos
        while (p.playing) {
            pos = prog.pos + ((SystemClock.elapsedRealtime() - t0) * p.speed).toLong()
            delay(60)
        }
    }
    val frac = if (prog.dur > 0) (pos.toFloat() / prog.dur).coerceIn(0f, 1f) else 0f
    var drag by remember { mutableStateOf<Float?>(null) }

    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.pointerInput(Unit) { detectTapGestures { openApp() } }) { Cover(t.cover, Modifier.size(54.dp), 14.dp) }
            Column(Modifier.weight(1f)) {
                Txt(t.title, 15.sp, FontWeight.Bold, maxLines = 1)
                Txt(t.artist, 12.5.sp, color = Color.White.copy(alpha = 0.6f), maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
            EqBars(p.playing, accent, Modifier.size(26.dp, 20.dp))
        }

        LyricStrip(t, pos, Modifier.padding(top = 8.dp))

        ThinBar(
            value = drag ?: frac,
            onChange = { drag = it },
            onDone = { drag?.let { player.seekTo((it * prog.dur).toLong()) }; drag = null },
            modifier = Modifier.padding(top = 2.dp),
            barHeight = 4.dp,
        )
        Row(Modifier.fillMaxWidth()) {
            Txt(fmtTime(pos), 10.5.sp, color = Color.White.copy(alpha = 0.55f), modifier = Modifier.weight(1f))
            Txt("-" + fmtTime((prog.dur - pos).coerceAtLeast(0L)), 10.5.sp, color = Color.White.copy(alpha = 0.55f))
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            IconBtn(Ic.Prev, 48.dp, 28.dp) { player.prev() }
            IconBtn(if (p.playing) Ic.Pause else Ic.Play, 52.dp, 26.dp, Color.Black, solid = Color.White) { player.toggle() }
            IconBtn(Ic.Next, 48.dp, 28.dp) { player.next() }
        }
    }
}

/** Lirik berjalan satu baris: baris aktif terisi putih mengikuti lagu, ganti baris dengan geser ke atas. */
@Composable
private fun LyricStrip(t: Track, posMs: Long, modifier: Modifier) {
    var data by remember(t.id) { mutableStateOf<LyricsData?>(null) }
    var state by remember(t.id) { mutableIntStateOf(0) } // 0 memuat, 1 ada, 2 tidak ada
    LaunchedEffect(t.id) {
        state = 0
        try {
            val d = Lyrics.load(t)
            data = d
            state = if (d == null) 2 else 1
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = 2
        }
    }

    Box(modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.CenterStart) {
        val d = data
        when {
            state == 0 -> Txt("Memuat lirik…", 13.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.5f))
            state == 1 && d != null && d.synced -> {
                val cur = d.lines.indexOfLast { it.timeMs <= posMs + 150L }
                AnimatedContent(
                    targetState = cur,
                    transitionSpec = {
                        (slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(320))) togetherWith
                            (slideOutVertically(tween(320)) { -it / 2 } + fadeOut(tween(200)))
                    },
                    label = "lyric",
                ) { i ->
                    val l = d.lines.getOrNull(i)
                    if (l == null) {
                        Txt("♪", 17.sp, FontWeight.ExtraBold, Color.White.copy(alpha = 0.5f))
                    } else {
                        val live = i == cur
                        val next = d.lines.getOrNull(i + 1)?.timeMs ?: (l.timeMs + 4000L)
                        val span = ((next - l.timeMs) * 0.85f).coerceIn(600f, 7000f)
                        val f = if (live) ((posMs - l.timeMs) / span).coerceIn(0f, 1f) else 1f
                        val n = (l.text.length * f).toInt()
                        androidx.compose.material3.Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = Color.White)) { append(l.text.take(n)) }
                                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.40f))) { append(l.text.drop(n)) }
                            },
                            fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 20.sp, maxLines = 2,
                            fontFamily = id.oscarmandala.otacix.ui.Jakarta,
                        )
                    }
                }
            }
            state == 1 -> Txt("Lirik lagu ini tidak bertanda waktu.", 13.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.5f))
            else -> Txt("Lirik belum ditemukan.", 13.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.5f))
        }
    }
}

/** Bar equalizer kecil; beranimasi hanya saat lagu diputar (hemat baterai saat jeda). */
@Composable
private fun EqBars(playing: Boolean, color: Color, modifier: Modifier) {
    if (playing) {
        val tr = rememberInfiniteTransition(label = "eq")
        val a = tr.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse), label = "b0")
        val b = tr.animateFloat(0.30f, 1f, infiniteRepeatable(tween(380, easing = LinearEasing), RepeatMode.Reverse), label = "b1")
        val c = tr.animateFloat(0.20f, 1f, infiniteRepeatable(tween(610, easing = LinearEasing), RepeatMode.Reverse), label = "b2")
        val d = tr.animateFloat(0.35f, 1f, infiniteRepeatable(tween(450, easing = LinearEasing), RepeatMode.Reverse), label = "b3")
        EqCanvas(color, modifier) { i -> when (i) { 0 -> a.value; 1 -> b.value; 2 -> c.value; else -> d.value } }
    } else {
        EqCanvas(color, modifier) { 0.28f }
    }
}

@Composable
private fun EqCanvas(color: Color, modifier: Modifier, level: (Int) -> Float) {
    Canvas(modifier) {
        val n = 4
        val bw = size.width / (n * 1.7f)
        val gap = (size.width - bw * n) / (n - 1)
        for (i in 0 until n) {
            val bh = (size.height * level(i)).coerceAtLeast(bw)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (bw + gap), (size.height - bh) / 2f),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f),
            )
        }
    }
}
