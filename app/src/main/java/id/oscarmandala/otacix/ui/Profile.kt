package id.oscarmandala.otacix.ui

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.oscarmandala.otacix.LockLyricsActivity
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.data.Store
import id.oscarmandala.otacix.island.IslandAccessibilityService
import id.oscarmandala.otacix.player.AudioCache
import id.oscarmandala.otacix.util.Device
import id.oscarmandala.otacix.util.Tier

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.glass(RoundedCornerShape(22.dp)).padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(value, 24.sp, FontWeight.ExtraBold, Yellow)
        Txt(label, 12.sp, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun ProfileScreen(ui: UiState) {
    val ctx = LocalContext.current
    val store = OtacixApp.store
    val db by store.db.collectAsStateWithLifecycle()
    val tier = LocalTier.current
    val themeIdx by store.theme.collectAsStateWithLifecycle()
    val quality by store.quality.collectAsStateWithLifecycle()
    val pickLocal = rememberLocalImporter()
    var relayDlg by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var support by remember { mutableStateOf(false) }
    val lockOn by store.lockLyrics.collectAsStateWithLifecycle()
    val islandOn by store.island.collectAsStateWithLifecycle()
    val islandY by store.islandY.collectAsStateWithLifecycle()
    var canOverlay by remember { mutableStateOf(OtacixApp.island.canDraw()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canOverlay = OtacixApp.island.canDraw() }
    val a11yOn by IslandAccessibilityService.active.collectAsStateWithLifecycle()
    val openOverlaySettings = {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
    }
    var cacheMb by remember { mutableStateOf(AudioCache.sizeBytes(ctx) / 1_048_576L) }

    val exportL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(store.exportJson().toByteArray()) } != null
            }.getOrDefault(false)
            toast(ctx, if (ok) "Cadangan tersimpan" else "Gagal menyimpan cadangan")
        }
    }
    val importL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            toast(ctx, if (text != null && store.importJson(text)) "Data berhasil dipulihkan" else "File cadangan tidak valid")
        }
    }

    val topArtists = db.history.groupBy { it.track.artist }.mapValues { (_, v) -> v.sumOf { it.n } }
        .entries.sortedByDescending { it.value }.take(8).map { it.key }.filter { it.isNotBlank() }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 220.dp)) {
        item { ScreenTitle("Kamu") }
        item {
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().tap { editName = true }.glass(RoundedCornerShape(26.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.size(60.dp).clip(CircleShape).background(Brush.linearGradient(listOf(BlueBright, Yellow))),
                    contentAlignment = Alignment.Center,
                ) { Txt((db.name.firstOrNull() ?: 'O').uppercase(), 26.sp, FontWeight.ExtraBold, Navy) }
                Column(Modifier.weight(1f)) {
                    Txt(db.name.ifEmpty { "Pendengar Otacix" }, 18.sp, FontWeight.Bold, maxLines = 1)
                    Txt("Ketuk untuk mengganti nama", 12.sp, color = Color.White.copy(alpha = 0.6f))
                }
                Icon2()
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("${db.plays}", "Diputar", Modifier.weight(1f))
                Stat("${Store.streak(db.days)}", "Streak", Modifier.weight(1f))
                Stat("${db.playlists.size}", "Playlist", Modifier.weight(1f))
            }
        }
        if (topArtists.isNotEmpty()) {
            item { SectionTitle("Artis favorit") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(topArtists) { a -> Chip(a) { ui.pendingSearch = a; ui.tab = 1 } }
                }
            }
        }

        item { SectionTitle("Tema") }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(AppTheme.values().toList()) { th ->
                    val on = themeIdx == th.ordinal
                    Column(
                        Modifier.width(158.dp).tap { store.setTheme(th.ordinal) }
                            .glass(RoundedCornerShape(24.dp), strength = if (on) 2.2f else 1f).padding(10.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(th.navyMid, th.navy)))) {
                            Box(Modifier.align(Alignment.TopStart).padding(10.dp).size(28.dp).clip(CircleShape).background(th.accent))
                            Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(64.dp, 14.dp).clip(RoundedCornerShape(7.dp)).background(th.blueBright))
                            Box(Modifier.align(Alignment.BottomStart).padding(10.dp).size(34.dp, 14.dp).clip(RoundedCornerShape(7.dp)).background(th.blue))
                        }
                        Txt(th.label, 14.sp, FontWeight.Bold, if (on) Yellow else Color.White, modifier = Modifier.padding(top = 8.dp))
                        Txt(th.desc, 11.sp, color = Color.White.copy(alpha = 0.6f), maxLines = 2)
                    }
                }
            }
        }

        item { SectionTitle("Otacix Warp") }
        item {
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().tap { ui.warp = true }.glass(RoundedCornerShape(26.dp), strength = 1.2f).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("Rekap musik bulananmu", 15.sp, FontWeight.Bold)
                    Txt("Artis & lagu teratas sebulan, poster 4 halaman, bisa pakai fotomu sendiri.", 12.5.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 3.dp))
                }
                Icon(Ic.Sparkle, null, Modifier.size(28.dp), tint = Yellow)
            }
        }

        item { SectionTitle("Kualitas audio") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Hemat", quality == 0) { store.setQuality(0) }
                    Chip("Normal", quality == 1) { store.setQuality(1) }
                    Chip("Tertinggi", quality == 2) { store.setQuality(2) }
                }
                Txt(
                    "Audio dari YouTube selalu lossy (AAC/Opus, kira-kira 128-160 kbps); sumber ini tidak punya lossless. \"Tertinggi\" memilih bitrate terbesar yang tersedia, \"Hemat\" memilih terkecil. Format yang dipakai tampil di bawah judul pemutar.",
                    12.5.sp, color = Color.White.copy(alpha = 0.7f),
                )
                Txt(
                    "Untuk lossless sungguhan: impor file FLAC / WAV / ALAC dari penyimpanan HP-mu. Lagu lokal diputar langsung dari file (tanpa cache) dan ditandai LOSSLESS beserta sample rate-nya. Keluaran tetap melewati mixer Android, jadi bukan bit-perfect kecuali DAC USB yang mendukung.",
                    12.5.sp, color = Color.White.copy(alpha = 0.55f),
                )
                PillButton("Impor file lossless / lokal", Ic.Download, modifier = Modifier.fillMaxWidth()) { pickLocal() }
            }
        }

        item { SectionTitle("Jam bareng") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(
                    "Bagikan playlist lewat tautan; temanmu yang gabung memutar lagu yang sama otomatis dan bisa chat. Buat dari playlist mana pun (tombol \"Jam bareng\"), gabung lewat Pustaka.",
                    12.5.sp, color = Color.White.copy(alpha = 0.7f),
                )
                Txt("Server relay: ${store.relayUrl}", 12.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.85f))
                Txt(
                    "Pesan lewat relay publik (bawaan ntfy.sh, tanpa akun). Siapa pun yang tahu kode ruang bisa masuk dan pesannya tidak dienkripsi, jadi jangan kirim hal pribadi. Relay gratis punya batas pesan harian; untuk pemakaian ramai, pasang server ntfy sendiri lalu isi alamatnya di sini.",
                    12.sp, color = Color.White.copy(alpha = 0.5f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Ganti server") { relayDlg = true }
                    PillButton("Bawaan") { store.relayUrl = Store.DEFAULT_RELAY; toast(ctx, "Memakai server bawaan") }
                }
            }
        }

        item { SectionTitle("Performa") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp)) {
                Txt(if (tier == Tier.FULL) "Mode aktif: Penuh (liquid glass lengkap)" else "Mode aktif: Hemat (ringan untuk HP spek rendah)", 14.sp, FontWeight.SemiBold)
                Txt(
                    if (tier == Tier.FULL) "Aurora bergerak, kaca bening dengan blur + zoom + tepi pelangi (Android 13+), kilau mengikuti kemiringan HP, warna latar mengikuti sampul lagu, cache audio 512 MB."
                    else "Animasi berat, kilau sensor, dan warna sampul dimatikan. Cache audio 128 MB. Pemutaran tetap penuh.",
                    12.5.sp, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Otomatis", db.perf == 0) { store.setPerf(0) }
                    Chip("Hemat", db.perf == 1) { store.setPerf(1) }
                    Chip("Penuh", db.perf == 2) { store.setPerf(2) }
                }
                if (db.perf == 0) Txt(
                    "Otomatis: ${if (Device.isHighEnd(ctx)) "HP-mu terdeteksi spek atas" else "HP-mu terdeteksi spek standar/rendah"}.",
                    12.sp, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        item { SectionTitle("Data") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt("Cache audio: $cacheMb MB (lagu yang pernah diputar bisa diputar ulang tanpa internet)", 13.sp, color = Color.White.copy(alpha = 0.75f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Cadangkan", Ic.Download) { exportL.launch("otacix-cadangan.json") }
                    PillButton("Pulihkan", Ic.Add) { importL.launch(arrayOf("application/json", "*/*")) }
                }
                PillButton("Bersihkan cache audio", Ic.Delete, modifier = Modifier.fillMaxWidth()) { confirmClear = true }
            }
        }

        item { SectionTitle("Dukung developer") }
        item {
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().tap { support = true }
                    .glass(RoundedCornerShape(26.dp), strength = 1.2f).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("Sawer lewat QRIS", 15.sp, FontWeight.Bold)
                    Txt("Bantu Oscar Mandala terus mengembangkan Otacix.", 12.5.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 3.dp))
                }
                Icon(Ic.Heart, null, Modifier.size(28.dp), tint = Yellow)
            }
        }

        item { SectionTitle("Dynamic Island") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(
                    "Pulau kecil di tengah-atas layar yang muncul saat lagu diputar dan kamu sedang di aplikasi lain. Ketuk: membesar melayang (tanpa membuka Otacix) dengan sampul, judul, lirik berjalan, seek, jeda/lanjut, dan skip. Tahan lama: buka Otacix.",
                    12.5.sp, color = Color.White.copy(alpha = 0.7f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Nyala", islandOn) { store.setIsland(true); if (!canOverlay) openOverlaySettings() }
                    Chip("Mati", !islandOn) { store.setIsland(false) }
                }
                if (!canOverlay) PillButton("Beri izin tampil di atas aplikasi lain", Ic.Expand, modifier = Modifier.fillMaxWidth()) { openOverlaySettings() }
                else Txt("Izin tampil di atas aplikasi lain sudah aktif.", 12.sp, color = Color.White.copy(alpha = 0.5f))
                if (!canOverlay) {
                    Txt(
                        if (a11yOn) "Jalur Aksesibilitas aktif: pulau tampil tanpa izin overlay."
                        else "Menu izin di atas tidak ada di HP-mu? Aktifkan Otacix di Aksesibilitas sebagai gantinya (hanya untuk menggambar pulau, tidak membaca layar).",
                        12.sp, color = Color.White.copy(alpha = 0.6f),
                    )
                    if (!a11yOn) PillButton("Buka pengaturan Aksesibilitas", modifier = Modifier.fillMaxWidth()) {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    if (!a11yOn) Txt(
                        "Bila tombolnya abu-abu (\"Pengaturan dibatasi\"): Info aplikasi Otacix → titik tiga di kanan atas → Izinkan pengaturan dibatasi.",
                        12.sp, color = Color.White.copy(alpha = 0.45f),
                    )
                }
                Txt("Posisi (sesuaikan dengan letak kamera depan HP-mu)", 12.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.8f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Atas", islandY == 0) { store.setIslandY(0) }
                    Chip("Tengah", islandY == 1) { store.setIslandY(1) }
                    Chip("Bawah", islandY == 2) { store.setIslandY(2) }
                }
                Txt("Pulau hanya tampil saat Otacix di latar belakang, dan hilang sendiri bila lagu dijeda lebih dari 2 menit.", 12.sp, color = Color.White.copy(alpha = 0.5f))
            }
        }

        item { SectionTitle("Lirik di layar kunci") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(
                    "Saat layar dikunci dan lagu sedang diputar, lirik berjalan + kartu pemutar tampil di layar kunci. Geser ke atas untuk membuka HP seperti biasa.",
                    12.5.sp, color = Color.White.copy(alpha = 0.7f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Nyala", lockOn) { store.setLockLyrics(true) }
                    Chip("Mati", !lockOn) { store.setLockLyrics(false) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Coba sekarang", Ic.Lyrics) {
                        if (OtacixApp.player.ui.value.track == null) toast(ctx, "Putar lagu dulu, lalu coba lagi")
                        else ctx.startActivity(Intent(ctx, LockLyricsActivity::class.java))
                    }
                    if (Build.VERSION.SDK_INT >= 34) PillButton("Izin layar penuh") {
                        val nm = ctx.getSystemService(NotificationManager::class.java)
                        if (nm != null && nm.canUseFullScreenIntent()) toast(ctx, "Izin sudah aktif")
                        else ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}")))
                    }
                }
                Txt(
                    "Butuh izin Notifikasi dan, di Android 14+, izin \"Notifikasi layar penuh\". Di Xiaomi/Oppo/Vivo aktifkan juga \"Tampilkan di layar kunci\" dan \"Tampilkan saat berjalan di latar\" pada izin aplikasi.",
                    12.sp, color = Color.White.copy(alpha = 0.5f),
                )
            }
        }

        item { SectionTitle("Agar musik tetap jalan") }
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt("Otacix memutar di latar belakang lewat notifikasi pemutar. Di beberapa HP (Xiaomi, Oppo, Vivo, Samsung) hemat baterai bisa mematikannya; atur Otacix ke \"Tanpa batasan\".", 12.5.sp, color = Color.White.copy(alpha = 0.7f))
                PillButton("Buka pengaturan aplikasi") {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Txt("Otacix 2.0", 14.sp, FontWeight.Bold, Yellow)
                Txt("by Oscar Mandala", 12.sp, color = Color.White.copy(alpha = 0.55f))
            }
        }
    }

    if (relayDlg) TextInputDialog("Alamat server relay (ntfy)", store.relayUrl, "Simpan", { relayDlg = false }, 100) { v ->
        val u = v.trim()
        if (u.startsWith("https://") || u.startsWith("http://")) { store.relayUrl = u; toast(ctx, "Tersimpan. Berlaku untuk Jam berikutnya") }
        else toast(ctx, "Alamat harus diawali https://")
    }
    if (support) SupportDialog { support = false }
    if (editName) TextInputDialog("Namamu", db.name, "Simpan", { editName = false }) { store.setName(it) }
    if (confirmClear) ConfirmDialog("Bersihkan cache audio?", "Lagu akan diunduh ulang saat diputar lagi.", "Bersihkan", { confirmClear = false }) {
        AudioCache.clear(ctx); cacheMb = AudioCache.sizeBytes(ctx) / 1_048_576L; toast(ctx, "Cache dibersihkan")
    }
}

@Composable
private fun Icon2() = androidx.compose.material3.Icon(Ic.Edit, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.6f))
