@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper

object BiometricAuthHelper {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val BIOMETRIC_KEY_ALIAS = "qing_gallery_biometric_strong_key"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"

    internal const val ALLOWED_AUTHENTICATORS: Int =
        BiometricManager.Authenticators.BIOMETRIC_STRONG

    fun canUseBiometric(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun createCryptoObject(): BiometricPrompt.CryptoObject? {
        return try {
            val cipher = initEncryptCipher(recreateOnInvalidation = true) ?: return null
            BiometricPrompt.CryptoObject(cipher)
        } catch (_: Throwable) {
            null
        }
    }

    private fun initEncryptCipher(recreateOnInvalidation: Boolean): javax.crypto.Cipher? {
        val keyStore = java.security.KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = getOrCreateBiometricKey(keyStore) ?: return null
        val cipher = javax.crypto.Cipher.getInstance(CIPHER_TRANSFORMATION)
        return try {
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
            cipher
        } catch (_: KeyPermanentlyInvalidatedException) {
            if (!recreateOnInvalidation) return null
            runCatching { keyStore.deleteEntry(BIOMETRIC_KEY_ALIAS) }
            initEncryptCipher(recreateOnInvalidation = false)
        }
    }

    private fun getOrCreateBiometricKey(keyStore: java.security.KeyStore): javax.crypto.SecretKey? {
        val existing = runCatching {
            keyStore.getKey(BIOMETRIC_KEY_ALIAS, null) as? javax.crypto.SecretKey
        }.getOrNull()
        if (existing != null) return existing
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

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: () -> Unit = {},
    ) {
        // Require a Keystore-backed CryptoObject for strong biometric authentication.
        // If Keystore key creation or cipher initialization fails, fall back gracefully to PIN
        // rather than downgrading to weak/non-cryptographic biometric auth.
        val cryptoObject = createCryptoObject()
        if (cryptoObject == null) {
            onError()
            return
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
                    }.getOrDefault(false)
                    if (cryptoVerified) {
                        onSuccess()
                    } else {
                        onError()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError()
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()
        try {
            prompt.authenticate(info, cryptoObject)
        } catch (_: Throwable) {
            onError()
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
