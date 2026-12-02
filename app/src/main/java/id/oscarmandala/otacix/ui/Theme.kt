package id.oscarmandala.otacix.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import id.oscarmandala.otacix.R

/** Tema tampilan yang bisa dipilih di tab Kamu. Nama warna lama (Navy, Blue, Yellow, dst.) kini mengikuti tema aktif. */
enum class AppTheme(
    val label: String, val desc: String,
    val navy: Color, val navyMid: Color, val blue: Color, val blueBright: Color, val accent: Color, val accentSoft: Color,
) {
    GLASS("Liquid Glass", "Kaca bening ala iOS, biru & kuning (bawaan)",
        Color(0xFF040B1E), Color(0xFF081C48), Color(0xFF064A94), Color(0xFF2B7BFF), Color(0xFFFDC12B), Color(0xFFFFE08A)),
    KOMIK("Komik", "Panel tebal, bayangan keras, titik halftone",
        Color(0xFF140B2E), Color(0xFF22124A), Color(0xFFD7263D), Color(0xFF1FB6FF), Color(0xFFFFE135), Color(0xFFFFF08A)),
    NEON("Neon Malam", "Gelap dengan garis neon cyan & magenta",
        Color(0xFF07030F), Color(0xFF140A2B), Color(0xFF6A1BFF), Color(0xFF00E5FF), Color(0xFFFF2BD6), Color(0xFFFF8CEB)),
    SENJA("Senja", "Kaca hangat oranye, merah muda, dan ungu",
        Color(0xFF1A0B1F), Color(0xFF301338), Color(0xFFB5338A), Color(0xFFFF7A59), Color(0xFFFFC857), Color(0xFFFFE3A3)),
}

object ThemeState {
    var current by mutableStateOf(AppTheme.GLASS)
    fun set(idx: Int) { current = AppTheme.values().getOrElse(idx) { AppTheme.GLASS } }
}

// Warna dasar mengikuti tema aktif (dibaca lewat state, jadi layar otomatis tergambar ulang saat tema diganti)
val Navy: Color get() = ThemeState.current.navy
val NavyMid: Color get() = ThemeState.current.navyMid
val Blue: Color get() = ThemeState.current.blue
val BlueBright: Color get() = ThemeState.current.blueBright
val Yellow: Color get() = ThemeState.current.accent
val YellowSoft: Color get() = ThemeState.current.accentSoft

/** Plus Jakarta Sans (SIL OFL) - huruf utama aplikasi, seperti di video update. */
val Jakarta = FontFamily(
    Font(R.font.plusjakartasans_regular, FontWeight.Normal),
    Font(R.font.plusjakartasans_medium, FontWeight.Medium),
    Font(R.font.plusjakartasans_medium, FontWeight.SemiBold),
    Font(R.font.plusjakartasans_bold, FontWeight.Bold),
    Font(R.font.plusjakartasans_extrabold, FontWeight.ExtraBold),
)

/** Rubik (SIL OFL) - pilihan huruf di Video Lirik. */
val Rubik = FontFamily(
    Font(R.font.rubik_regular, FontWeight.Normal),
    Font(R.font.rubik_medium, FontWeight.Medium),
    Font(R.font.rubik_bold, FontWeight.Bold),
    Font(R.font.rubik_black, FontWeight.ExtraBold),
)

@Composable
fun OtacixTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Yellow, onPrimary = Navy, secondary = BlueBright,
            background = Navy, surface = NavyMid, onSurface = Color.White, onBackground = Color.White,
        ),
        content = content,
    )
}
