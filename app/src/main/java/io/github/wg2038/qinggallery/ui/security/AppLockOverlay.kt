package io.github.wg2038.qinggallery.ui.security

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import android.os.SystemClock
import androidx.fragment.app.FragmentActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.findHostActivity
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.usecase.PinAttemptPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Delay after the last digit so the filled dots finish their spring before verification starts. */
private const val PIN_AUTO_SUBMIT_DELAY_MS = 100L

/**
 * Fullscreen M3E privacy shield guarding the entire application when App Lock is engaged.
 */
@Composable
fun AppLockOverlay(
    biometricEnabled: Boolean,
    pinAttemptState: Flow<PinAttemptState>,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onBiometricUnlocked: () -> Unit,
    onReanchorLockout: suspend () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val isDarkTheme = LocalQingIsDarkTheme.current
    val activity = context.findHostActivity() as? FragmentActivity
    val coroutineScope = rememberCoroutineScope()
    // Biometric capability queries the platform over Binder; probe it off the
    // main thread instead of blocking the composition that draws the lock shield.
    var canBiometric by remember(biometricEnabled, context) { mutableStateOf(false) }
    LaunchedEffect(biometricEnabled, context) {
        canBiometric = if (!biometricEnabled) {
            false
        } else {
            withContext(Dispatchers.IO) {
                BiometricAuthHelper.canUseBiometric(context)
            }
        }
    }

    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // Null until the first persisted throttle state arrives so biometric auto-prompt
    // cannot race ahead of an active lockout on cold start.
    var latestAttemptState by remember(pinAttemptState) { mutableStateOf<PinAttemptState?>(null) }
    // The countdown runs on the monotonic clock so moving the wall clock cannot
    // visually (or actually) end the cooldown early.
    var lockoutUntilElapsedMillis by remember { mutableLongStateOf(0L) }
    var nowElapsedMillis by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    var isVerifying by remember { mutableStateOf(false) }

    // The lock screen sits above possibly sensitive content: never let it reach screenshots
    // or the Recents snapshot.
    SecureWindowEffect()

    val lockoutSecondsLeft = remember(lockoutUntilElapsedMillis, nowElapsedMillis) {
        (((lockoutUntilElapsedMillis - nowElapsedMillis) + 999L) / 1000L).coerceAtLeast(0L).toInt()
    }

    LaunchedEffect(lockoutUntilElapsedMillis) {
        if (lockoutUntilElapsedMillis <= SystemClock.elapsedRealtime()) {
            nowElapsedMillis = SystemClock.elapsedRealtime()
            return@LaunchedEffect
        }
        while (SystemClock.elapsedRealtime() < lockoutUntilElapsedMillis) {
            nowElapsedMillis = SystemClock.elapsedRealtime()
            delay(500L)
        }
        nowElapsedMillis = SystemClock.elapsedRealtime()
        errorMessage = null
    }

    // Seed the countdown from the persisted throttle state so a cooldown that
    // is already running when the overlay mounts (e.g. the process died while
    // locked out) shows its remaining time and disables input immediately,
    // instead of starting at zero until the next failed attempt. A persisted
    // deadline only ever extends the locally shown countdown, never shortens it.
    LaunchedEffect(pinAttemptState) {
        pinAttemptState.collect { state ->
            val nowElapsed = SystemClock.elapsedRealtime()
            if (PinAttemptPolicy.isFromPreviousBoot(state, nowElapsed)) {
                onReanchorLockout()
            }
            val remaining = PinAttemptPolicy.remainingLockoutMillis(
                state = state,
                nowMillis = System.currentTimeMillis(),
                nowElapsedMillis = nowElapsed,
            )
            if (remaining > 0L) {
                val untilElapsed = nowElapsed + remaining
                if (untilElapsed > lockoutUntilElapsedMillis) {
                    lockoutUntilElapsedMillis = untilElapsed
                    nowElapsedMillis = nowElapsed
                }
            }
            latestAttemptState = state
        }
    }

    val displayedError = if (lockoutSecondsLeft > 0) {
        resources.getString(R.string.security_pin_locked_out, lockoutSecondsLeft)
    } else {
        errorMessage
    }

    val isAttemptStateReady = latestAttemptState != null
    val biometricAllowed = canBiometric && isAttemptStateReady && lockoutSecondsLeft == 0
    val currentAttemptState by rememberUpdatedState(latestAttemptState)
    val currentLockoutSecondsLeft by rememberUpdatedState(lockoutSecondsLeft)
    val currentOnBiometricUnlocked by rememberUpdatedState(onBiometricUnlocked)

    val launchBiometric = {
        if (biometricAllowed && activity != null) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = resources.getString(R.string.app_lock_biometric_title),
                subtitle = resources.getString(R.string.app_lock_biometric_subtitle),
                negativeButtonText = resources.getString(R.string.security_use_pin),
                onSuccess = {
                    val state = currentAttemptState
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val stateLockedOut = state == null ||
                        (PinAttemptPolicy.isFromPreviousBoot(state, nowElapsed) &&
                            PinAttemptPolicy.hasLockoutMetadata(state)) ||
                        PinAttemptPolicy.remainingLockoutMillis(
                            state = state,
                            nowMillis = System.currentTimeMillis(),
                            nowElapsedMillis = nowElapsed,
                        ) > 0L
                    if (!stateLockedOut && currentLockoutSecondsLeft == 0) {
                        currentOnBiometricUnlocked()
                    }
                },
            )
        }
    }

    var hasAutoPromptedBiometric by remember(pinAttemptState) { mutableStateOf(false) }
    LaunchedEffect(canBiometric, isAttemptStateReady) {
        if (!hasAutoPromptedBiometric && canBiometric && isAttemptStateReady && lockoutSecondsLeft == 0) {
            hasAutoPromptedBiometric = true
            launchBiometric()
        }
    }

    val submitPin: () -> Unit = {
        val lockedOut = lockoutSecondsLeft > 0
        if (!lockedOut && !isVerifying && pin.length >= PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH) {
            isVerifying = true
            coroutineScope.launch {
                try {
                    when (val result = onVerifyPin(pin)) {
                        is PinVerificationResult.Success -> Unit

                        is PinVerificationResult.LockedOut -> {
                            pin = ""
                            shakeTrigger++
                            lockoutUntilElapsedMillis =
                                SystemClock.elapsedRealtime() + result.retryAfterMillis
                            nowElapsedMillis = SystemClock.elapsedRealtime()
                        }

                        is PinVerificationResult.WrongPin -> {
                            pin = ""
                            shakeTrigger++
                            val remaining = result.remainingAttemptsBeforeDelay
                            errorMessage = if (remaining in 1..2) {
                                resources.getQuantityString(
                                    R.plurals.security_pin_attempts_left,
                                    remaining,
                                    remaining,
                                )
                            } else {
                                resources.getString(R.string.security_pin_wrong)
                            }
                        }
                    }
                } finally {
                    isVerifying = false
                }
            }
        }
    }

    // Four digits fully entered: verify automatically once the dots settle, matching PinSetupDialog.
    LaunchedEffect(pin, lockoutSecondsLeft, isVerifying) {
        if (lockoutSecondsLeft == 0 &&
            !isVerifying &&
            pin.length >= PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH
        ) {
            delay(PIN_AUTO_SUBMIT_DELAY_MS)
            submitPin()
        }
    }

    // The lock shield must live in its own Window: Dialog, AlertDialog,
    // ModalBottomSheet and DropdownMenu content sits in separate Windows above
    // the Activity window, so a sibling Box here could be covered (and left
    // interactive) by any popup opened before the app locked.
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.let { window ->
                // FLAG_SECURE for the Dialog window itself; SecureWindowEffect()
                // above keeps the main Activity window protected as well.
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                configureFullscreenDialogWindow(window)
                window.setDimAmount(0f)
                window.attributes = window.attributes.apply {
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.MATCH_PARENT
                    dimAmount = 0f
                }
            }
            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        if (!dialogView.isInEditMode) {
            SideEffect {
                val window = dialogWindow ?: return@SideEffect
                val insetsController = WindowCompat.getInsetsController(window, dialogView)
                insetsController.isAppearanceLightStatusBars = !isDarkTheme
                insetsController.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }

        // Inside a non-dismissible Dialog, DialogWrapper owns its own back dispatcher
        // and swallows Back when no enabled BackHandler is registered. Keep BackHandler
        // unconditionally enabled so pressing Back at any destination (including root)
        // backgrounds the app cleanly without dismissing the lock shield or mutating
        // the underlying navigation back stack.
        BackHandler(enabled = true) {
            activity?.moveTaskToBack(true)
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
                            // Consume every change so no touch ever leaks to the unlocked UI beneath.
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            PinKeypadPanel(
                title = stringResource(R.string.app_lock_title),
                subtitle = stringResource(
                    if (canBiometric) R.string.app_lock_subtitle else R.string.app_lock_subtitle_pin_only,
                ),
                pin = pin,
                errorMessage = displayedError,
                showBiometricButton = biometricAllowed,
                // The 4th digit auto-verifies, so the redundant unlock button stays hidden.
                showActionButton = false,
                shakeTrigger = shakeTrigger,
                onPinChange = { next ->
                    if (!isVerifying && lockoutSecondsLeft == 0) {
                        pin = next
                        errorMessage = null
                    }
                },
                onSubmitPin = submitPin,
                onBiometricClick = launchBiometric,
            )
        }
    }
}
