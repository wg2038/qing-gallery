package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsAppearanceCard(
    theme: QingThemeConfig,
    onDynamicColorChanged: (Boolean) -> Unit,
    onThemeModeChanged: (QingThemeMode) -> Unit,
    onAmoledChanged: (Boolean) -> Unit,
    onUseSystemFontChanged: (Boolean) -> Unit,
    onPaletteSelected: (QingSeedPalette) -> Unit,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsSwitchRow(
                icon = QingIcons.Sparkle,
                title = stringResource(R.string.theme_dynamic_color),
                checked = theme.useDynamicColor,
                onCheckedChange = onDynamicColorChanged,
            )

            val modeOptions = listOf(
                QingThemeMode.SYSTEM to R.string.theme_mode_system,
                QingThemeMode.LIGHT to R.string.theme_mode_light,
                QingThemeMode.DARK to R.string.theme_mode_dark,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modeOptions.forEachIndexed { idx, (mode, labelRes) ->
                    SegmentedButton(
                        selected = theme.themeMode == mode,
                        onClick = { onThemeModeChanged(mode) },
                        shape = SegmentedButtonDefaults.itemShape(idx, modeOptions.size),
                    ) {
                        Text(stringResource(labelRes), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            SettingsSwitchRow(
                icon = QingIcons.Amoled,
                title = stringResource(R.string.theme_amoled_black),
                checked = theme.amoledPureBlack,
                onCheckedChange = onAmoledChanged,
            )

            SettingsSwitchRow(
                icon = QingIcons.FontText,
                title = stringResource(R.string.theme_use_system_font),
                checked = theme.useSystemFont,
                onCheckedChange = onUseSystemFontChanged,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QingSeedPalette.entries.forEach { palette ->
                    val selected = !theme.useDynamicColor && theme.palette == palette
                    SettingsPaletteChip(
                        palette = palette,
                        selected = selected,
                        onClick = { onPaletteSelected(palette) },
                    )
                }
            }
        }
    }
}
