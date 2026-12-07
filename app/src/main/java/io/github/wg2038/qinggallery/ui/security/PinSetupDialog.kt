package io.github.wg2038.qinggallery.ui.security

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper
import kotlinx.coroutines.delay

/**
 * Full-screen M3E numeric keypad flow guiding the user through creating or updating
 * a 4-digit privacy PIN with automatic step advancement and verification.
 */
@Composable
fun PinSetupDialog(
    isChangingExisting: Boolean,
    onPinConfirmed: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDarkTheme = LocalQingIsDarkTheme.current
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var stepConfirm by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(firstPin, stepConfirm) {
        if (!stepConfirm && firstPin.length == PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH) {
            delay(120L)
            stepConfirm = true
            confirmPin = ""
            errorRes = null
        }
    }

    LaunchedEffect(confirmPin, stepConfirm) {
        if (stepConfirm && confirmPin.length == PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH) {
            delay(100L)
            if (confirmPin == firstPin) {
                onPinConfirmed(firstPin)
            } else {
                errorRes = R.string.security_pin_error_mismatch
                shakeTrigger++
                confirmPin = ""
            }
        }
    }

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
        val dialogView = LocalView.current
        if (!dialogView.isInEditMode) {
            SideEffect {
                val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window ?: return@SideEffect
                val insetsController = WindowCompat.getInsetsController(dialogWindow, dialogView)
                insetsController.isAppearanceLightStatusBars = !isDarkTheme
                insetsController.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }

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
                            subtitle = null,
                            pin = activePin,
                            errorMessage = errorRes?.let { stringResource(it) },
                            showBiometricButton = false,
                            badgeIcon = if (confirming) QingIcons.Verified else QingIcons.Key,
                            badgeShape = if (confirming) {
                                QingExpressiveShapes.cloverEmblem()
                            } else {
                                QingExpressiveShapes.sunnyBadge()
                            },
                            slotCount = PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH,
                            maxPinLength = PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH,
                            showActionButton = false,
                            stepIndicatorText = null,
                            shakeTrigger = shakeTrigger,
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
                            onSubmitPin = {},
                            onBiometricClick = {},
                        )
                    }
                }
            }
        }
    }
}
