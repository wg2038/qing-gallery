package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Material 3 Expressive mixed EN/ZH typography scale backed by unified cached variable SIL OFL
 * font families (`GoogleSansFlexFontFamily`) synced across weights `W400..W700` with system/CJK
 * fallbacks, or pure system `sans-serif` when [useSystemFont] is enabled.
 *
 * All weights strictly use discrete standard values (`Normal` 400, `Medium` 500, `SemiBold` 600,
 * `Bold` 700) and `titleLarge` / `titleMedium` / `labelLarge` use `SemiBold` (600) so Chinese
 * headings and button labels carry consistent visual solidity alongside Latin text.
 */
fun buildQingTypography(
    useSystemFont: Boolean,
    @Suppress("UNUSED_PARAMETER") isDark: Boolean = false,
): Typography {
    val primaryFamily = if (useSystemFont) FontFamily.SansSerif else GoogleSansFlexFontFamily

    return Typography(
        displayLarge = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 57.sp,
            lineHeight = 64.sp,
            letterSpacing = (-0.25).sp,
        ),
        displayMedium = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 45.sp,
            lineHeight = 52.sp,
            letterSpacing = (-0.2).sp,
        ),
        displaySmall = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 36.sp,
            lineHeight = 42.sp,
            letterSpacing = (-0.18).sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 31.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.2).sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.15).sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.08).sp,
        ),
        titleLarge = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 21.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.05).sp,
        ),
        titleMedium = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            lineHeight = 23.sp,
            letterSpacing = 0.05.sp,
        ),
        titleSmall = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.08.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.12.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.18.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            letterSpacing = 0.22.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.08.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.25.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = primaryFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.3.sp,
        ),
    )
}

/**
 * Default light typography scale instance for non-themed static fallbacks.
 */
val QingTypography: Typography = buildQingTypography(useSystemFont = false, isDark = false)

/**
 * Specialized expressive text styles backed by unified cached [FontFamily] singletons with
 * explicit discrete [FontWeight]s so Latin and CJK fallbacks stay visually synchronized.
 */
object QingTextStyles {

    private fun googleFamily(useSystemFont: Boolean): FontFamily =
        if (useSystemFont) FontFamily.SansSerif else GoogleSansFlexFontFamily

    fun mainScreenTitleStyle(
        useSystemFont: Boolean,
        @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    ): TextStyle = TextStyle(
        fontFamily = googleFamily(useSystemFont),
        fontWeight = FontWeight.Bold,
        fontSize = 31.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.2).sp,
    )

    fun timelineDateHeaderStyle(
        useSystemFont: Boolean,
        @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    ): TextStyle = TextStyle(
        fontFamily = googleFamily(useSystemFont),
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.05.sp,
    )

    fun cardCategoryTitleStyle(
        useSystemFont: Boolean,
        @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    ): TextStyle = TextStyle(
        fontFamily = googleFamily(useSystemFont),
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    )

    fun navCapsuleLabelStyle(
        useSystemFont: Boolean,
        @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    ): TextStyle = TextStyle(
        fontFamily = googleFamily(useSystemFont),
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
    )

    fun exifTechnicalStyle(useSystemFont: Boolean): TextStyle = TextStyle(
        fontFamily = if (useSystemFont) FontFamily.SansSerif else PlusJakartaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    )

    fun outfitAccentLabelStyle(useSystemFont: Boolean): TextStyle = TextStyle(
        fontFamily = if (useSystemFont) FontFamily.SansSerif else OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    )

    @Composable
    @ReadOnlyComposable
    fun mainScreenTitle(): TextStyle = mainScreenTitleStyle(
        useSystemFont = LocalQingThemeConfig.current.useSystemFont,
        isDark = LocalQingIsDarkTheme.current,
    )

    @Composable
    @ReadOnlyComposable
    fun timelineDateHeader(): TextStyle = timelineDateHeaderStyle(
        useSystemFont = LocalQingThemeConfig.current.useSystemFont,
        isDark = LocalQingIsDarkTheme.current,
    )

    @Composable
    @ReadOnlyComposable
    fun cardCategoryTitle(): TextStyle = cardCategoryTitleStyle(
        useSystemFont = LocalQingThemeConfig.current.useSystemFont,
        isDark = LocalQingIsDarkTheme.current,
    )

    @Composable
    @ReadOnlyComposable
    fun navCapsuleLabel(): TextStyle = navCapsuleLabelStyle(
        useSystemFont = LocalQingThemeConfig.current.useSystemFont,
        isDark = LocalQingIsDarkTheme.current,
    )

    @Composable
    @ReadOnlyComposable
    fun outfitAccentLabel(): TextStyle = outfitAccentLabelStyle(
        useSystemFont = LocalQingThemeConfig.current.useSystemFont,
    )
}

/**
 * Expressive emphasized weight transformation explicitly mapping to discrete [FontWeight.Bold] (700)
 * or [FontWeight.SemiBold] (600) so fallback CJK glyphs never miss weight steps.
 */
fun TextStyle.emphasized(): TextStyle = copy(
    fontWeight = when {
        fontSize >= 28.sp -> FontWeight.Bold
        else -> FontWeight.SemiBold
    },
)

/**
 * Tabular numeral extension for timestamps, counts, durations, and EXIF metrics.
 */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")
