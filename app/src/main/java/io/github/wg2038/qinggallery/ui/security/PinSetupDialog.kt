package io.github.wg2038.qinggallery.ui.security

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper

/**
 * Full-screen M3E numeric keypad flow guiding the user through creating or updating
 * a 4-to-6-digit privacy PIN without harsh text input fields.
 */
@Composable
fun PinSetupDialog(
    isChangingExisting: Boolean,
    onPinConfirmed: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var stepConfirm by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    val handleBack: () -> Unit = {
        if (stepConfirm) {
            stepConfirm = false
            confirmPin = ""
            errorRes = null
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = handleBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(enabled = stepConfirm, onBack = handleBack)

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
                    IconButton(onClick = handleBack) {
                        Icon(
                            imageVector = if (stepConfirm) QingIcons.Back else QingIcons.Close,
                            contentDescription = stringResource(
                                if (stepConfirm) R.string.viewer_back else R.string.action_cancel,
                            ),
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
                    AnimatedContent(
                        targetState = stepConfirm,
                        transitionSpec = {
                            if (targetState) {
                                (slideInHorizontally(QingMotionTokens.spatialNoBouncy()) { it / 4 } +
                                    fadeIn(QingMotionTokens.effectsFast())) togetherWith
                                    (slideOutHorizontally(QingMotionTokens.spatialNoBouncy()) { -it / 4 } +
                                        fadeOut(QingMotionTokens.effectsFast()))
                            } else {
                                (slideInHorizontally(QingMotionTokens.spatialNoBouncy()) { -it / 4 } +
                                    fadeIn(QingMotionTokens.effectsFast())) togetherWith
                                    (slideOutHorizontally(QingMotionTokens.spatialNoBouncy()) { it / 4 } +
                                        fadeOut(QingMotionTokens.effectsFast()))
                            }
                        },
                        label = "pin_setup_step",
                    ) { confirming ->
                        val activePin = if (confirming) confirmPin else firstPin
                        PinKeypadPanel(
                            title = stringResource(
                                when {
                                    confirming -> R.string.security_pin_confirm_title
                                    isChangingExisting -> R.string.security_pin_change_title
                                    else -> R.string.security_pin_create_title
                                },
                            ),
                            subtitle = stringResource(
                                if (confirming) R.string.security_pin_confirm_desc else R.string.security_pin_rules_desc,
                            ),
                            pin = activePin,
                            errorMessage = errorRes?.let { stringResource(it) },
                            showBiometricButton = false,
                            badgeIcon = if (confirming) QingIcons.Verified else QingIcons.Key,
                            badgeShape = if (confirming) {
                                QingExpressiveShapes.cloverEmblem()
                            } else {
                                QingExpressiveShapes.sunnyBadge()
                            },
                            slotCount = if (confirming) firstPin.length else PinCredentialHelper.MAX_PIN_LENGTH,
                            maxPinLength = if (confirming) firstPin.length else PinCredentialHelper.MAX_PIN_LENGTH,
                            actionLabel = stringResource(
                                if (confirming) R.string.action_confirm else R.string.security_pin_next,
                            ),
                            isActionEnabled = if (confirming) {
                                confirmPin.length == firstPin.length
                            } else {
                                PinCredentialHelper.isValidPinFormat(firstPin)
                            },
                            stepIndicatorText = if (confirming) "2 / 2" else "1 / 2",
                            bottomStartIcon = if (activePin.isNotEmpty()) QingIcons.Close else null,
                            bottomStartDescription = stringResource(R.string.action_clear),
                            onBottomStartClick = {
                                errorRes = null
                                if (confirming) confirmPin = "" else firstPin = ""
                            },
                            onPinChange = { next ->
                                errorRes = null
                                if (confirming) confirmPin = next else firstPin = next
                            },
                            onSubmitPin = {
                                if (!confirming) {
                                    if (!PinCredentialHelper.isValidPinFormat(firstPin)) {
                                        errorRes = R.string.security_pin_error_length
                                    } else {
                                        stepConfirm = true
                                        confirmPin = ""
                                        errorRes = null
                                    }
                                } else if (confirmPin != firstPin) {
                                    errorRes = R.string.security_pin_error_mismatch
                                    confirmPin = ""
                                } else {
                                    onPinConfirmed(firstPin)
                                }
                            },
                            onBiometricClick = {},
                        )
                    }
                }
            }
        }
    }
}
