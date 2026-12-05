package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.core.designsystem.theme.QingFontAxisBuilder
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.buildQingTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
}
