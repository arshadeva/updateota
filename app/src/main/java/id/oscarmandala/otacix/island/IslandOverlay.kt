package id.oscarmandala.otacix.island

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import id.oscarmandala.otacix.MainActivity
import id.oscarmandala.otacix.OtacixApp
import id.oscarmandala.otacix.ui.OtacixTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Pemilik lifecycle + saved-state untuk ComposeView yang hidup di jendela overlay (bukan di Activity). */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry

    fun create() { ssc.performRestore(null); registry.currentState = Lifecycle.State.CREATED }
    fun resume() { registry.currentState = Lifecycle.State.RESUMED }
    fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
}

/** Pembungkus ComposeView (ComposeView sendiri final) yang menutup pulau saat layar disentuh di luar jendela (ACTION_OUTSIDE). */
private class IslandHost(ctx: Context, private val onOutside: () -> Unit) : FrameLayout(ctx) {
    val compose = ComposeView(ctx).also {
        addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { onOutside(); return true }
        return super.dispatchTouchEvent(ev)
    }
}

/**
 * Dynamic Island: jendela overlay sistem (izin "Tampil di atas aplikasi lain") yang muncul di tengah-atas layar
 * saat lagu diputar dan Otacix berada di latar belakang. Diketuk -> MEMBESAR MENGAMBANG (tidak membuka aplikasi),
 * berisi sampul, judul, lirik berjalan, seek, pause/lanjut dan skip. Ditahan lama -> buka aplikasi.
 */
class IslandOverlay(private val app: Application) {
    private val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val expanded = mutableStateOf(false)
    private val idleHidden = MutableStateFlow(false)

    private var host: IslandHost? = null
    private var owner: OverlayOwner? = null
    private var lp: WindowManager.LayoutParams? = null

    /** Izin overlay biasa. */
    fun canDraw(): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(app)

    /** Overlay biasa ATAU layanan aksesibilitas Otacix yang aktif. */
    fun available(): Boolean = canDraw() || IslandAccessibilityService.instance != null

    private var viaService = false
    private var hostWm: WindowManager? = null

    fun start() {
        val store = OtacixApp.store
        val player = OtacixApp.player

        // Pulau butuh pemutar tersambung walau aplikasi tidak dibuka
        scope.launch { store.island.collect { if (it) player.connect() } }

        // Jeda lebih dari 2 menit -> pulau menghilang; muncul lagi saat lagu diputar
        scope.launch {
            var job: Job? = null
            player.ui.map { it.playing }.distinctUntilChanged().collect { playing ->
                job?.cancel()
                if (playing) idleHidden.value = false
                else job = launch { delay(120_000); idleHidden.value = true }
            }
        }

        scope.launch {
            val flows = listOf<Flow<Any>>(
                store.island, store.islandY, OtacixApp.foreground,
                player.ui.map { it.track != null }.distinctUntilChanged(), idleHidden,
                IslandAccessibilityService.active,
            )
            combine(flows) { a ->
                val enabled = a[0] as Boolean
                val y = a[1] as Int
                val fg = a[2] as Boolean
                val hasTrack = a[3] as Boolean
                val idle = a[4] as Boolean
                if (enabled && !fg && hasTrack && !idle && available()) y else -1
            }.distinctUntilChanged().collect { y -> if (y >= 0) show(y) else hide() }
        }
    }

    private fun dp(v: Int) = (v * app.resources.displayMetrics.density).toInt()

    private fun yFor(level: Int) = dp(when (level) { 0 -> 3; 2 -> 22; else -> 11 })

    private fun params(level: Int, service: Boolean): WindowManager.LayoutParams {
        @Suppress("DEPRECATION")
        val type = when {
            service -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            Build.VERSION.SDK_INT >= 26 -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else -> WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = yFor(level)
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun show(level: Int) {
        // layanan aksesibilitas mati saat pulau masih terpasang lewat jalur itu -> lepas dulu
        if (host != null && viaService && IslandAccessibilityService.instance == null) hide()
        val existing = host
        if (existing != null) {
            lp?.let { it.y = yFor(level); runCatching { (hostWm ?: wm).updateViewLayout(existing, it) } }
            return
        }
        val o = OverlayOwner().also { it.create(); it.resume() }
        val v = IslandHost(app) { expanded.value = false }
        v.setViewTreeLifecycleOwner(o)
        v.setViewTreeSavedStateRegistryOwner(o)
        v.compose.setContent {
            OtacixTheme {
                IslandRoot(
                    expanded = expanded.value,
                    setExpanded = { expanded.value = it },
                    openApp = { openApp() },
                )
            }
        }
        // izin overlay biasa diutamakan; kalau tidak ada, pakai layanan aksesibilitas
        val svc = IslandAccessibilityService.instance
        val useService = !canDraw() && svc != null
        val manager = if (useService) svc!!.getSystemService(Context.WINDOW_SERVICE) as WindowManager else wm
        val p = params(level, useService)
        try {
            manager.addView(v, p)
            host = v; owner = o; lp = p; viaService = useService; hostWm = manager
        } catch (e: Exception) {
            o.destroy()
        }
    }

    private fun hide() {
        expanded.value = false
        val v = host ?: return
        host = null
        runCatching { (hostWm ?: wm).removeView(v) }
        hostWm = null
        owner?.destroy()
        owner = null
        lp = null
    }

    private fun openApp() {
        expanded.value = false
        runCatching {
            app.startActivity(
                Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }
}
