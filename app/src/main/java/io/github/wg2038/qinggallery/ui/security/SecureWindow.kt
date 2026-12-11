package io.github.wg2038.qinggallery.ui.security

import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.wg2038.qinggallery.core.findHostActivity

/**
 * Puts a full-screen Dialog window into true edge-to-edge drawing. Compose only auto-adds
 * `FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS` for wrap-content Dialog windows, so a dialog that forces
 * `MATCH_PARENT` height must opt in explicitly; the forced nav/status contrast scrims are also
 * disabled so the dialog's own surface paints edge to edge under the system bars. Callers keep
 * owning `FLAG_SECURE` so the window is still cleared on dispose. The status-bar contrast setter
 * is deprecated on newer APIs but remains the only way to drop the scrim on API 33–34.
 */
@Suppress("DEPRECATION")
internal fun configureFullscreenDialogWindow(window: Window) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    window.setLayout(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
    )
    window.setDimAmount(0f)
    window.isNavigationBarContrastEnforced = false
    window.isStatusBarContrastEnforced = false
    window.attributes = window.attributes.apply {
        layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        fitInsetsSides = 0
        dimAmount = 0f
    }
}

/**
 * Keeps the hosting window out of screenshots, screen recordings and the system Recents
 * snapshot while [enabled]. Applied to the privacy shield and the Locked Folder so locked
 * media can never leak through an OS-level surface capture.
 */
@Composable
fun SecureWindowEffect(enabled: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(enabled, view) {
        if (!enabled) return@DisposableEffect onDispose {}

        val window = view.context.findHostActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

