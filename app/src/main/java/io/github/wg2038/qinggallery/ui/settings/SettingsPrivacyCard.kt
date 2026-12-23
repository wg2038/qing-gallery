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

@Composable
internal fun SettingsPrivacyAndLibraryGroup(
    privacy: PrivacySettings,
    canUseBiometric: Boolean,
    stripExifOnShare: Boolean,
    onStripExifOnShareChanged: (Boolean) -> Unit,
    onAppLockToggle: (Boolean) -> Unit,
    onBiometricToggle: (Boolean) -> Unit,
    onTimeoutSelected: (AppLockTimeout) -> Unit,
    onManageHiddenClick: () -> Unit,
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

        item(key = "library_hidden_folders") { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.VisibilityOff,
                title = stringResource(R.string.settings_manage_hidden),
                subtitle = null,
                onClick = onManageHiddenClick,
            )
        }

    }
}
