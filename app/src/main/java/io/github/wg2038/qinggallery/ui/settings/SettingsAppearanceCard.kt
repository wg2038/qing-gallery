package io.github.wg2038.qinggallery.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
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
            return fromConfiguration(context)
        }

        /**
         * Cheap configuration-only mapping with no locale-manager IPC, used for the first frame
         * while [current] is resolved on a background dispatcher.
         */
        fun fromConfiguration(context: Context): QingAppLanguage {
            val locales = context.resources.configuration.locales
            val systemLocale = if (!locales.isEmpty) locales.get(0) else Locale.getDefault()
            return fromLanguageTag(systemLocale?.toLanguageTag())
        }

        fun apply(context: Context, language: QingAppLanguage) {
            val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
            localeManager.applicationLocales = LocaleList.forLanguageTags(language.languageTag)
            // Place names come from the system geocoder in the app language, so switching it has
            // to re-resolve them instead of leaving a mix of both behind.
            ReverseGeocodeWorker.enqueueIncremental(context, resetMissingGps = true)
        }
    }
}

private val ThemeModeLabels = mapOf(
    QingThemeMode.SYSTEM to R.string.theme_mode_system,
    QingThemeMode.LIGHT to R.string.theme_mode_light,
    QingThemeMode.DARK to R.string.theme_mode_dark,
)

internal val AppearanceGroupKeys = listOf(
    "appearance_dynamic_color",
    "appearance_theme_mode",
    "appearance_palette",
    "appearance_amoled",
    "appearance_system_font",
    "appearance_language",
)

internal fun appearanceGroupKeys(showAmoled: Boolean): List<String> =
    if (showAmoled) AppearanceGroupKeys else AppearanceGroupKeys.filterNot { it == "appearance_amoled" }

internal fun appearancePosition(key: String, keys: List<String> = AppearanceGroupKeys): Int = keys.indexOf(key)

internal fun LazyListScope.settingsAppearanceGroupItems(
    theme: QingThemeConfig,
    selectedLanguage: QingAppLanguage,
    onDynamicColorChanged: (Boolean) -> Unit,
    onThemeModeChanged: (QingThemeMode) -> Unit,
    onPaletteSelected: (QingSeedPalette) -> Unit,
    onAmoledChanged: (Boolean) -> Unit,
    onUseSystemFontChanged: (Boolean) -> Unit,
    onLanguageSelected: (QingAppLanguage) -> Unit,
    showAmoledOption: Boolean = theme.themeMode != QingThemeMode.LIGHT,
) {
    val visibleKeys = appearanceGroupKeys(showAmoled = showAmoledOption)

    item(key = "appearance_dynamic_color", contentType = "settings_switch") {
        SettingsSwitchCard(
            shape = segmentedItemShape(resolveSegmentedPosition(appearancePosition("appearance_dynamic_color", visibleKeys), visibleKeys.size)),
            icon = QingIcons.Sparkle,
            title = stringResource(R.string.theme_dynamic_color),
            checked = theme.useDynamicColor,
            onCheckedChange = onDynamicColorChanged,
            modifier = Modifier.animateItem(),
        )
    }

    item(key = "appearance_theme_mode", contentType = "settings_choice") {
        SettingsChoiceCard(
            shape = segmentedItemShape(resolveSegmentedPosition(appearancePosition("appearance_theme_mode", visibleKeys), visibleKeys.size)),
            icon = QingIcons.ThemeAuto,
            title = stringResource(R.string.settings_theme_mode),
            options = QingThemeMode.entries,
            selectedOption = theme.themeMode,
            onOptionSelected = onThemeModeChanged,
            labelOf = { mode -> stringResource(ThemeModeLabels.getValue(mode)) },
            modifier = Modifier.animateItem(),
        )
    }

    item(key = "appearance_palette", contentType = "settings_palette") {
        SettingsSegmentedCard(
            shape = segmentedItemShape(resolveSegmentedPosition(appearancePosition("appearance_palette", visibleKeys), visibleKeys.size)),
            modifier = Modifier.animateItem(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = M3eListCompoundMinHeight)
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsItemHeader(
                    icon = QingIcons.Palette,
                    title = stringResource(R.string.settings_palette_theme),
                    modifier = Modifier.padding(horizontal = SettingsItemHorizontalPadding),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SettingsItemHorizontalPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QingSeedPalette.entries.forEach { palette ->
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

    if (showAmoledOption) {
        item(key = "appearance_amoled", contentType = "settings_switch") {
            SettingsSwitchCard(
                shape = segmentedItemShape(resolveSegmentedPosition(appearancePosition("appearance_amoled", visibleKeys), visibleKeys.size)),
                icon = QingIcons.Amoled,
                title = stringResource(R.string.theme_amoled_black),
                checked = theme.amoledPureBlack,
                onCheckedChange = onAmoledChanged,
                modifier = Modifier.animateItem(),
            )
        }
    }

    item(key = "appearance_system_font", contentType = "settings_switch") {
        SettingsSwitchCard(
            shape = segmentedItemShape(resolveSegmentedPosition(appearancePosition("appearance_system_font", visibleKeys), visibleKeys.size)),
            icon = QingIcons.FontText,
            title = stringResource(R.string.theme_use_system_font),
            checked = theme.useSystemFont,
            onCheckedChange = onUseSystemFontChanged,
            modifier = Modifier.animateItem(),
        )
    }

    item(key = "appearance_language", contentType = "settings_choice") {
        SettingsChoiceCard(
            shape = segmentedItemShape(resolveSegmentedPosition(appearancePosition("appearance_language", visibleKeys), visibleKeys.size)),
            icon = QingIcons.Globe,
            title = stringResource(R.string.settings_language),
            options = QingAppLanguage.entries,
            selectedOption = selectedLanguage,
            onOptionSelected = onLanguageSelected,
            labelOf = { language -> stringResource(language.labelRes) },
            modifier = Modifier.animateItem(),
        )
    }
}
