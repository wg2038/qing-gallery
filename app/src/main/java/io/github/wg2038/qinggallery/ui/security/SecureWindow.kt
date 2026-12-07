package io.github.wg2038.qinggallery.ui.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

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

/**
 * Walks the context wrapper chain so Compose's themed context still resolves its Activity.
 */
internal fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
