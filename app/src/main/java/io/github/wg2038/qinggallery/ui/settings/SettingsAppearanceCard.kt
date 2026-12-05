package io.github.wg2038.qinggallery.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized

enum class QingAppLanguage(
    val languageTag: String,
    @param:StringRes val labelRes: Int,
) {
    SYSTEM("", R.string.language_system),
    SIMPLIFIED_CHINESE("zh-CN", R.string.language_zh_cn),
    TRADITIONAL_CHINESE("zh-Hant-TW", R.string.language_zh_tw),
    ENGLISH("en", R.string.language_en),
    ;

    companion object {
        fun fromLanguageTag(rawTag: String?): QingAppLanguage {
            val tag = rawTag?.trim()?.lowercase().orEmpty()
            if (tag.isEmpty()) return SYSTEM
            return when {
                tag.startsWith("en") -> ENGLISH
                tag.contains("hant") || tag.contains("-tw") || tag.contains("-hk") || tag.contains("-mo") ->
                    TRADITIONAL_CHINESE
                tag.startsWith("zh") -> SIMPLIFIED_CHINESE
                else -> SYSTEM
            }
        }

        fun current(context: Context): QingAppLanguage {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            val appLocales = localeManager?.applicationLocales
            if (appLocales == null || appLocales.isEmpty) return SYSTEM
            return fromLanguageTag(appLocales.get(0)?.toLanguageTag())
        }

        fun apply(context: Context, language: QingAppLanguage) {
            val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
            localeManager.applicationLocales = if (language.languageTag.isEmpty()) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(language.languageTag)
            }
        }
    }
}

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsLanguageCard(
    selectedLanguage: QingAppLanguage,
    onLanguageSelected: (QingAppLanguage) -> Unit,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = QingIcons.Globe,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.settings_language),
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QingAppLanguage.entries.forEach { language ->
                    FilterChip(
                        selected = selectedLanguage == language,
                        onClick = { onLanguageSelected(language) },
                        label = {
                            Text(
                                text = stringResource(language.labelRes),
                                style = MaterialTheme.typography.labelMedium.emphasized(),
                            )
                        },
                        shape = QingShapeTokens.Pill,
                    )
                }
            }
        }
    }
}
