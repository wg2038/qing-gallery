package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings

@Composable
internal fun SettingsLibraryAndAiGroup(
    settings: UserGallerySettings,
    hiddenFolderCount: Int,
    isRescanning: Boolean,
    onAiEnabledToggle: (Boolean) -> Unit,
    onAiChargingToggle: (Boolean) -> Unit,
    onOpenPeopleClick: () -> Unit,
    onReindexAiClick: () -> Unit,
    onOpenHiddenClick: () -> Unit,
    onRescanMediaClick: () -> Unit,
) {
    SettingsSegmentedGroup {
        item { shape ->
            SettingsSwitchCard(
                shape = shape,
                icon = QingIcons.Sparkle,
                title = stringResource(R.string.settings_local_ai_toggle),
                subtitle = stringResource(R.string.settings_local_ai_subtitle),
                checked = settings.localAiIndexingEnabled,
                onCheckedChange = onAiEnabledToggle,
            )
        }

        if (settings.localAiIndexingEnabled) {
            item { shape ->
                SettingsSwitchCard(
                    shape = shape,
                    icon = QingIcons.Speed,
                    title = stringResource(R.string.settings_local_ai_charging),
                    checked = settings.aiRequireCharging,
                    onCheckedChange = onAiChargingToggle,
                )
            }
        }

        item { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.People,
                title = stringResource(R.string.people_title),
                subtitle = stringResource(R.string.settings_people_entry_desc),
                onClick = onOpenPeopleClick,
            )
        }

        item { shape ->
            SettingsButtonActionCard(
                shape = shape,
                icon = QingIcons.ScanText,
                title = stringResource(R.string.settings_ai_reindex),
                subtitle = stringResource(R.string.settings_ai_reindex_desc),
                buttonText = stringResource(R.string.settings_ai_scan_action),
                buttonIcon = QingIcons.AutoFix,
                onButtonClick = onReindexAiClick,
            )
        }

        item { shape ->
            SettingsActionCard(
                shape = shape,
                icon = QingIcons.VisibilityOff,
                title = stringResource(R.string.settings_manage_hidden),
                subtitle = stringResource(R.string.settings_manage_hidden_desc, hiddenFolderCount),
                onClick = onOpenHiddenClick,
            )
        }

        item { shape ->
            SettingsButtonActionCard(
                shape = shape,
                icon = QingIcons.Refresh,
                title = stringResource(R.string.settings_rescan_media),
                subtitle = stringResource(R.string.settings_rescan_desc),
                buttonText = stringResource(R.string.settings_rescan_action),
                buttonIcon = QingIcons.Refresh,
                onButtonClick = onRescanMediaClick,
                isLoading = isRescanning,
            )
        }
    }
}
