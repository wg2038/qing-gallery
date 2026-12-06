package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.GoogleSansFlexFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.OutfitFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.PlusJakartaFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.QingFontAxisBuilder
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTypography
import io.github.wg2038.qinggallery.core.designsystem.theme.QingVariableFont
import io.github.wg2038.qinggallery.core.designsystem.theme.buildQingTypography
import io.github.wg2038.qinggallery.core.designsystem.theme.buildUnifiedVariableFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QingTypographyAndFontAxisTest {

    @Test
    fun `resolveAxes clamps bounds, sets ROND 100 and applies dark mode GRAD compensation`() {
        val light = QingFontAxisBuilder.resolveAxes(
            weight = 700,
            opticalSizeSp = 32f,
            isDark = false,
            width = 100f,
        )
        assertEquals(700f, light.weight, 0.01f)
        assertEquals(32f, light.opticalSizeSp, 0.01f)
        assertEquals(100f, light.roundness, 0.01f)
        assertEquals(0f, light.grade, 0.01f)

        val darkClamped = QingFontAxisBuilder.resolveAxes(
            weight = 1400,
            opticalSizeSp = 2f,
            isDark = true,
            width = 200f,
            roundness = 120f,
        )
        assertEquals(1000f, darkClamped.weight, 0.01f)
        assertEquals(8f, darkClamped.opticalSizeSp, 0.01f)
        assertEquals(151f, darkClamped.width, 0.01f)
        assertEquals(100f, darkClamped.roundness, 0.01f)
        assertEquals(25f, darkClamped.grade, 0.01f)
    }

    @Test
    fun `buildQingTypography switches cleanly between variable fonts and system default font`() {
        val customTypo = buildQingTypography(useSystemFont = false, isDark = false)
        assertNotEquals(FontFamily.SansSerif, customTypo.headlineLarge.fontFamily)

        val systemDefaultArgTypo = buildQingTypography(useSystemFont = true)
        assertEquals(FontFamily.SansSerif, systemDefaultArgTypo.headlineLarge.fontFamily)

        val systemTypo = buildQingTypography(useSystemFont = true, isDark = true)
        assertEquals(FontFamily.SansSerif, systemTypo.headlineLarge.fontFamily)
        assertEquals(FontFamily.SansSerif, systemTypo.bodyMedium.fontFamily)
        assertEquals(31.sp, systemTypo.headlineLarge.fontSize)
    }

    @Test
    fun `specialized main screen, header, and EXIF styles match expressive specs`() {
        val mainTitle = QingTextStyles.mainScreenTitleStyle(useSystemFont = false, isDark = false)
        assertEquals(31.sp, mainTitle.fontSize)
        assertEquals(FontWeight.Bold, mainTitle.fontWeight)
        assertEquals((-0.2).sp, mainTitle.letterSpacing)

        val exif = QingTextStyles.exifTechnicalStyle(useSystemFont = false)
        assertEquals("tnum", exif.fontFeatureSettings)

        val navCapsule = QingTextStyles.navCapsuleLabelStyle(useSystemFont = true, isDark = false)
        assertEquals(12.sp, navCapsule.fontSize)
        assertEquals(FontWeight.SemiBold, navCapsule.fontWeight)
        assertEquals(FontFamily.SansSerif, navCapsule.fontFamily)
    }

    @Test
    fun `unified font families register discrete standard weights W400 to W700 synced with wght axis`() {
        val expectedWeights = listOf(
            FontWeight.Normal,
            FontWeight.Medium,
            FontWeight.SemiBold,
            FontWeight.Bold,
        )
        listOf(GoogleSansFlexFontFamily, OutfitFontFamily, PlusJakartaFontFamily).forEach { family ->
            val listFamily = family as FontListFontFamily
            assertEquals(expectedWeights, listFamily.fonts.map { it.weight })
            listFamily.fonts.forEach { font ->
                val variableFont = font as QingVariableFont
                assertEquals(FontLoadingStrategy.Async, variableFont.loadingStrategy)
                assertTrue(variableFont.axisString.contains("'wght' ${variableFont.weight.weight}"))
            }
        }
    }

    @Test
    fun `typography shares single primary family, discrete weights, and CJK weight solidity`() {
        val discreteWeights = setOf(
            FontWeight.Normal,
            FontWeight.Medium,
            FontWeight.SemiBold,
            FontWeight.Bold,
        )
        val styles = listOf(
            QingTypography.displayLarge,
            QingTypography.displayMedium,
            QingTypography.displaySmall,
            QingTypography.headlineLarge,
            QingTypography.headlineMedium,
            QingTypography.headlineSmall,
            QingTypography.titleLarge,
            QingTypography.titleMedium,
            QingTypography.titleSmall,
            QingTypography.bodyLarge,
            QingTypography.bodyMedium,
            QingTypography.bodySmall,
            QingTypography.labelLarge,
            QingTypography.labelMedium,
            QingTypography.labelSmall,
        )

        styles.forEach { style ->
            assertSame(GoogleSansFlexFontFamily, style.fontFamily)
            assertTrue("Expected discrete standard weight, got ${style.fontWeight}", style.fontWeight in discreteWeights)
            assertTrue(style.emphasized().fontWeight in setOf(FontWeight.SemiBold, FontWeight.Bold))
        }

        assertTrue((QingTypography.titleLarge.fontWeight?.weight ?: 0) >= FontWeight.Medium.weight)
        assertTrue((QingTypography.titleMedium.fontWeight?.weight ?: 0) >= FontWeight.Medium.weight)
        assertTrue((QingTypography.labelLarge.fontWeight?.weight ?: 0) >= FontWeight.Medium.weight)
        assertEquals(QingTypography.headlineMedium.fontWeight, QingTypography.titleLarge.fontWeight)
    }

    @Test
    fun `unified variable font builder attaches reserved CJK fallback resource per weight tier`() {
        val familyWithCjk = buildUnifiedVariableFontFamily(
            latinResId = R.font.google_sans_flex,
            cjkFallbackProvider = { weight -> 1000 + weight.weight },
        ) as FontListFontFamily

        assertEquals(4, familyWithCjk.fonts.size)
        familyWithCjk.fonts.forEach { font ->
            val vFont = font as QingVariableFont
            assertEquals(1000 + vFont.weight.weight, vFont.cjkFallbackResId)
        }
    }
}
