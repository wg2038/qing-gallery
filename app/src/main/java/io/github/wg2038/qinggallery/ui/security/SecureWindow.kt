package io.github.wg2038.qinggallery.ui.security

import android.view.Window
import android.view.WindowManager
import java.util.WeakHashMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.view.WindowCompat
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.core.findHostActivity

/**
 * Full-screen edge-to-edge [Dialog] hardened with `FLAG_SECURE` and matching system-bar icon
 * polarity so sensitive prompts never leak into screenshots or the Recents snapshot.
 */
@Composable
internal fun SecureFullscreenDialog(
    onDismissRequest: () -> Unit,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    content: @Composable () -> Unit,
) {
    val isDarkTheme = LocalQingIsDarkTheme.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn,
        ),
    ) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        if (!dialogView.isInEditMode) {
            SideEffect {
                val window = dialogWindow ?: return@SideEffect
                val insetsController = WindowCompat.getInsetsController(window, dialogView)
                insetsController.isAppearanceLightStatusBars = !isDarkTheme
                insetsController.isAppearanceLightNavigationBars = !isDarkTheme
            }
            DisposableEffect(dialogWindow) {
                dialogWindow?.let { window ->
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    configureFullscreenDialogWindow(window)
                }
                onDispose {
                    dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
        content()
    }
}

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
 * Reference-counts active `FLAG_SECURE` holders per [Window] so disposing one secure overlay
 * (e.g. `AppLockOverlay`) can never prematurely strip protection still required by another holder
 * (e.g. `MainActivity` while lock state is active).
 */
internal object SecureWindowFlagController {
    private val holderCounts = WeakHashMap<Window, Int>()

    @Synchronized
    fun acquire(window: Window) {
        val next = (holderCounts[window] ?: 0) + 1
        holderCounts[window] = next
        if (next == 1) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    @Synchronized
    fun release(window: Window) {
        val current = holderCounts[window] ?: return
        if (current <= 1) {
            holderCounts.remove(window)
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            holderCounts[window] = current - 1
        }
    }

    @Synchronized
    internal fun activeCount(window: Window): Int = holderCounts[window] ?: 0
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
        if (window != null) {
            SecureWindowFlagController.acquire(window)
        }
        onDispose {
            if (window != null) {
                SecureWindowFlagController.release(window)
            }
        }
    }
}

