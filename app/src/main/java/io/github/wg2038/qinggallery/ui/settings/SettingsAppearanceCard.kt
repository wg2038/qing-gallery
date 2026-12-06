package io.github.wg2038.qinggallery.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import java.util.Locale

enum class QingAppLanguage(
    val languageTag: String,
    @param:StringRes val labelRes: Int,
) {
    SIMPLIFIED_CHINESE("zh-CN", R.string.language_zh_cn),
    TRADITIONAL_CHINESE("zh-Hant-TW", R.string.language_zh_tw),
    ENGLISH("en", R.string.language_en),
    ;

    companion object {
        fun fromLanguageTag(rawTag: String?): QingAppLanguage {
            val tag = rawTag?.trim()?.replace('_', '-')?.lowercase().orEmpty()
            if (tag.isEmpty()) return ENGLISH
            return when {
                tag.contains("hant") ||
                    tag == "zh-tw" || tag.startsWith("zh-tw-") ||
                    tag == "zh-hk" || tag.startsWith("zh-hk-") ||
                    tag == "zh-mo" || tag.startsWith("zh-mo-") -> TRADITIONAL_CHINESE
                tag == "zh" || tag.startsWith("zh-") -> SIMPLIFIED_CHINESE
                else -> ENGLISH
            }
        }

        /**
         * Resolves the user's persisted per-app locale when explicitly chosen; otherwise maps the
         * current system locale to Simplified Chinese, Traditional Chinese, or English fallback.
         */
        fun current(context: Context): QingAppLanguage {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            val appLocales = localeManager?.applicationLocales
            if (appLocales != null && !appLocales.isEmpty) {
                return fromLanguageTag(appLocales.get(0)?.toLanguageTag())
            }
            val locales = context.resources.configuration.locales
            val systemLocale = if (!locales.isEmpty) locales.get(0) else Locale.getDefault()
            return fromLanguageTag(systemLocale?.toLanguageTag())
        }

        fun apply(context: Context, language: QingAppLanguage) {
            val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
            localeManager.applicationLocales = LocaleList.forLanguageTags(language.languageTag)
        }
    }
}

private val ThemeModeLabels = mapOf(
    QingThemeMode.SYSTEM to R.string.theme_mode_system,
    QingThemeMode.LIGHT to R.string.theme_mode_light,
    QingThemeMode.DARK to R.string.theme_mode_dark,
)

private const val APPEARANCE_GROUP_COUNT = 6

internal fun LazyListScope.settingsAppearanceGroupItems(
    theme: QingThemeConfig,
    selectedLanguage: QingAppLanguage,
    onDynamicColorChanged: (Boolean) -> Unit,
    onThemeModeChanged: (QingThemeMode) -> Unit,
    onPaletteSelected: (QingSeedPalette) -> Unit,
    onAmoledChanged: (Boolean) -> Unit,
    onUseSystemFontChanged: (Boolean) -> Unit,
    onLanguageSelected: (QingAppLanguage) -> Unit,
) {
    item(key = "appearance_dynamic_color", contentType = "settings_switch") {
        SettingsSwitchCard(
            shape = segmentedItemShape(resolveSegmentedPosition(0, APPEARANCE_GROUP_COUNT)),
            icon = QingIcons.Sparkle,
            title = stringResource(R.string.theme_dynamic_color),
            checked = theme.useDynamicColor,
            onCheckedChange = onDynamicColorChanged,
        )
    }

    item(key = "appearance_theme_mode", contentType = "settings_choice") {
        SettingsChoiceCard(
            shape = segmentedItemShape(resolveSegmentedPosition(1, APPEARANCE_GROUP_COUNT)),
            icon = QingIcons.ThemeAuto,
            title = stringResource(R.string.settings_theme_mode),
            options = QingThemeMode.entries,
            selectedOption = theme.themeMode,
            onOptionSelected = onThemeModeChanged,
            labelOf = { mode -> stringResource(ThemeModeLabels.getValue(mode)) },
        )
    }

    item(key = "appearance_palette", contentType = "settings_palette") {
        val initialSwatchIndex = remember {
            if (!theme.useDynamicColor) {
                QingSeedPalette.entries.indexOf(theme.palette).takeIf { it > 3 } ?: 0
            } else {
                0
            }
        }
        val swatchListState = rememberLazyListState(initialFirstVisibleItemIndex = initialSwatchIndex)
        SettingsSegmentedCard(
            shape = segmentedItemShape(resolveSegmentedPosition(2, APPEARANCE_GROUP_COUNT)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsItemHeader(
                    icon = QingIcons.Palette,
                    title = stringResource(R.string.settings_palette_theme),
                    modifier = Modifier.padding(horizontal = SettingsItemHorizontalPadding),
                )
                LazyRow(
                    state = swatchListState,
                    contentPadding = PaddingValues(horizontal = SettingsItemHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        items = QingSeedPalette.entries,
                        key = { it.name },
                    ) { palette ->
                        val selected = !theme.useDynamicColor && theme.palette == palette
                        SettingsPaletteSwatch(
                            palette = palette,
                            selected = selected,
                            onClick = { onPaletteSelected(palette) },
                        )
                    }
                }
            }
        }
    }

    item(key = "appearance_amoled", contentType = "settings_switch") {
        SettingsSwitchCard(
            shape = segmentedItemShape(resolveSegmentedPosition(3, APPEARANCE_GROUP_COUNT)),
            icon = QingIcons.Amoled,
            title = stringResource(R.string.theme_amoled_black),
            checked = theme.amoledPureBlack,
            onCheckedChange = onAmoledChanged,
        )
    }

    item(key = "appearance_system_font", contentType = "settings_switch") {
        SettingsSwitchCard(
            shape = segmentedItemShape(resolveSegmentedPosition(4, APPEARANCE_GROUP_COUNT)),
            icon = QingIcons.FontText,
            title = stringResource(R.string.theme_use_system_font),
            checked = theme.useSystemFont,
            onCheckedChange = onUseSystemFontChanged,
        )
    }

    item(key = "appearance_language", contentType = "settings_choice") {
        SettingsChoiceCard(
            shape = segmentedItemShape(resolveSegmentedPosition(5, APPEARANCE_GROUP_COUNT)),
            icon = QingIcons.Globe,
            title = stringResource(R.string.settings_language),
            options = QingAppLanguage.entries,
            selectedOption = selectedLanguage,
            onOptionSelected = onLanguageSelected,
            labelOf = { language -> stringResource(language.labelRes) },
        )
    }
}
