package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.core.designsystem.theme.GoogleSansFlexFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.OutfitFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.QingFontAxisBuilder
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.QingVariableFont
import io.github.wg2038.qinggallery.core.designsystem.theme.buildQingTypography
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QingTypographyAndFontAxisTest {

    @Test
    fun `resolveAxes clamps weight, optical size, width and roundness to variable font bounds`() {
        val standard = QingFontAxisBuilder.resolveAxes(
            weight = 700,
            opticalSizeSp = 32f,
            width = 100f,
        )
        assertEquals(700f, standard.weight, 0.01f)
        assertEquals(32f, standard.opticalSizeSp, 0.01f)
        assertEquals(100f, standard.roundness, 0.01f)

        val clamped = QingFontAxisBuilder.resolveAxes(
            weight = 1400,
            opticalSizeSp = 2f,
            width = 200f,
            roundness = 120f,
        )
        assertEquals(1000f, clamped.weight, 0.01f)
        assertEquals(8f, clamped.opticalSizeSp, 0.01f)
        assertEquals(151f, clamped.width, 0.01f)
        assertEquals(100f, clamped.roundness, 0.01f)
    }

    @Test
    fun `buildQingTypography switches cleanly between variable fonts and system default font`() {
        val customTypo = buildQingTypography(useSystemFont = false)
        assertNotEquals(FontFamily.SansSerif, customTypo.headlineLarge.fontFamily)

        val systemDefaultArgTypo = buildQingTypography(useSystemFont = true)
        assertEquals(FontFamily.SansSerif, systemDefaultArgTypo.headlineLarge.fontFamily)

        val systemTypo = buildQingTypography(useSystemFont = true)
        assertEquals(FontFamily.SansSerif, systemTypo.headlineLarge.fontFamily)
        assertEquals(FontFamily.SansSerif, systemTypo.bodyMedium.fontFamily)
        assertEquals(31.sp, systemTypo.headlineLarge.fontSize)
    }

    @Test
    fun `specialized main screen and header styles match expressive specs`() {
        val mainTitle = QingTextStyles.mainScreenTitleStyle(useSystemFont = false)
        assertEquals(31.sp, mainTitle.fontSize)
        assertEquals(FontWeight.Bold, mainTitle.fontWeight)
        assertEquals((-0.2).sp, mainTitle.letterSpacing)
    }

    @Test
    fun `unified font families register discrete standard weights W400 to W700 synced with wght axis`() {
        val expectedWeights = listOf(
            FontWeight.Normal,
            FontWeight.Medium,
            FontWeight.SemiBold,
            FontWeight.Bold,
        )
        listOf(GoogleSansFlexFontFamily, OutfitFontFamily).forEach { family ->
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
        val typography = buildQingTypography(useSystemFont = false)
        val styles = listOf(
            typography.displayLarge,
            typography.displayMedium,
            typography.displaySmall,
            typography.headlineLarge,
            typography.headlineMedium,
            typography.headlineSmall,
            typography.titleLarge,
            typography.titleMedium,
            typography.titleSmall,
            typography.bodyLarge,
            typography.bodyMedium,
            typography.bodySmall,
            typography.labelLarge,
            typography.labelMedium,
            typography.labelSmall,
        )

        styles.forEach { style ->
            assertSame(GoogleSansFlexFontFamily, style.fontFamily)
            assertTrue("Expected discrete standard weight, got ${style.fontWeight}", style.fontWeight in discreteWeights)
            assertTrue(style.emphasized().fontWeight in setOf(FontWeight.SemiBold, FontWeight.Bold))
        }

        assertTrue((typography.titleLarge.fontWeight?.weight ?: 0) >= FontWeight.Medium.weight)
        assertTrue((typography.titleMedium.fontWeight?.weight ?: 0) >= FontWeight.Medium.weight)
        assertTrue((typography.labelLarge.fontWeight?.weight ?: 0) >= FontWeight.Medium.weight)
        assertEquals(typography.headlineMedium.fontWeight, typography.titleLarge.fontWeight)
    }
}
