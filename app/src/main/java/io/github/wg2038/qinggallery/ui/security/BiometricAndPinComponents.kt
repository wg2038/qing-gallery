@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.security

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.annotation.StringRes
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.core.findHostActivity
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.usecase.PinAttemptPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Delay after the last digit so the filled dots finish their spring before verification starts. */
private const val PIN_AUTO_SUBMIT_DELAY_MS = 100L

internal class PinVerificationController(
    val pin: String,
    val displayedError: String?,
    val canBiometric: Boolean,
    val biometricAllowed: Boolean,
    val shakeTrigger: Int,
    val isVerifying: Boolean,
    val onPinChange: (String) -> Unit,
    val onClearPin: () -> Unit,
    val onSubmitPin: () -> Unit,
    val onLaunchBiometric: () -> Unit,
)

/**
 * Shared PIN + biometric verification state machine used by both [AppLockOverlay] and
 * [PinVerifyDialog], keeping monotonic-clock lockout handling, auto-submit, and cold-start
 * biometric gating identical across both entry points.
 */
@Composable
internal fun rememberPinVerificationController(
    biometricEnabled: Boolean,
    pinAttemptState: Flow<PinAttemptState>,
    @StringRes biometricTitleRes: Int,
    @StringRes biometricSubtitleRes: Int,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onPinVerified: () -> Unit,
    onBiometricVerified: () -> Unit,
    onReanchorLockout: suspend () -> Unit = {},
): PinVerificationController {
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current
    val activity = context.findHostActivity() as? FragmentActivity
    val coroutineScope = rememberCoroutineScope()

    // Biometric capability queries the platform over Binder; probe it off the
    // main thread instead of blocking the composition that draws the lock shield.
    var canBiometric by remember(biometricEnabled, context) { mutableStateOf(false) }
    var biometricCryptoFailed by remember(biometricEnabled, context) { mutableStateOf(false) }
    var activeBiometricPrompt by remember { mutableStateOf<BiometricPrompt?>(null) }
    LaunchedEffect(biometricEnabled, context) {
        canBiometric = if (!biometricEnabled) {
            false
        } else {
            withContext(Dispatchers.IO) {
                BiometricAuthHelper.canUseBiometric(context)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                activeBiometricPrompt?.cancelAuthentication()
            } catch (_: Throwable) {
            }
            activeBiometricPrompt = null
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

    // Seed the countdown from the persisted throttle state so a cooldown that is already running
    // when the prompt mounts shows its remaining time and disables input immediately. A persisted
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

    val effectiveCanBiometric = canBiometric && !biometricCryptoFailed
    val isAttemptStateReady = latestAttemptState != null
    val biometricAllowed = effectiveCanBiometric && isAttemptStateReady && lockoutSecondsLeft == 0
    val currentAttemptState by rememberUpdatedState(latestAttemptState)
    val currentLockoutSecondsLeft by rememberUpdatedState(lockoutSecondsLeft)
    val currentOnPinVerified by rememberUpdatedState(onPinVerified)
    val currentOnBiometricVerified by rememberUpdatedState(onBiometricVerified)

    val launchBiometric: () -> Unit = {
        if (biometricAllowed && activity != null) {
            try {
                activeBiometricPrompt?.cancelAuthentication()
            } catch (_: Throwable) {
            }
            activeBiometricPrompt = BiometricAuthHelper.authenticate(
                activity = activity,
                title = resources.getString(biometricTitleRes),
                subtitle = resources.getString(biometricSubtitleRes),
                negativeButtonText = resources.getString(R.string.security_use_pin),
                onSuccess = {
                    activeBiometricPrompt = null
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
                        currentOnBiometricVerified()
                    }
                },
                onErrorDetail = { errorCode, errString ->
                    activeBiometricPrompt = null
                    if (errorCode == BiometricAuthHelper.ERROR_CRYPTO_UNAVAILABLE) {
                        biometricCryptoFailed = true
                    } else if (!BiometricAuthHelper.isUserDismissalError(errorCode) &&
                        errString.isNotBlank()
                    ) {
                        errorMessage = errString.toString()
                    }
                },
            )
        }
    }

    var hasAutoPromptedBiometric by remember(pinAttemptState) { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, pinAttemptState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                try {
                    activeBiometricPrompt?.cancelAuthentication()
                } catch (_: Throwable) {
                }
                activeBiometricPrompt = null
                // Allow biometric prompt again after genuinely leaving the app (e.g. Back/Home).
                hasAutoPromptedBiometric = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Wait until the hosting window (Activity or Dialog) actually has focus before launching the
    // system BiometricPrompt so it never races window attachment or strands focus on dismissal.
    LaunchedEffect(effectiveCanBiometric, isAttemptStateReady, windowInfo.isWindowFocused) {
        if (!hasAutoPromptedBiometric &&
            effectiveCanBiometric &&
            isAttemptStateReady &&
            lockoutSecondsLeft == 0 &&
            windowInfo.isWindowFocused
        ) {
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
                        is PinVerificationResult.Success -> currentOnPinVerified()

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
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    pin = ""
                    shakeTrigger++
                    errorMessage = resources.getString(R.string.security_pin_verify_failed)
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

    return PinVerificationController(
        pin = pin,
        displayedError = displayedError,
        canBiometric = effectiveCanBiometric,
        biometricAllowed = biometricAllowed,
        shakeTrigger = shakeTrigger,
        isVerifying = isVerifying,
        onPinChange = { next ->
            if (!isVerifying && lockoutSecondsLeft == 0) {
                pin = next
                errorMessage = null
            }
        },
        onClearPin = {
            errorMessage = null
            pin = ""
        },
        onSubmitPin = submitPin,
        onLaunchBiometric = launchBiometric,
    )
}

object BiometricAuthHelper {

    private const val TAG = "BiometricAuthHelper"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    internal const val BIOMETRIC_KEY_ALIAS = "qing_gallery_biometric_strong_key"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"

    private val keyLock = Any()

    internal const val ERROR_CRYPTO_UNAVAILABLE = -1001

    internal const val ALLOWED_AUTHENTICATORS: Int =
        BiometricManager.Authenticators.BIOMETRIC_STRONG

    internal fun isUserDismissalError(errorCode: Int): Boolean =
        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
            errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
            errorCode == BiometricPrompt.ERROR_CANCELED

    fun canUseBiometric(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun loadKeyStore(): java.security.KeyStore =
        java.security.KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun generateBiometricKey(): javax.crypto.SecretKey {
        val generator = javax.crypto.KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun createCryptoObject(): BiometricPrompt.CryptoObject? {
        return try {
            val cipher = synchronized(keyLock) { initEncryptCipher() } ?: return null
            BiometricPrompt.CryptoObject(cipher)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize biometric CryptoObject", t)
            null
        }
    }

    /**
     * Initializes an encryption cipher only for an already-existing biometric Keystore key.
     * Never creates a new key implicitly: if the key is missing or has been permanently
     * invalidated by a new biometric enrollment, deletes any invalidated entry and returns null
     * so callers fall back to application PIN verification.
     */
    internal fun initEncryptCipher(
        keyStore: java.security.KeyStore = loadKeyStore(),
        cipherInitializer: (javax.crypto.SecretKey) -> javax.crypto.Cipher = { key ->
            javax.crypto.Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
                init(javax.crypto.Cipher.ENCRYPT_MODE, key)
            }
        },
    ): javax.crypto.Cipher? {
        val key = getExistingBiometricKey(keyStore) ?: return null
        return try {
            cipherInitializer(key)
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(
                TAG,
                "Biometric key permanently invalidated; deleting entry and requiring PIN verification",
                e,
            )
            try {
                keyStore.deleteEntry(BIOMETRIC_KEY_ALIAS)
            } catch (deleteError: Throwable) {
                Log.w(TAG, "Failed to delete invalidated biometric key entry", deleteError)
            }
            null
        }
    }

    private fun getExistingBiometricKey(keyStore: java.security.KeyStore): javax.crypto.SecretKey? =
        runCatching {
            keyStore.getKey(BIOMETRIC_KEY_ALIAS, null) as? javax.crypto.SecretKey
        }.getOrNull()

    /**
     * Explicitly deletes any existing biometric Keystore entry and generates a fresh key bound to
     * the currently enrolled biometric set. Invoke only from explicitly authorized flows (initial
     * biometric setup or after verifying the application PIN).
     */
    fun recreateBiometricKey(): javax.crypto.SecretKey? = synchronized(keyLock) {
        recreateBiometricKeyInternal(
            keyStoreProvider = ::loadKeyStore,
            keyGenerator = ::generateBiometricKey,
        )
    }

    internal fun recreateBiometricKeyInternal(
        keyStoreProvider: () -> java.security.KeyStore,
        keyGenerator: () -> javax.crypto.SecretKey,
    ): javax.crypto.SecretKey? {
        return try {
            val keyStore = keyStoreProvider()
            try {
                if (keyStore.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                    keyStore.deleteEntry(BIOMETRIC_KEY_ALIAS)
                }
            } catch (deleteError: Throwable) {
                Log.w(TAG, "Failed to delete existing biometric key entry before recreation", deleteError)
            }
            keyGenerator()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to recreate biometric key", t)
            null
        }
    }

    /**
     * Ensures a valid biometric Keystore key exists after the user has verified the application
     * PIN (or completed initial PIN setup). Preserves an already-valid key and recreates it only
     * when missing or permanently invalidated by a biometric enrollment change.
     */
    fun ensureBiometricKeyAfterPinVerified(context: Context? = null): Boolean {
        if (context != null && !canUseBiometric(context)) {
            return false
        }
        return synchronized(keyLock) {
            ensureBiometricKeyAfterPinVerifiedInternal(
                keyStoreProvider = ::loadKeyStore,
                cipherInitializer = { key ->
                    javax.crypto.Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
                        init(javax.crypto.Cipher.ENCRYPT_MODE, key)
                    }
                },
                keyGenerator = ::generateBiometricKey,
            )
        }
    }

    internal fun ensureBiometricKeyAfterPinVerifiedInternal(
        keyStoreProvider: () -> java.security.KeyStore,
        cipherInitializer: (javax.crypto.SecretKey) -> javax.crypto.Cipher,
        keyGenerator: () -> javax.crypto.SecretKey,
    ): Boolean {
        return try {
            val keyStore = keyStoreProvider()
            if (initEncryptCipher(keyStore, cipherInitializer) != null) {
                return true
            }
            recreateBiometricKeyInternal(
                keyStoreProvider = { keyStore },
                keyGenerator = keyGenerator,
            ) != null
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to ensure biometric key after PIN verification", t)
            false
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: () -> Unit = {},
        onErrorDetail: (errorCode: Int, errString: CharSequence) -> Unit = { _, _ -> onError() },
    ): BiometricPrompt? {
        if (activity.isFinishing || activity.isDestroyed) {
            onErrorDetail(BiometricPrompt.ERROR_CANCELED, "")
            return null
        }
        // Require a Keystore-backed CryptoObject for strong biometric authentication.
        // If no valid Keystore key is available or cipher initialization fails, fall back
        // gracefully to PIN rather than downgrading to weak/non-cryptographic biometric auth.
        val cryptoObject = createCryptoObject()
        if (cryptoObject == null) {
            Log.w(TAG, "Strong biometric unavailable: CryptoObject creation returned null")
            onErrorDetail(ERROR_CRYPTO_UNAVAILABLE, "")
            return null
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authenticatedCipher = result.cryptoObject?.cipher
                    val cryptoVerified = authenticatedCipher != null && runCatching {
                        authenticatedCipher.doFinal(byteArrayOf(0))
                        true
                    }.onFailure { t ->
                        Log.e(TAG, "Biometric cipher finalization failed", t)
                    }.getOrDefault(false)
                    if (cryptoVerified) {
                        onSuccess()
                    } else {
                        onErrorDetail(ERROR_CRYPTO_UNAVAILABLE, "")
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!isUserDismissalError(errorCode)) {
                        Log.w(TAG, "Biometric auth error $errorCode: $errString")
                    }
                    onErrorDetail(errorCode, errString)
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()
        return try {
            prompt.authenticate(info, cryptoObject)
            prompt
        } catch (t: Throwable) {
            Log.e(TAG, "BiometricPrompt.authenticate failed", t)
            onErrorDetail(ERROR_CRYPTO_UNAVAILABLE, "")
            null
        }
    }
}

@Composable
fun PinKeypadPanel(
    title: String,
    subtitle: String?,
    pin: String,
    errorMessage: String?,
    showBiometricButton: Boolean,
    onPinChange: (String) -> Unit,
    onSubmitPin: () -> Unit,
    onBiometricClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeIcon: ImageVector = QingIcons.Lock,
    badgeShape: Shape = MaterialShapes.Clover4Leaf.toShape(),
    slotCount: Int = PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH,
    maxPinLength: Int = PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH,
    actionLabel: String = stringResource(R.string.security_unlock_action),
    isActionEnabled: Boolean = PinCredentialHelper.isValidPinFormat(pin),
    showActionButton: Boolean = true,
    stepIndicatorText: String? = null,
    shakeTrigger: Int = 0,
    bottomStartIcon: ImageVector? = null,
    bottomStartDescription: String? = null,
    onBottomStartClick: (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val dotsShakeOffset = remember { Animatable(0f) }

    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            dotsShakeOffset.snapTo(0f)
            val keyframes = listOf(-14f, 14f, -10f, 10f, -5f, 5f, 0f)
            for (offset in keyframes) {
                dotsShakeOffset.animateTo(
                    targetValue = offset,
                    animationSpec = tween(durationMillis = 40),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier.size(64.dp),
            shape = badgeShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        if (!stepIndicatorText.isNullOrBlank()) {
            QingExpressivePill(
                text = stepIndicatorText,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Animated PIN indicator dots
        Row(
            modifier = Modifier
                .heightIn(min = 20.dp)
                .graphicsLayer { translationX = dotsShakeOffset.value },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (idx in 0 until slotCount) {
                val filled = idx < pin.length
                val dotSize by animateDpAsState(
                    targetValue = if (filled) 16.dp else 12.dp,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "pin_dot_size_$idx",
                )
                val dotColor by animateColorAsState(
                    targetValue = when {
                        errorMessage != null -> MaterialTheme.colorScheme.error
                        filled -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "pin_dot_$idx",
                )
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.labelMedium.emphasized(),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }

        // M3E Numeric keypad
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { rowDigits ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    rowDigits.forEach { digit ->
                        KeypadDigitButton(
                            label = digit,
                            onClick = {
                                if (pin.length < maxPinLength) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPinChange(pin + digit)
                                }
                            },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                when {
                    showBiometricButton -> {
                        KeypadIconButton(
                            icon = QingIcons.Fingerprint,
                            contentDescription = stringResource(R.string.security_biometric_unlock),
                            onClick = onBiometricClick,
                        )
                    }
                    bottomStartIcon != null && onBottomStartClick != null -> {
                        KeypadIconButton(
                            icon = bottomStartIcon,
                            contentDescription = bottomStartDescription.orEmpty(),
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onBottomStartClick()
                            },
                        )
                    }
                    else -> Spacer(modifier = Modifier.size(72.dp))
                }

                KeypadDigitButton(
                    label = "0",
                    onClick = {
                        if (pin.length < maxPinLength) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPinChange(pin + "0")
                        }
                    },
                )

                KeypadIconButton(
                    icon = QingIcons.Backspace,
                    contentDescription = stringResource(R.string.security_pin_backspace),
                    onClick = {
                        if (pin.isNotEmpty()) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPinChange(pin.dropLast(1))
                        }
                    },
                )
            }
        }

        if (showActionButton) {
            Button(
                onClick = onSubmitPin,
                enabled = isActionEnabled,
                shape = QingShapeTokens.Pill,
                modifier = Modifier
                    .width(220.dp)
                    .height(48.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge.emphasized(),
                )
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    label: String,
    onClick: () -> Unit,
) {
    M3eKeypadKeySurface(
        restingColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        pressedColor = MaterialTheme.colorScheme.secondaryContainer,
        restingContentColor = MaterialTheme.colorScheme.onSurface,
        pressedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        onClick = onClick,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.headlineSmall.emphasized().tabularNumbers(),
        )
    }
}

@Composable
private fun KeypadIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    M3eKeypadKeySurface(
        restingColor = MaterialTheme.colorScheme.surfaceContainer,
        pressedColor = MaterialTheme.colorScheme.primaryContainer,
        restingContentColor = MaterialTheme.colorScheme.primary,
        pressedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        onClick = onClick,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun M3eKeypadKeySurface(
    restingColor: Color,
    pressedColor: Color,
    restingContentColor: Color,
    pressedContentColor: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "keypad_key_scale",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (pressed) 20.dp else 36.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "keypad_key_corner",
    )
    val bgColor by animateColorAsState(
        targetValue = if (pressed) pressedColor else restingColor,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "keypad_key_bg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (pressed) pressedContentColor else restingContentColor,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "keypad_key_fg",
    )
    val shape = RoundedCornerShape(cornerRadius)

    Surface(
        modifier = Modifier
            .size(72.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = shape,
        color = bgColor,
        contentColor = fgColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
