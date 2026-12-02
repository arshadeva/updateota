package id.oscarmandala.otacix.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.oscarmandala.otacix.data.LyricsData
import id.oscarmandala.otacix.data.Lyrics
import id.oscarmandala.otacix.data.Track
import id.oscarmandala.otacix.util.LyricVideo
import kotlinx.coroutines.CancellationException

private sealed interface LyricsUi {
    object Loading : LyricsUi
    object None : LyricsUi
    object Failed : LyricsUi
    class Found(val data: LyricsData) : LyricsUi
}

/**
 * Lirik layar penuh di pemutar (seperti di video update). Lirik bertanda waktu disorot mengikuti lagu; ketuk baris untuk loncat.
 * Tekan lama satu baris untuk memilih (lalu ketuk baris lain untuk menambah/mengurangi) -> tombol Bagikan
 * membuka Video Lirik dengan bagian itu. Bila digulir manual, muncul tombol "Sinkron ulang".
 */
@Composable
fun LyricsPanel(t: Track, posMs: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, onShare: (startMs: Long, durMs: Long) -> Unit) {
    var state by remember(t.id) { mutableStateOf<LyricsUi>(LyricsUi.Loading) }
    var retry by remember(t.id) { mutableIntStateOf(0) }
    LaunchedEffect(t.id, retry) {
        state = LyricsUi.Loading
        state = try {
            val d = Lyrics.load(t, force = retry > 0)
            if (d == null) LyricsUi.None else LyricsUi.Found(d)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LyricsUi.Failed
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        when (val s = state) {
            is LyricsUi.Loading -> Txt("Memuat lirik…", 14.sp, color = Color.White.copy(alpha = 0.7f))
            is LyricsUi.None -> Txt("Lirik lagu ini belum ditemukan.\nKetuk untuk coba lagi.", 14.sp, color = Color.White.copy(alpha = 0.7f), align = TextAlign.Center, modifier = Modifier.tap { retry++ }.padding(24.dp))
            is LyricsUi.Failed -> Txt("Gagal memuat lirik. Periksa koneksi internetmu.\nKetuk untuk coba lagi.", 14.sp, color = Color.White.copy(alpha = 0.7f), align = TextAlign.Center, modifier = Modifier.tap { retry++ }.padding(24.dp))
            is LyricsUi.Found -> LyricsList(s.data, posMs, onSeek, onShare)
        }
    }
}

/** Memudarkan tepi atas/bawah isi (lirik hilang halus di tepi). */
private fun Modifier.fadeEdges(topDp: Float, bottomDp: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = size.height.coerceAtLeast(1f)
        val tf = (topDp * density / h).coerceIn(0f, 0.45f)
        val bf = (bottomDp * density / h).coerceIn(0f, 0.45f)
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, tf to Color.Black, (1f - bf) to Color.Black, 1f to Color.Transparent),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun LyricsList(d: LyricsData, posMs: Long, onSeek: (Long) -> Unit, onShare: (Long, Long) -> Unit) {
    val listState = rememberLazyListState()
    val cur = if (d.synced) d.lines.indexOfLast { it.timeMs <= posMs + 250L } else -1
    val selected = remember(d) { mutableStateListOf<Int>() }
    var follow by remember(d) { mutableStateOf(true) }

    // gulir manual oleh pengguna -> berhenti mengikuti lagu, tampilkan "Sinkron ulang"
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false }
    }
    LaunchedEffect(cur, follow) {
        if (follow && cur >= 0 && selected.isEmpty()) listState.animateScrollToItem((cur - 2).coerceAtLeast(0))
    }

    fun share() {
        if (selected.isEmpty()) return
        val a = selected.min(); val b = selected.max()
        val start = d.lines[a].timeMs
        val end = if (b + 1 < d.lines.size) d.lines[b + 1].timeMs else d.lines[b].timeMs + 4_000L
        val dur = (end - start).coerceIn(3_000L, LyricVideo.MAX_SEC * 1000L)
        selected.clear()
        onShare(start, dur)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().fadeEdges(48f, 70f),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 56.dp, bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(d.lines) { i, l ->
                val sel = i in selected
                val target = when {
                    !d.synced -> Color.White.copy(alpha = 0.92f)
                    sel -> Color.White
                    i == cur -> Color.White
                    else -> Color.White.copy(alpha = 0.45f)
                }
                val col by animateColorAsState(target, tween(250), label = "lyric")
                val src = remember { MutableInteractionSource() }
                val mod = if (d.synced && l.timeMs >= 0) {
                    Modifier.combinedClickable(
                        interactionSource = src, indication = null,
                        onLongClick = { if (!sel) selected.add(i) },
                        onClick = {
                            if (selected.isNotEmpty()) { if (sel) selected.remove(i) else selected.add(i) }
                            else onSeek(l.timeMs)
                        },
                    )
                } else Modifier
                Txt(
                    l.text, 31.sp, FontWeight.ExtraBold, col, lineHeight = 38.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Color(0xFF22262F) else Color.Transparent)
                        .then(mod).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }

        // tombol melayang di bawah panel
        if (selected.isNotEmpty()) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.Close, 46.dp, 20.dp, glass = true) { selected.clear() }
                PillButton("Bagikan", Ic.Share) { share() }
            }
        } else if (!follow && cur >= 0) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
                PillButton("Sinkron ulang", Ic.Sync) { follow = true }
            }
        }
    }
}
