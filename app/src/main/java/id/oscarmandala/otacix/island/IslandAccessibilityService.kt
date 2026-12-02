package id.oscarmandala.otacix.island

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Layanan aksesibilitas KOSONG: dipakai hanya supaya Dynamic Island boleh digambar di atas aplikasi lain
 * (TYPE_ACCESSIBILITY_OVERLAY) tanpa izin "Tampil di atas aplikasi lain". Tidak membaca layar atau mengetik apa pun.
 */
class IslandAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); instance = this; active.value = true }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; active.value = false; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; active.value = false; super.onDestroy() }

    companion object {
        @Volatile var instance: IslandAccessibilityService? = null
        val active = MutableStateFlow(false)
    }
}
