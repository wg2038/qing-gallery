package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.PrivacySettings

@Composable
fun PrivacySecuritySettingsCard(
    privacy: PrivacySettings,
    canUseBiometric: Boolean,
    onAppLockToggle: (Boolean) -> Unit,
    onBiometricToggle: (Boolean) -> Unit,
    onTimeoutSelected: (AppLockTimeout) -> Unit,
    onBlockScreenshotsToggle: (Boolean) -> Unit,
    onSetupOrChangePinClick: () -> Unit,
    onOpenLockedVaultClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsSwitchRow(
                icon = QingIcons.Lock,
                title = stringResource(R.string.settings_app_lock),
                checked = privacy.appLockEnabled,
                onCheckedChange = onAppLockToggle,
            )

            if (canUseBiometric) {
                SettingsSwitchRow(
                    icon = QingIcons.Fingerprint,
                    title = stringResource(R.string.settings_biometric_unlock),
                    checked = privacy.biometricEnabled,
                    onCheckedChange = onBiometricToggle,
                )
            }

            if (privacy.appLockEnabled) {
                Text(
                    text = stringResource(R.string.settings_app_lock_timeout),
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val timeouts = listOf(
                    AppLockTimeout.IMMEDIATE to R.string.timeout_immediate,
                    AppLockTimeout.SECONDS_20 to R.string.timeout_20s,
                    AppLockTimeout.MINUTE_1 to R.string.timeout_1m,
                    AppLockTimeout.MINUTES_5 to R.string.timeout_5m,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(timeouts) { (timeout, labelRes) ->
                        FilterChip(
                            selected = privacy.appLockTimeout == timeout,
                            onClick = { onTimeoutSelected(timeout) },
                            label = {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelMedium.emphasized(),
                                )
                            },
                            shape = QingShapeTokens.Pill,
                        )
                    }
                }
            }

            SettingsSwitchRow(
                icon = QingIcons.Shield,
                title = stringResource(R.string.settings_block_screenshots),
                checked = privacy.blockScreenshots,
                onCheckedChange = onBlockScreenshotsToggle,
            )

            SettingsActionRow(
                icon = QingIcons.Key,
                title = stringResource(
                    if (privacy.hasPin) R.string.settings_change_pin else R.string.settings_set_pin,
                ),
                subtitle = stringResource(
                    if (privacy.hasPin) R.string.settings_pin_configured else R.string.settings_pin_not_set,
                ),
                onClick = onSetupOrChangePinClick,
            )

            SettingsActionRow(
                icon = QingIcons.Encrypted,
                title = stringResource(R.string.vault_title),
                subtitle = stringResource(R.string.vault_entry_desc),
                onClick = onOpenLockedVaultClick,
            )
        }
    }
}
