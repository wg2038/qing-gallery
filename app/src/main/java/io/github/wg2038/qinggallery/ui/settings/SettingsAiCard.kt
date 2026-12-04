package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings

@Composable
fun SettingsLocalAiCard(
    settings: UserGallerySettings,
    onAiEnabledToggle: (Boolean) -> Unit,
    onAiChargingToggle: (Boolean) -> Unit,
    onOpenPeopleClick: () -> Unit,
    onReindexAiClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSwitchRow(
                icon = QingIcons.Sparkle,
                title = stringResource(R.string.settings_local_ai_toggle),
                checked = settings.localAiIndexingEnabled,
                onCheckedChange = onAiEnabledToggle,
            )
            if (settings.localAiIndexingEnabled) {
                SettingsSwitchRow(
                    icon = QingIcons.Speed,
                    title = stringResource(R.string.settings_local_ai_charging),
                    checked = settings.aiRequireCharging,
                    onCheckedChange = onAiChargingToggle,
                )
            }
            SettingsActionRow(
                icon = QingIcons.People,
                title = stringResource(R.string.people_title),
                subtitle = stringResource(R.string.settings_people_entry_desc),
                onClick = onOpenPeopleClick,
            )
            SettingsActionRow(
                icon = QingIcons.Refresh,
                title = stringResource(R.string.settings_ai_reindex),
                subtitle = stringResource(R.string.settings_ai_reindex_desc),
                onClick = onReindexAiClick,
            )
        }
    }
}
