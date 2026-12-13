@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.security

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingPredictiveBackCard
import io.github.wg2038.qinggallery.core.designsystem.component.rememberQingPredictiveBackState
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper
import kotlinx.coroutines.delay

/** Delay after the last digit so the filled dots finish their spring before the step advances. */
private const val PIN_STEP_ADVANCE_DELAY_MS = 120L

/**
 * Full-screen M3E numeric keypad guiding the user through creating a 4-digit privacy PIN.
 *
 * Entry and confirmation share one panel: the second pass swaps the title and clears the dots in
 * place instead of sliding a new page in, and backing out of the confirmation returns to an empty
 * first pass so the two entries can never drift apart.
 */
@Composable
fun PinSetupDialog(
    onPinConfirmed: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDarkTheme = LocalQingIsDarkTheme.current
    var pin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var stepConfirm by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(pin, stepConfirm) {
        if (pin.length != PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH) return@LaunchedEffect
        delay(PIN_STEP_ADVANCE_DELAY_MS)
        if (stepConfirm) {
            if (pin == firstPin) {
                onPinConfirmed(firstPin)
            } else {
                errorRes = R.string.security_pin_error_mismatch
                shakeTrigger++
                pin = ""
            }
        } else {
            firstPin = pin
            stepConfirm = true
            pin = ""
        }
    }

    val handleBack: () -> Unit = {
        if (stepConfirm) {
            // Restart the pair from scratch: keeping a half-confirmed first PIN around would leave
            // the two entries out of sync.
            stepConfirm = false
            firstPin = ""
            pin = ""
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
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        if (!dialogView.isInEditMode) {
            SideEffect {
                val window = dialogWindow ?: return@SideEffect
                // PIN entry must never reach screenshots or the Recents snapshot.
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

        BackHandler(enabled = stepConfirm, onBack = handleBack)
        val backState = rememberQingPredictiveBackState(
            enabled = !stepConfirm,
            onBackCompleted = onDismiss,
        )

        val density = LocalDensity.current
        val verticalSystemInsetsPx = with(WindowInsets.systemBars) {
            getTop(density).toFloat() + getBottom(density).toFloat()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (backState.progress > 0f) {
                        drawRect(Color.Black.copy(alpha = backState.backdropAlpha(baseAlpha = 0.28f)))
                    }
                },
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .qingPredictiveBackCard(
                        state = backState,
                        verticalSystemInsetsPx = verticalSystemInsetsPx,
                    ),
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
                    PinKeypadPanel(
                        title = stringResource(
                            if (stepConfirm) {
                                R.string.security_pin_confirm_title
                            } else {
                                R.string.security_pin_create_title
                            },
                        ),
                        subtitle = null,
                        pin = pin,
                        errorMessage = errorRes?.let { stringResource(it) },
                        showBiometricButton = false,
                        badgeIcon = if (stepConfirm) QingIcons.Verified else QingIcons.Key,
                        badgeShape = if (stepConfirm) {
                            MaterialShapes.Clover4Leaf.toShape()
                        } else {
                            MaterialShapes.Sunny.toShape()
                        },
                        slotCount = PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH,
                        maxPinLength = PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH,
                        showActionButton = false,
                        shakeTrigger = shakeTrigger,
                        bottomStartIcon = if (pin.isNotEmpty()) QingIcons.Close else null,
                        bottomStartDescription = stringResource(R.string.action_clear),
                        onBottomStartClick = {
                            errorRes = null
                            pin = ""
                        },
                        onPinChange = { next ->
                            errorRes = null
                            pin = next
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
