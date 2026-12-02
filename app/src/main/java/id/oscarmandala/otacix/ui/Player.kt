package id.oscarmandala.otacix.ui

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil.compose.AsyncImage
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.util.Tier
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f)

/** Pemutar penuh bergaya video update: lirik layar penuh, baris judul + ikon, bilah tipis, kontrol, volume, 4 tab bawah. */
@Composable
fun PlayerScreen(ui: UiState) {
    val ctx = LocalContext.current
    val tier = LocalTier.current
    val player = OtacixApp.player
    val store = OtacixApp.store
    val p by player.ui.collectAsStateWithLifecycle()
    val prog by player.progress.collectAsStateWithLifecycle()
    val sleep by player.sleep.collectAsStateWithLifecycle()
    val db by store.db.collectAsStateWithLifecycle()
    var queueOpen by remember { mutableStateOf(false) }
    var lyricsOpen by remember { mutableStateOf(false) }
    var sleepDlg by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }

    // volume sistem + deteksi Bluetooth
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var vol by remember { mutableFloatStateOf(0f) }
    var volDrag by remember { mutableStateOf(false) }
    var bt by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            if (!volDrag) vol = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
            bt = try {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            } catch (e: Exception) { false }
            delay(600)
        }
    }

    val t = p.track
    LaunchedEffect(t == null) { if (t == null) ui.playerOpen = false }
    if (t == null) return
    val liked = store.isLiked(db, t.id)
    val coverScale by animateFloatAsState(if (p.playing) 1f else 0.86f, tween(if (tier == Tier.FULL) 500 else 150), label = "cover")

    fun openLockLyrics() { ctx.startActivity(Intent(ctx, id.oscarmandala.otacix.LockLyricsActivity::class.java)) }
    fun openLyricVideo() { ui.lyricVideo = true; ui.playerOpen = false }

    Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { }) {
        // latar: sampul diburamkan (HP spek atas, Android 12+) atau aurora biasa
        if (tier == Tier.FULL && Build.VERSION.SDK_INT >= 31) {
            AsyncImage(
                model = t.cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(70.dp).graphicsLayer { alpha = 0.7f },
            )
        } else AuroraBackground(BlueBright)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.92f)))))

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // ---------------- area atas: sampul / lirik layar penuh / antrian
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    queueOpen -> Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBtn(Ic.Down, 44.dp, 24.dp, glass = true) { ui.playerOpen = false }
                            Txt("Antrian", 15.sp, FontWeight.Bold, align = TextAlign.Center, modifier = Modifier.weight(1f))
                            Spacer(Modifier.size(44.dp))
                        }
                        LazyColumn(
                            Modifier.fillMaxSize().glass(RoundedCornerShape(28.dp)),
                            contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            itemsIndexed(p.queue) { i, q ->
                                val now = i == p.index
                                Row(
                                    Modifier.fillMaxWidth().tap { player.jumpTo(i) }.padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Cover(q.cover, Modifier.size(44.dp), 12.dp)
                                    Column(Modifier.weight(1f)) {
                                        Txt(q.title, 14.sp, FontWeight.SemiBold, if (now) Yellow else Color.White, maxLines = 1)
                                        Txt(q.artist, 12.sp, color = Color.White.copy(alpha = 0.6f), maxLines = 1)
                                    }
                                    if (!now) IconBtn(Ic.Close, 32.dp, 16.dp, Color.White.copy(alpha = 0.6f)) { player.removeFromQueue(i) }
                                }
                            }
                        }
                    }
                    lyricsOpen -> {
                        LyricsPanel(t, prog.pos, { player.seekTo(it) }, Modifier.fillMaxSize()) { s, d ->
                            ui.lyricSel = s to d; openLyricVideo()
                        }
                        // pegangan kecil untuk menutup pemutar (tanpa bilah atas, seperti di video)
                        Box(Modifier.align(Alignment.TopCenter).tap { ui.playerOpen = false }.padding(horizontal = 40.dp, vertical = 10.dp)) {
                            Box(Modifier.size(width = 40.dp, height = 5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.35f)))
                        }
                    }
                    else -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBtn(Ic.Down, 44.dp, 24.dp, glass = true) { ui.playerOpen = false }
                            Txt("Sedang diputar", 13.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.7f), align = TextAlign.Center, modifier = Modifier.weight(1f))
                            Spacer(Modifier.size(44.dp))
                        }
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Cover(
                                t.cover,
                                Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f)
                                    .graphicsLayer { scaleX = coverScale; scaleY = coverScale },
                                32.dp,
                            )
                        }
                    }
                }
            }

            // ---------------- bagian bawah
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                // baris judul: sampul kecil (saat lirik/antrian), judul + artis, ikon video lirik / layar kunci / lainnya
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (lyricsOpen || queueOpen) Cover(t.cover, Modifier.size(56.dp), 10.dp)
                    Column(Modifier.weight(1f)) {
                        Txt(t.title, 19.sp, FontWeight.ExtraBold, maxLines = 1)
                        Txt(if (p.buffering) "Memuat…" else t.artist, 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.6f), maxLines = 1)
                        FormatLine(t.id)
                    }
                    IconBtn(Ic.Mic, 40.dp, 22.dp) { openLyricVideo() }
                    IconBtn(Ic.Expand, 40.dp, 22.dp) { openLockLyrics() }
                    Box {
                        IconBtn(Ic.More, 40.dp, 22.dp) { more = true }
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            DropdownMenuItem(text = { Text(if (liked) "Hapus dari Disukai" else "Suka") }, onClick = { more = false; store.toggleLike(t) })
                            DropdownMenuItem(text = { Text("Tambah ke playlist") }, onClick = { more = false; ui.addTo = t })
                            DropdownMenuItem(text = { Text("Lirik di layar kunci") }, onClick = { more = false; openLockLyrics() })
                            DropdownMenuItem(text = { Text("Video lirik") }, onClick = { more = false; openLyricVideo() })
                            DropdownMenuItem(
                                text = { Text("Kecepatan ${if (p.speed == 1f) "1" else p.speed.toString().trimEnd('0')}×") },
                                onClick = {
                                    more = false
                                    val i = SPEEDS.indexOfFirst { it == p.speed }
                                    player.setSpeed(SPEEDS[(i + 1) % SPEEDS.size])
                                },
                            )
                            DropdownMenuItem(text = { Text("Bagikan lagu") }, onClick = { more = false; shareTrack(ctx, t) })
                        }
                    }
                }

                // bilah seek tipis + waktu (sisa waktu bertanda minus)
                val frac = if (prog.dur > 0) (prog.pos.toFloat() / prog.dur).coerceIn(0f, 1f) else 0f
                ThinBar(
                    value = drag ?: frac,
                    onChange = { drag = it },
                    onDone = { drag?.let { player.seekTo((it * prog.dur).toLong()) }; drag = null },
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(Modifier.fillMaxWidth()) {
                    val shown = ((drag ?: frac) * prog.dur).toLong()
                    Txt(fmtTime(shown), 12.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.6f), modifier = Modifier.weight(1f))
                    Txt("-" + fmtTime((prog.dur - shown).coerceAtLeast(0L)), 12.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.6f))
                }

                // kontrol utama: acak, mundur, putar/jeda, maju, ulang
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    IconBtn(Ic.Shuffle, 48.dp, 24.dp, if (p.shuffle) Yellow else Color.White.copy(alpha = 0.75f)) { player.setShuffle(!p.shuffle) }
                    IconBtn(Ic.Rewind, 64.dp, 40.dp) { player.prev() }
                    IconBtn(if (p.playing) Ic.Pause else Ic.Play, 80.dp, 52.dp) { player.toggle() }
                    IconBtn(Ic.Forward, 64.dp, 40.dp) { player.next() }
                    IconBtn(
                        if (p.repeat == Player.REPEAT_MODE_ONE) Ic.RepeatOne else Ic.Repeat, 48.dp, 24.dp,
                        if (p.repeat == Player.REPEAT_MODE_OFF) Color.White.copy(alpha = 0.75f) else Yellow,
                    ) { player.cycleRepeat() }
                }

                // volume + Bluetooth
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Ic.VolLow, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.7f))
                    ThinBar(
                        value = vol,
                        onChange = {
                            volDrag = true; vol = it
                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            try { am.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) } catch (e: Exception) { }
                        },
                        onDone = { volDrag = false },
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Ic.VolHigh, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.7f))
                    if (bt) {
                        IconBtn(Ic.Bluetooth, 36.dp, 22.dp, Color.White.copy(alpha = 0.85f)) {
                            try { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                        }
                    }
                }

                // 4 tab bawah: lirik, antrian, bagikan, timer tidur
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    BottomTab(Ic.Bubble, lyricsOpen) { lyricsOpen = !lyricsOpen; if (lyricsOpen) queueOpen = false }
                    BottomTab(Ic.Queue, queueOpen) { queueOpen = !queueOpen; if (queueOpen) lyricsOpen = false }
                    BottomTab(Ic.Share, false) { shareTrack(ctx, t) }
                    BottomTab(Ic.Moon, sleep != 0L) { sleepDlg = true }
                }
            }
        }
    }

    if (sleepDlg) SleepDialog { sleepDlg = false }
}

@Composable
private fun BottomTab(icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)).background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent).tap(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(26.dp), tint = Color.White.copy(alpha = if (active) 1f else 0.85f))
    }
}
