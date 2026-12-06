package io.github.wg2038.qinggallery.ui.security

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import io.github.wg2038.qinggallery.R
import kotlinx.coroutines.launch

/**
 * Fullscreen M3E privacy shield guarding the entire application when App Lock is engaged.
 */
@Composable
fun AppLockOverlay(
    biometricEnabled: Boolean,
    onVerifyPin: suspend (String) -> Boolean,
    onBiometricUnlocked: () -> Unit,
    isAtRootDestination: Boolean = true,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = context as? FragmentActivity
    val coroutineScope = rememberCoroutineScope()
    val canBiometric = remember(biometricEnabled, context) {
        biometricEnabled && BiometricAuthHelper.canUseBiometric(context)
    }

    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Allow Android 14+ predictive Back-to-Home when at a root destination;
    // only intercept when deeper routes sit underneath so backstack isn't mutated while locked.
    BackHandler(enabled = !isAtRootDestination) {
        activity?.moveTaskToBack(true)
    }

    val launchBiometric = {
        if (canBiometric && activity != null) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = resources.getString(R.string.app_lock_biometric_title),
                subtitle = resources.getString(R.string.app_lock_biometric_subtitle),
                negativeButtonText = resources.getString(R.string.security_use_pin),
                onSuccess = onBiometricUnlocked,
            )
        }
    }

    LaunchedEffect(canBiometric) {
        if (canBiometric) {
            launchBiometric()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                    } while (event.changes.any { it.pressed })
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        PinKeypadPanel(
            title = stringResource(R.string.app_lock_title),
            subtitle = stringResource(R.string.app_lock_subtitle),
            pin = pin,
            errorMessage = errorMessage,
            showBiometricButton = canBiometric,
            onPinChange = { next ->
                pin = next
                errorMessage = null
            },
            onSubmitPin = {
                coroutineScope.launch {
                    val ok = onVerifyPin(pin)
                    if (!ok) {
                        pin = ""
                        errorMessage = resources.getString(R.string.security_pin_wrong)
                    }
                }
            },
            onBiometricClick = launchBiometric,
        )
    }
}
