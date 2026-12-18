@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.security

import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.core.findHostActivity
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
 * Fullscreen M3E PIN/biometric re-authentication prompt used before sensitive settings changes.
 * Shares the same throttling rules and keypad widget as the App Lock shield.
 */
@Composable
fun PinVerifyDialog(
    biometricEnabled: Boolean,
    pinAttemptState: Flow<PinAttemptState>,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onVerified: () -> Unit,
    onDismiss: () -> Unit,
    onReanchorLockout: suspend () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val isDarkTheme = LocalQingIsDarkTheme.current
    val activity = context.findHostActivity() as? FragmentActivity
    val coroutineScope = rememberCoroutineScope()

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
    var latestAttemptState by remember(pinAttemptState) { mutableStateOf<PinAttemptState?>(null) }
    var lockoutUntilElapsedMillis by remember { mutableLongStateOf(0L) }
    var nowElapsedMillis by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    var isVerifying by remember { mutableStateOf(false) }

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
    val currentOnVerified by rememberUpdatedState(onVerified)

    val launchBiometric: () -> Unit = {
        if (biometricAllowed && activity != null) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = resources.getString(R.string.settings_auth_title),
                subtitle = resources.getString(R.string.settings_auth_subtitle),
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
                        currentOnVerified()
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
                        is PinVerificationResult.Success -> onVerified()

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

    LaunchedEffect(pin, lockoutSecondsLeft, isVerifying) {
        if (lockoutSecondsLeft == 0 &&
            !isVerifying &&
            pin.length >= PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH
        ) {
            delay(PIN_AUTO_SUBMIT_DELAY_MS)
            submitPin()
        }
    }

    Dialog(
        onDismissRequest = { if (!isVerifying) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        if (!dialogView.isInEditMode) {
            SideEffect {
                val window = dialogWindow ?: return@SideEffect
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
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

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss, enabled = !isVerifying) {
                        Icon(
                            imageVector = QingIcons.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PinKeypadPanel(
                        title = stringResource(R.string.settings_auth_title),
                        subtitle = stringResource(R.string.settings_auth_subtitle),
                        pin = pin,
                        errorMessage = displayedError,
                        showBiometricButton = biometricAllowed,
                        showActionButton = false,
                        shakeTrigger = shakeTrigger,
                        bottomStartIcon = if (pin.isNotEmpty()) QingIcons.Close else null,
                        bottomStartDescription = stringResource(R.string.action_clear),
                        onBottomStartClick = {
                            errorMessage = null
                            pin = ""
                        },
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
    }
}
