package id.oscarmandala.otacix.ui

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.shape.RoundedCornerShape
import id.oscarmandala.otacix.util.Tier

val LocalTier = staticCompositionLocalOf { Tier.FULL }
val LocalTilt = compositionLocalOf<State<Offset>> { mutableStateOf(Offset.Zero) }

/**
 * Efek "liquid glass" yang jernih: isi nyaris bening, tepi seperti lensa kaca (kilau atas-kiri, pantulan bawah-kanan).
 * Di HP spek atas (Tier.FULL) kilau spekular ikut bergeser mengikuti kemiringan HP (sensor gravitasi).
 * Di HP spek rendah (Tier.LITE) isinya sedikit lebih pekat supaya teks tetap terbaca dan gambarnya ringan.
 */
@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(26.dp),
    tint: Color = Color.White,
    strength: Float = 1f,
    base: Color = Color.Transparent,
): Modifier {
    val tier = LocalTier.current
    val tilt = LocalTilt.current
    val theme = ThemeState.current
    if (theme == AppTheme.KOMIK) return this.comicPanel(shape, strength, base)
    if (theme == AppTheme.NEON) return this.neonPanel(shape, strength, base)
    val clear = tier == Tier.FULL
    val a1 = (if (clear) 0.11f else 0.20f) * strength
    val a2 = (if (clear) 0.025f else 0.06f) * strength
    val lens = if (clear) Modifier.drawBehind {
        // pantulan lengkung seperti kaca tebal: terang di sudut kiri-atas, samar di kanan-bawah
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.15f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = 0.07f)),
                start = Offset.Zero, end = Offset(size.width, size.height),
            )
        )
    } else Modifier
    val sheen = if (clear) Modifier.drawWithContent {
        drawContent()
        val t = tilt.value
        val c = Offset(size.width * (0.5f + t.x * 0.7f), size.height * (0.15f + t.y * 0.6f))
        drawRect(
            Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.18f), Color.Transparent),
                center = c, radius = size.maxDimension * 0.75f,
            )
        )
    } else Modifier
    return this
        .clip(shape)
        .background(base)
        .background(Brush.linearGradient(listOf(tint.copy(alpha = a1), tint.copy(alpha = a2))))
        .then(lens)
        .then(sheen)
        .then(if (clear) Modifier.rainbowRim(shape, 0.30f) else Modifier)
        .border(
            1.dp,
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.50f))
            ),
            shape,
        )
}

/** Tema Komik: panel solid, garis tebal, dan bayangan keras bergeser ke kanan-bawah. */
private fun Modifier.comicPanel(shape: Shape, strength: Float, base: Color): Modifier = this
    .drawBehind {
        val o = shape.createOutline(size, layoutDirection, this)
        val d = 4.dp.toPx()
        translate(d, d) { drawOutline(o, Color.Black.copy(alpha = 0.85f)) }
    }
    .clip(shape)
    .background(NavyMid.copy(alpha = 0.94f))
    .background(base)
    .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent)))
    .border(if (strength > 1.5f) 3.dp else 2.5.dp, if (strength > 1.5f) Yellow else Color.White.copy(alpha = 0.92f), shape)

/** Tema Neon: isi gelap tembus pandang dengan tepi bergradasi cyan-magenta dan pendar tipis. */
private fun Modifier.neonPanel(shape: Shape, strength: Float, base: Color): Modifier = this
    .drawBehind {
        val o = shape.createOutline(size, layoutDirection, this)
        drawOutline(o, Brush.linearGradient(listOf(BlueBright.copy(alpha = 0.28f), Yellow.copy(alpha = 0.28f))), style = Stroke(7.dp.toPx()))
    }
    .clip(shape)
    .background(NavyMid.copy(alpha = 0.62f))
    .background(base)
    .border(
        if (strength > 1.5f) 2.dp else 1.2.dp,
        Brush.linearGradient(listOf(BlueBright, Yellow)),
        shape,
    )

/**
 * Gelembung kaca bening (indikator navigasi). [liquid] = isinya dibiarkan sangat bening karena LiquidLayer yang membelokkan latar. Tengahnya nyaris tembus pandang, hanya tepi dan kilau yang terlihat.
 * [press] mengembalikan 0..1 (0 = diam, 1 = sedang ditekan/digeser): makin ditekan makin bening dan tepinya makin terang.
 */
fun Modifier.glassBubble(shape: Shape, liquid: Boolean = false, press: () -> Float): Modifier =
    if (ThemeState.current == AppTheme.KOMIK) this.clip(shape).background(Yellow.copy(alpha = 0.30f)).border(3.dp, Yellow, shape)
    else this
    .clip(shape)
    .drawWithContent {
        drawContent()
        val p = press()
        val veil = if (liquid) 0.05f else 0.20f
        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = veil - 0.03f * p), Color.White.copy(alpha = 0.03f))))
        // kilau lengkung kiri-atas
        drawRect(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.30f + 0.12f * p), Color.Transparent),
                center = Offset(size.width * 0.26f, size.height * 0.16f), radius = size.minDimension * 0.95f,
            )
        )
        // pantulan balik kanan-bawah
        drawRect(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.14f + 0.06f * p), Color.Transparent),
                center = Offset(size.width * 0.84f, size.height * 0.96f), radius = size.minDimension * 0.7f,
            )
        )
    }
    .rainbowRim(shape, if (liquid) 0.55f else 0.35f)
    .border(
        1.5.dp,
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.80f))),
        shape,
    )

/**
 * Pinggiran pelangi tipis di sisi kiri & kanan (seperti dispersi cahaya / chromatic aberration di tepi kaca asli).
 * Garis digambar lebih tebal lalu dipotong oleh clip bentuk, jadi hanya separuh dalamnya yang terlihat.
 */
fun Modifier.rainbowRim(shape: Shape, alpha: Float): Modifier = drawWithContent {
    drawContent()
    val o = shape.createOutline(size, layoutDirection, this)
    val c = { a: Float -> a * alpha }
    drawOutline(
        o,
        Brush.horizontalGradient(
            0.00f to Color(0xFFFF4D8D).copy(alpha = c(1f)),
            0.03f to Color(0xFFFFB84D).copy(alpha = c(0.9f)),
            0.06f to Color(0xFF5CFFB0).copy(alpha = c(0.7f)),
            0.11f to Color(0xFF4DB8FF).copy(alpha = c(0.4f)),
            0.18f to Color.Transparent,
            0.82f to Color.Transparent,
            0.89f to Color(0xFFFF4D8D).copy(alpha = c(0.4f)),
            0.94f to Color(0xFFFFB84D).copy(alpha = c(0.7f)),
            0.97f to Color(0xFF5CFFB0).copy(alpha = c(0.9f)),
            1.00f to Color(0xFF9D6CFF).copy(alpha = c(1f)),
        ),
        style = Stroke(3.dp.toPx()),
    )
}

// ---------------------------------------------------------------------------------------------
// Liquid glass sungguhan: isi latar di belakang kaca di-BLUR, di-ZOOM sedikit, dan dibelokkan di tepi
// (refraksi) dengan pemisahan warna RGB seperti pelangi. Butuh Android 12+ (blur) / Android 13+ (refraksi AGSL).
// ---------------------------------------------------------------------------------------------

/** Rekaman latar (aurora + isi layar) yang dipakai ulang oleh semua kaca melayang (bar navigasi, mini player, gelembung). */
class Backdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Tandai komposisi ini sebagai sumber latar. Kaca TIDAK boleh berada di dalam sumber (supaya tidak menggambar dirinya sendiri). */
fun Modifier.backdropSource(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

private const val LIQUID_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bend;
uniform float rim;
uniform float aberr;

float sdBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - (b - float2(r));
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 fc) {
    float2 c = size * 0.5;
    float2 p = fc - c;
    float d = sdBox(p, c, radius);
    float depth = clamp(-d, 0.0, rim);
    float t = 1.0 - depth / rim;
    float k = t * t * t;

    float e = 1.0;
    float2 g = float2(
        sdBox(p + float2(e, 0.0), c, radius) - sdBox(p - float2(e, 0.0), c, radius),
        sdBox(p + float2(0.0, e), c, radius) - sdBox(p - float2(0.0, e), c, radius));
    float2 inward = -g / max(length(g), 0.0001);

    // zoom halus di seluruh kaca + pembelokan kuat di tepi
    float2 base = c + p * 0.93;
    float2 shift = inward * bend * k;
    float2 lo = float2(1.0);
    float2 hi = size - float2(1.0);
    float2 uR = clamp(base + shift * (1.0 + aberr), lo, hi);
    float2 uG = clamp(base + shift, lo, hi);
    float2 uB = clamp(base + shift * (1.0 - aberr), lo, hi);

    half4 gc = content.eval(uG);
    float3 col = float3(content.eval(uR).r, gc.g, content.eval(uB).b);

    // pelangi di tepi (lebih kuat di sisi kiri & kanan)
    float h = fract(fc.x / size.x * 1.3 + fc.y / size.y * 0.6);
    float3 rb = 0.5 + 0.5 * cos(6.28318 * (h + float3(0.0, 0.33, 0.67)));
    float side = smoothstep(0.0, 0.25, abs(p.x) / c.x);
    col += rb * k * (0.07 + 0.16 * side);

    // garis cahaya tipis di tepi + sedikit cerah di dalam
    col += float3(0.40) * (1.0 - smoothstep(0.0, 2.2, -d));
    col += float3(0.035);

    return half4(half(clamp(col.r, 0.0, 1.0)), half(clamp(col.g, 0.0, 1.0)), half(clamp(col.b, 0.0, 1.0)), half(1.0));
}
"""

@RequiresApi(33)
private fun newLiquidShader(): Any = RuntimeShader(LIQUID_AGSL)

@RequiresApi(33)
private fun liquidEffect33(sh: Any, w: Float, h: Float, radius: Float, blur: Float, bend: Float, rim: Float, aberr: Float): ComposeRenderEffect {
    val s = sh as RuntimeShader
    s.setFloatUniform("size", w, h)
    s.setFloatUniform("radius", radius)
    s.setFloatUniform("bend", bend)
    s.setFloatUniform("rim", rim)
    s.setFloatUniform("aberr", aberr)
    val fx = RenderEffect.createRuntimeShaderEffect(s, "content")
    val bl = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
    return RenderEffect.createChainEffect(fx, bl).asComposeRenderEffect()
}

@RequiresApi(31)
private fun blurOnly31(blur: Float): ComposeRenderEffect =
    RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP).asComposeRenderEffect()

/**
 * Lapisan kaca bening: taruh sebagai anak PERTAMA di dalam Box berkaca (matchParentSize / fillMaxSize).
 * Tidak menggambar apa-apa bila [LocalBackdrop] kosong (HP spek rendah / Android < 12).
 */
@Composable
fun LiquidLayer(
    modifier: Modifier,
    shape: Shape,
    corner: Dp,
    base: Color = Color.Transparent,
    blur: Dp = 8.dp,
    bend: Dp = 12.dp,
    rim: Dp = 20.dp,
    aberration: Float = 0.45f,
) {
    val bd = LocalBackdrop.current ?: return
    if (Build.VERSION.SDK_INT < 31) return
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) newLiquidShader() else null }
    Box(
        modifier
            .clip(shape)
            .onGloballyPositioned { pos = it.positionInRoot() }
            .graphicsLayer {
                val w = size.width
                val h = size.height
                renderEffect = if (Build.VERSION.SDK_INT >= 33 && shader != null && w > 2f && h > 2f) {
                    liquidEffect33(
                        shader, w, h, corner.toPx().coerceAtMost(minOf(w, h) / 2f),
                        blur.toPx().coerceAtLeast(0.5f), bend.toPx(), rim.toPx().coerceAtMost(minOf(w, h) / 2f), aberration,
                    )
                } else if (Build.VERSION.SDK_INT >= 31) blurOnly31((blur.toPx() * 1.6f).coerceAtLeast(0.5f)) else null
            }
            .drawBehind {
                val o = pos - bd.origin
                translate(-o.x, -o.y) { drawLayer(bd.layer) }
                drawRect(base)
            }
    )
}

/** Klik dengan efek tekan (mengecil sedikit), tanpa ripple. */
@Composable
fun Modifier.tap(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "tap")
    return this
        .graphicsLayer { scaleX = s; scaleY = s }
        .clickable(interactionSource = src, indication = null, onClick = onClick)
}

/** Kemiringan HP (-1..1). Hanya aktif jika enabled (Tier.FULL). */
@Composable
fun rememberTilt(enabled: Boolean): State<Offset> {
    val ctx = LocalContext.current
    val st = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(enabled) {
        if (!enabled) {
            st.value = Offset.Zero
            return@DisposableEffect onDispose { }
        }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) return@DisposableEffect onDispose { }
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val x = (-e.values[0] / 9.81f).coerceIn(-1f, 1f)
                val y = (e.values[2] / 9.81f - 0.35f).coerceIn(-1f, 1f)
                val o = st.value
                st.value = Offset(o.x + (x - o.x) * 0.15f, o.y + (y - o.y) * 0.15f)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }
    return st
}

/** Latar "aurora" biru-kuning. [accent] = warna dominan sampul lagu yang sedang diputar. */
@Composable
fun AuroraBackground(accent: Color) {
    val tier = LocalTier.current
    val acc by animateColorAsState(accent, tween(900), label = "accent")
    val phase: State<Float> = if (tier == Tier.FULL) {
        rememberInfiniteTransition(label = "aurora").animateFloat(
            0f, 1f, infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Reverse), label = "p"
        )
    } else remember { mutableStateOf(0f) }

    val theme = ThemeState.current
    Canvas(Modifier.fillMaxSize()) {
        if (theme == AppTheme.KOMIK) { drawComicBackdrop(); return@Canvas }
        val w = size.width
        val h = size.height
        val p = phase.value
        drawRect(Brush.verticalGradient(listOf(if (theme == AppTheme.GLASS) Color(0xFF061435) else lerpColor(Navy, Blue, 0.28f), Navy)))
        fun blob(c: Color, cx: Float, cy: Float, r: Float) =
            drawRect(Brush.radialGradient(listOf(c, Color.Transparent), center = Offset(cx, cy), radius = r))
        blob(BlueBright.copy(alpha = 0.50f), w * (0.12f + 0.10f * p), h * (0.08f + 0.05f * p), w * 0.95f)
        blob(Color(0xFF8FDCFF).copy(alpha = 0.16f), w * (0.95f - 0.10f * p), h * (0.22f + 0.04f * p), w * 0.60f)
        blob(acc.copy(alpha = 0.34f), w * (0.30f + 0.12f * p), h * (0.95f - 0.06f * p), w * 0.95f)
        blob(Blue.copy(alpha = 0.55f), w * 0.90f, h * (0.80f + 0.05f * p), w * 0.70f)
        if (theme == AppTheme.NEON) {
            // garis kisi neon tipis
            val step = 56.dp.toPx()
            var x = 0f
            while (x < w) { drawLine(BlueBright.copy(alpha = 0.07f), Offset(x, 0f), Offset(x, h), 1.dp.toPx()); x += step }
            var y = 0f
            while (y < h) { drawLine(Yellow.copy(alpha = 0.06f), Offset(0f, y), Offset(w, y), 1.dp.toPx()); y += step }
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color = androidx.compose.ui.graphics.lerp(a, b, t)

/** Latar Komik: gradasi gelap + titik halftone yang mengecil menjauhi pojok kiri-atas. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawComicBackdrop() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF1B0F40), Navy)))
    val step = 34.dp.toPx()
    val maxR = step * 0.44f
    val w = size.width
    val h = size.height
    var row = 0
    var y = 0f
    while (y < h + step) {
        var x = if (row % 2 == 0) 0f else step / 2f
        while (x < w + step) {
            val t = ((x + y) / (w + h)).coerceIn(0f, 1f)
            val r = maxR * (1f - t) * (1f - t) + 1.2.dp.toPx() * (1f - t)
            if (r > 0.8f) drawCircle(lerpColor(Blue, BlueBright, t).copy(alpha = 0.26f), radius = r, center = Offset(x, y))
            x += step
        }
        y += step * 0.86f
        row++
    }
}
