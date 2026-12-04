package io.github.wg2038.qinggallery.ui.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper

/**
 * Dialog guiding the user through configuring or updating a 4-to-6-digit privacy PIN.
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    when {
                        stepConfirm -> R.string.security_pin_confirm_title
                        isChangingExisting -> R.string.security_pin_change_title
                        else -> R.string.security_pin_create_title
                    },
                ),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(
                        if (stepConfirm) R.string.security_pin_confirm_desc else R.string.security_pin_rules_desc,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = if (stepConfirm) confirmPin else firstPin,
                    onValueChange = { raw ->
                        val filtered = raw.filter { it.isDigit() }
                            .take(PinCredentialHelper.MAX_PIN_LENGTH)
                        errorRes = null
                        if (stepConfirm) confirmPin = filtered else firstPin = filtered
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    label = { Text(stringResource(R.string.security_pin_field_label)) },
                    isError = errorRes != null,
                    supportingText = errorRes?.let { res ->
                        { Text(stringResource(res), color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            val activePin = if (stepConfirm) confirmPin else firstPin
            Button(
                onClick = {
                    if (!PinCredentialHelper.isValidPinFormat(activePin)) {
                        errorRes = R.string.security_pin_error_length
                        return@Button
                    }
                    if (!stepConfirm) {
                        stepConfirm = true
                        confirmPin = ""
                    } else if (confirmPin != firstPin) {
                        errorRes = R.string.security_pin_error_mismatch
                        confirmPin = ""
                    } else {
                        onPinConfirmed(firstPin)
                    }
                },
                enabled = activePin.length >= PinCredentialHelper.MIN_PIN_LENGTH,
                shape = QingShapeTokens.Pill,
            ) {
                Text(
                    stringResource(
                        if (stepConfirm) R.string.action_confirm else R.string.security_pin_next,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (stepConfirm) {
                        stepConfirm = false
                        confirmPin = ""
                        errorRes = null
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text(
                    stringResource(
                        if (stepConfirm) R.string.viewer_back else R.string.action_cancel,
                    ),
                )
            }
        },
    )
}
