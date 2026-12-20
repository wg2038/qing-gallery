package io.github.wg2038.qinggallery.ui.security

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.findHostActivity
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import kotlinx.coroutines.flow.Flow

/**
 * Fullscreen M3E privacy shield guarding the entire application when App Lock is engaged.
 *
 * On cold start before the navigation graph is mounted (`useDialogWindow = false`), rendering
 * straight inside the Activity window avoids cross-window focus races with `BiometricPrompt`.
 * After the graph has been mounted once (`useDialogWindow = true`), a dedicated Dialog window
 * keeps any popup, sheet, or menu opened prior to locking covered.
 */
@Composable
fun AppLockOverlay(
    biometricEnabled: Boolean,
    pinAttemptState: Flow<PinAttemptState>,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onBiometricUnlocked: () -> Unit,
    onReanchorLockout: suspend () -> Unit = {},
    useDialogWindow: Boolean = true,
) {
    // The lock screen sits above possibly sensitive content: never let it reach screenshots
    // or the Recents snapshot.
    SecureWindowEffect()

    if (useDialogWindow) {
        SecureFullscreenDialog(
            onDismissRequest = {},
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ) {
            AppLockOverlayContent(
                biometricEnabled = biometricEnabled,
                pinAttemptState = pinAttemptState,
                onVerifyPin = onVerifyPin,
                onBiometricUnlocked = onBiometricUnlocked,
                onReanchorLockout = onReanchorLockout,
            )
        }
    } else {
        AppLockOverlayContent(
            biometricEnabled = biometricEnabled,
            pinAttemptState = pinAttemptState,
            onVerifyPin = onVerifyPin,
            onBiometricUnlocked = onBiometricUnlocked,
            onReanchorLockout = onReanchorLockout,
        )
    }
}

@Composable
private fun AppLockOverlayContent(
    biometricEnabled: Boolean,
    pinAttemptState: Flow<PinAttemptState>,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onBiometricUnlocked: () -> Unit,
    onReanchorLockout: suspend () -> Unit,
) {
    val activity = LocalContext.current.findHostActivity() as? FragmentActivity
    val controller = rememberPinVerificationController(
        biometricEnabled = biometricEnabled,
        pinAttemptState = pinAttemptState,
        biometricTitleRes = R.string.app_lock_biometric_title,
        biometricSubtitleRes = R.string.app_lock_biometric_subtitle,
        onVerifyPin = onVerifyPin,
        onPinVerified = {},
        onBiometricVerified = onBiometricUnlocked,
        onReanchorLockout = onReanchorLockout,
    )

    // Keep BackHandler unconditionally enabled so pressing Back at any destination (including
    // inside a non-dismissible Dialog) backgrounds the app cleanly without dismissing the lock
    // shield or mutating the underlying navigation back stack.
    BackHandler(enabled = true) {
        activity?.moveTaskToBack(true)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        PinKeypadPanel(
            title = stringResource(R.string.app_lock_title),
            subtitle = stringResource(
                if (controller.canBiometric) {
                    R.string.app_lock_subtitle
                } else {
                    R.string.app_lock_subtitle_pin_only
                },
            ),
            pin = controller.pin,
            errorMessage = controller.displayedError,
            showBiometricButton = controller.biometricAllowed,
            // The 4th digit auto-verifies, so the redundant unlock button stays hidden.
            showActionButton = false,
            shakeTrigger = controller.shakeTrigger,
            onPinChange = controller.onPinChange,
            onSubmitPin = controller.onSubmitPin,
            onBiometricClick = controller.onLaunchBiometric,
        )
    }
}
