@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.security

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import kotlinx.coroutines.flow.Flow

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
    var isVerifying by remember { mutableStateOf(false) }
    SecureFullscreenDialog(
        onDismissRequest = { if (!isVerifying) onDismiss() },
    ) {
        val controller = rememberPinVerificationController(
            biometricEnabled = biometricEnabled,
            pinAttemptState = pinAttemptState,
            biometricTitleRes = R.string.settings_auth_title,
            biometricSubtitleRes = R.string.settings_auth_subtitle,
            onVerifyPin = onVerifyPin,
            onPinVerified = onVerified,
            onBiometricVerified = onVerified,
            onReanchorLockout = onReanchorLockout,
        )
        LaunchedEffect(controller.isVerifying) {
            isVerifying = controller.isVerifying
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
                    IconButton(onClick = onDismiss, enabled = !controller.isVerifying) {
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
                        pin = controller.pin,
                        errorMessage = controller.displayedError,
                        showBiometricButton = controller.biometricAllowed,
                        showActionButton = false,
                        shakeTrigger = controller.shakeTrigger,
                        bottomStartIcon = if (controller.pin.isNotEmpty()) QingIcons.Close else null,
                        bottomStartDescription = stringResource(R.string.action_clear),
                        onBottomStartClick = controller.onClearPin,
                        onPinChange = controller.onPinChange,
                        onSubmitPin = controller.onSubmitPin,
                        onBiometricClick = controller.onLaunchBiometric,
                    )
                }
            }
        }
    }
}
