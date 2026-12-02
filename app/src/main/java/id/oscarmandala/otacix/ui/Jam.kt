package id.oscarmandala.otacix.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.data.JamManager

/** Layar Jam bareng: antrian bersama + chat. Semua yang ada di ruang yang sama memutar lagu yang sama. */
@Composable
fun JamScreen(ui: UiState) {
    val ctx = LocalContext.current
    val jam = OtacixApp.jam
    val player = OtacixApp.player
    val st by jam.state.collectAsStateWithLifecycle()
    val p by player.ui.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var leave by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val room = st
    if (room == null) {
        LaunchedEffect(Unit) { ui.room = false }
        return
    }
    LaunchedEffect(room.chat.size, tab) {
        if (tab == 1 && room.chat.isNotEmpty()) listState.scrollToItem(room.chat.lastIndex)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBtn(Ic.Close, 44.dp, 22.dp, glass = true) { ui.room = false }
            Column(Modifier.weight(1f)) {
                Txt(room.name, 20.sp, FontWeight.ExtraBold, maxLines = 1)
                Txt(
                    (if (room.connected) "Terhubung · ${room.members.size + 1} orang" else "Menyambung…") + if (room.host) " · kamu host" else "",
                    12.5.sp, color = Color.White.copy(alpha = if (room.connected) 0.7f else 0.5f),
                )
            }
            IconBtn(Ic.Share, 44.dp, 22.dp, glass = true) {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, jam.shareText())
                ctx.startActivity(Intent.createChooser(i, "Bagikan Jam"))
            }
        }

        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("Kode ruang", 12.sp, color = Color.White.copy(alpha = 0.6f))
                Txt(JamManager.displayCode(room.id), 20.sp, FontWeight.ExtraBold, Yellow)
            }
            Chip(if (room.sync) "Sinkron nyala" else "Sinkron mati", room.sync, Ic.Sync) { jam.setSync(!room.sync) }
        }

        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Antrian · ${room.tracks.size}", tab == 0, Ic.Queue) { tab = 0 }
            Chip("Chat · ${room.chat.size}", tab == 1, Ic.Bubble) { tab = 1 }
            Chip("Keluar", false, Ic.Delete) { leave = true }
        }

        if (tab == 0) {
            if (!room.host && room.tracks.isEmpty()) {
                Txt(
                    "Menunggu host mengirim playlist. Host harus membuka Otacix agar daftar lagu terkirim.",
                    13.sp, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (room.tracks.isNotEmpty()) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Putar semua", Ic.Play, primary = true) { player.play(room.tracks, 0) }
                    }
                }
                itemsIndexed(room.tracks) { i, t ->
                    val now = p.track?.id == t.id
                    Box(Modifier.then(if (now) Modifier.glass(RoundedCornerShape(24.dp), strength = 2f).padding(2.dp) else Modifier)) {
                        TrackRow(t, onMore = { ui.openMenu(t) }) { player.play(room.tracks, i) }
                    }
                }
                item {
                    Txt(
                        "Semua anggota bisa memutar, menjeda, dan memindah lagu. Tambah lagu lewat menu ⋮ pada lagu mana pun › \"Tambah ke Jam\".",
                        12.sp, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (room.chat.isEmpty()) item {
                    Txt("Belum ada pesan. Sapa temanmu!", 13.sp, color = Color.White.copy(alpha = 0.6f), align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
                }
                items(room.chat) { m ->
                    val mine = m.uid == OtacixApp.store.uid
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                        if (!mine) Txt(m.name.ifBlank { "Pendengar" }, 11.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
                        Box(
                            Modifier.widthIn(max = 290.dp)
                                .then(if (mine) Modifier.background(Yellow, RoundedCornerShape(20.dp)) else Modifier.glass(RoundedCornerShape(20.dp)))
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        ) { Txt(m.text, 14.5.sp, color = if (mine) Navy else Color.White) }
                    }
                }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicTextField(
                    value = draft, onValueChange = { draft = it.take(500) },
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(Yellow), maxLines = 4,
                    modifier = Modifier.weight(1f).glass(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 13.dp),
                )
                IconBtn(Ic.Send, 48.dp, 22.dp, Navy, solid = Yellow) {
                    if (draft.isNotBlank()) { jam.sendChat(draft); draft = "" }
                }
            }
        }
    }

    if (leave) ConfirmDialog("Keluar dari Jam?", "Kamu berhenti disinkronkan dan riwayat chat di perangkat ini dihapus. Temanmu tetap di ruangnya.", "Keluar", { leave = false }) {
        jam.leave(); ui.room = false
    }
}

/** Dialog memasukkan kode / tautan Jam. */
@Composable
fun JoinJamDialog(ui: UiState, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    TextInputDialog("Gabung Jam (kode atau tautan)", "", "Gabung", onDismiss) { code ->
        if (OtacixApp.jam.join(code)) ui.room = true else toast(ctx, "Kode tidak valid")
    }
}

/** Dialog konfirmasi saat membuka tautan otacix://jam/... dari luar aplikasi. */
@Composable
fun PendingJamDialog(ui: UiState) {
    val link by OtacixApp.pendingJoin.collectAsStateWithLifecycle()
    val l = link ?: return
    val id = JamManager.parseCode(l)
    val ctx = LocalContext.current
    if (id == null) { OtacixApp.pendingJoin.value = null; return }
    ConfirmDialog(
        "Gabung Jam?", "Kode ${JamManager.displayCode(id)}. Lagu yang diputar temanmu akan ikut berputar di HP-mu, dan kamu bisa chat dengan mereka.",
        "Gabung", { OtacixApp.pendingJoin.value = null },
    ) {
        if (OtacixApp.jam.join(id)) ui.room = true else toast(ctx, "Gagal bergabung")
    }
}
