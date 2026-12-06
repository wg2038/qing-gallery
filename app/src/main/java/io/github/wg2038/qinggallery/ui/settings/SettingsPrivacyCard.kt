package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.PrivacySettings

private val TimeoutLabels = mapOf(
    AppLockTimeout.IMMEDIATE to R.string.timeout_immediate,
    AppLockTimeout.SECONDS_20 to R.string.timeout_20s,
    AppLockTimeout.MINUTE_1 to R.string.timeout_1m,
    AppLockTimeout.MINUTES_5 to R.string.timeout_5m,
)

private val RetentionLabels = mapOf(
    15 to R.string.trash_retention_15d,
    30 to R.string.trash_retention_30d,
    60 to R.string.trash_retention_60d,
)

@Composable
internal fun SettingsPrivacyAndLibraryGroup(
    privacy: PrivacySettings,
    canUseBiometric: Boolean,
    stripExifOnShare: Boolean,
    hiddenFoldersCount: Int,
    trashRetentionDays: Int,
    onStripExifOnShareChanged: (Boolean) -> Unit,
    onAppLockToggle: (Boolean) -> Unit,
    onBiometricToggle: (Boolean) -> Unit,
    onTimeoutSelected: (AppLockTimeout) -> Unit,
    onSetupOrChangePinClick: () -> Unit,
    onOpenLockedVaultClick: () -> Unit,
    onManageHiddenClick: () -> Unit,
    onTrashRetentionSelected: (Int) -> Unit,
) {
    val showBiometricUnlock = canUseBiometric && (privacy.appLockEnabled || privacy.hasPin)

    SettingsSegmentedGroup {
        item(key = "privacy_strip_exif") { shape ->
            SettingsSwitchCard(
                shape = shape,
                icon = QingIcons.Shield,
                title = stringResource(R.string.settings_strip_exif_share),
                checked = stripExifOnShare,
                onCheckedChange = onStripExifOnShareChanged,
            )
        }

        item(key = "privacy_app_lock") { shape ->
            SettingsSwitchCard(
                shape = shape,
                icon = QingIcons.Lock,
                title = stringResource(R.string.settings_app_lock),
                checked = privacy.appLockEnabled,
                onCheckedChange = onAppLockToggle,
            )
        }

        item(key = "privacy_biometric", visible = showBiometricUnlock) { shape ->
            SettingsSwitchCard(
                shape = shape,
                icon = QingIcons.Fingerprint,
                title = stringResource(R.string.settings_biometric_unlock),
                checked = privacy.biometricEnabled,
                onCheckedChange = onBiometricToggle,
            )
        }

        item(key = "privacy_lock_timeout", visible = privacy.appLockEnabled) { shape ->
            SettingsChoiceCard(
                shape = shape,
                icon = QingIcons.History,
                title = stringResource(R.string.settings_app_lock_timeout),
                options = AppLockTimeout.entries,
                selectedOption = privacy.appLockTimeout,
                onOptionSelected = onTimeoutSelected,
                labelOf = { timeout -> stringResource(TimeoutLabels.getValue(timeout)) },
            )
        }

        item(key = "privacy_pin") { shape ->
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

        item(key = "privacy_vault") { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.Encrypted,
                title = stringResource(R.string.vault_title),
                subtitle = stringResource(R.string.vault_entry_desc),
                onClick = onOpenLockedVaultClick,
            )
        }

        item(key = "library_hidden_folders") { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.VisibilityOff,
                title = stringResource(R.string.settings_manage_hidden),
                subtitle = stringResource(R.string.settings_manage_hidden_desc, hiddenFoldersCount),
                onClick = onManageHiddenClick,
            )
        }

        item(key = "library_trash_retention") { shape ->
            SettingsChoiceCard(
                shape = shape,
                icon = QingIcons.Restore,
                title = stringResource(R.string.settings_trash_retention),
                options = listOf(15, 30, 60),
                selectedOption = normalizeTrashRetentionOption(trashRetentionDays),
                onOptionSelected = onTrashRetentionSelected,
                labelOf = { days -> stringResource(RetentionLabels.getValue(days)) },
            )
        }
    }
}
