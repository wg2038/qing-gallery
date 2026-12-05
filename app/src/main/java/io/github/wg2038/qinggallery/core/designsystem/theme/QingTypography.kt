package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Material 3 Expressive mixed EN/ZH typography scale backed by bundled variable SIL OFL fonts
 * (`Google Sans Flex` + `Plus Jakarta Sans`) with `ROND=100`, optical sizing, and dark-mode
 * grade compensation, or pure system `sans-serif` when [useSystemFont] is enabled.
 */
fun buildQingTypography(
    useSystemFont: Boolean,
    isDark: Boolean,
): Typography {
    val displayLargeFamily = if (useSystemFont) {
        FontFamily.SansSerif
    } else {
        buildGoogleSansFlexFamily(opticalSizeSp = 40f, isDark = isDark)
    }
    val headlineFamily = if (useSystemFont) {
        FontFamily.SansSerif
    } else {
        buildGoogleSansFlexFamily(opticalSizeSp = 28f, isDark = isDark)
    }
    val titleFamily = if (useSystemFont) {
        FontFamily.SansSerif
    } else {
        buildGoogleSansFlexFamily(opticalSizeSp = 18f, isDark = isDark)
    }
    val bodyFamily = if (useSystemFont) {
        FontFamily.SansSerif
    } else {
        buildGoogleSansFlexFamily(opticalSizeSp = 15f, isDark = isDark)
    }
    val labelFamily = if (useSystemFont) {
        FontFamily.SansSerif
    } else {
        buildGoogleSansFlexFamily(opticalSizeSp = 12f, isDark = isDark, width = 99f)
    }

    return Typography(
        displayLarge = TextStyle(
            fontFamily = displayLargeFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 57.sp,
            lineHeight = 64.sp,
            letterSpacing = (-0.25).sp,
        ),
        displayMedium = TextStyle(
            fontFamily = displayLargeFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 45.sp,
            lineHeight = 52.sp,
            letterSpacing = (-0.2).sp,
        ),
        displaySmall = TextStyle(
            fontFamily = displayLargeFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 36.sp,
            lineHeight = 42.sp,
            letterSpacing = (-0.18).sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = headlineFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 31.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.2).sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = headlineFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.15).sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = headlineFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.08).sp,
        ),
        titleLarge = TextStyle(
            fontFamily = titleFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 21.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.05).sp,
        ),
        titleMedium = TextStyle(
            fontFamily = titleFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            lineHeight = 23.sp,
            letterSpacing = 0.05.sp,
        ),
        titleSmall = TextStyle(
            fontFamily = titleFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.08.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.12.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.18.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            letterSpacing = 0.22.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = labelFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.08.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = labelFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.25.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = labelFamily,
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
 * Specialized expressive text styles tuned for main-screen hero titles, timeline headers,
 * floating navigation capsules, and EXIF technical readouts.
 */
object QingTextStyles {

    fun mainScreenTitleStyle(useSystemFont: Boolean, isDark: Boolean): TextStyle {
        val family = if (useSystemFont) {
            FontFamily.SansSerif
        } else {
            buildGoogleSansFlexFamily(opticalSizeSp = 32f, isDark = isDark)
        }
        return TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = 31.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.2).sp,
        )
    }

    fun timelineDateHeaderStyle(useSystemFont: Boolean, isDark: Boolean): TextStyle {
        val family = if (useSystemFont) {
            FontFamily.SansSerif
        } else {
            buildGoogleSansFlexFamily(opticalSizeSp = 16f, isDark = isDark)
        }
        return TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.5.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.05.sp,
        )
    }

    fun cardCategoryTitleStyle(useSystemFont: Boolean, isDark: Boolean): TextStyle {
        val family = if (useSystemFont) {
            FontFamily.SansSerif
        } else {
            buildGoogleSansFlexFamily(opticalSizeSp = 18f, isDark = isDark)
        }
        return TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.sp,
        )
    }

    fun navCapsuleLabelStyle(useSystemFont: Boolean, isDark: Boolean): TextStyle {
        val family = if (useSystemFont) {
            FontFamily.SansSerif
        } else {
            buildGoogleSansFlexFamily(opticalSizeSp = 12f, isDark = isDark, width = 98f)
        }
        return TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.1.sp,
        )
    }

    fun exifTechnicalStyle(useSystemFont: Boolean): TextStyle = TextStyle(
        fontFamily = if (useSystemFont) FontFamily.SansSerif else buildPlusJakartaFamily(),
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    )

    fun outfitAccentLabelStyle(useSystemFont: Boolean): TextStyle = TextStyle(
        fontFamily = if (useSystemFont) FontFamily.SansSerif else buildOutfitDisplayFamily(600),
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
 * Expressive emphasized weight transformation for hero headers, badges, and active navigation labels.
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
