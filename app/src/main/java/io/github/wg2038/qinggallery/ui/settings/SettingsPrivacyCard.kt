package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.PrivacySettings

@Composable
internal fun SettingsPrivacyGroup(
    privacy: PrivacySettings,
    canUseBiometric: Boolean,
    canManageMedia: Boolean,
    onManageMediaClick: () -> Unit,
    onAppLockToggle: (Boolean) -> Unit,
    onBiometricToggle: (Boolean) -> Unit,
    onTimeoutSelected: (AppLockTimeout) -> Unit,
    onSetupOrChangePinClick: () -> Unit,
    onOpenLockedVaultClick: () -> Unit,
) {
    val timeoutLabels = mapOf(
        AppLockTimeout.IMMEDIATE to R.string.timeout_immediate,
        AppLockTimeout.SECONDS_20 to R.string.timeout_20s,
        AppLockTimeout.MINUTE_1 to R.string.timeout_1m,
        AppLockTimeout.MINUTES_5 to R.string.timeout_5m,
    )

    SettingsSegmentedGroup {
        item { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.Verified,
                title = stringResource(R.string.settings_manage_media_title),
                subtitle = stringResource(R.string.settings_manage_media_desc),
                trailing = {
                    QingExpressivePill(
                        text = stringResource(
                            if (canManageMedia) R.string.settings_manage_media_on
                            else R.string.settings_manage_media_off,
                        ),
                        containerColor = if (canManageMedia) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = if (canManageMedia) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                onClick = onManageMediaClick,
            )
        }

        item { shape ->
            SettingsSwitchCard(
                shape = shape,
                icon = QingIcons.Lock,
                title = stringResource(R.string.settings_app_lock),
                checked = privacy.appLockEnabled,
                onCheckedChange = onAppLockToggle,
            )
        }

        if (canUseBiometric) {
            item { shape ->
                SettingsSwitchCard(
                    shape = shape,
                    icon = QingIcons.Fingerprint,
                    title = stringResource(R.string.settings_biometric_unlock),
                    checked = privacy.biometricEnabled,
                    onCheckedChange = onBiometricToggle,
                )
            }
        }

        if (privacy.appLockEnabled) {
            item { shape ->
                SettingsChoiceCard(
                    shape = shape,
                    icon = QingIcons.History,
                    title = stringResource(R.string.settings_app_lock_timeout),
                    options = AppLockTimeout.entries,
                    selectedOption = privacy.appLockTimeout,
                    onOptionSelected = onTimeoutSelected,
                    labelOf = { timeout -> stringResource(timeoutLabels.getValue(timeout)) },
                )
            }
        }

        item { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.Key,
                title = stringResource(
                    if (privacy.hasPin) R.string.settings_change_pin else R.string.settings_set_pin,
                ),
                subtitle = stringResource(
                    if (privacy.hasPin) R.string.settings_pin_configured else R.string.settings_pin_not_set,
                ),
                onClick = onSetupOrChangePinClick,
            )
        }

        item { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.Encrypted,
                title = stringResource(R.string.vault_title),
                subtitle = stringResource(R.string.vault_entry_desc),
                onClick = onOpenLockedVaultClick,
            )
        }
    }
}
