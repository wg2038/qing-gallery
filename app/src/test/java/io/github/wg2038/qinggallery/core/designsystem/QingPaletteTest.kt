package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.materialkolor.PaletteStyle
import io.github.wg2038.qinggallery.core.designsystem.theme.QingAmoledPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGraphiteInkPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.buildColorScheme
import io.github.wg2038.qinggallery.ui.settings.PaletteSwatchColorCache
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QingPaletteTest {

    @Test
    fun `default theme config enables dynamic color and system mode`() {
        val config = QingThemeConfig()
        assertTrue(config.useDynamicColor)
        assertEquals(QingSeedPalette.SakuraCloud, config.palette)
        assertEquals(QingThemeMode.SYSTEM, config.themeMode)
        assertFalse(config.amoledPureBlack)
    }

    @Test
    fun `curated seed palettes expose six distinct seed colors`() {
        assertEquals(
            listOf(
                QingSeedPalette.SakuraCloud,
                QingSeedPalette.WarmSun,
                QingSeedPalette.MonochromeInk,
                QingSeedPalette.TealLagoon,
                QingSeedPalette.MatchaMoss,
                QingSeedPalette.PlumDusk,
            ),
            QingSeedPalette.entries,
        )
        val distinctColors = QingSeedPalette.entries.map { it.seedColor }.toSet()
        assertEquals(6, distinctColors.size)
    }

    @Test
    fun `amoled palette transform sets pure black base and preserves accents`() {
        val accent = Color(0xFF90CAF9)
        val base = darkColorScheme(
            primary = accent,
            onBackground = Color(0xFFE6E1E5),
        )

        val amoled = QingAmoledPalette.apply(base)

        assertEquals(QingAmoledPalette.PureBlack, amoled.background)
        assertEquals(QingAmoledPalette.PureBlack, amoled.surface)
        assertEquals(QingAmoledPalette.PureBlack, amoled.surfaceContainerLowest)
        assertEquals(QingAmoledPalette.ContainerLow, amoled.surfaceContainerLow)
        assertEquals(QingAmoledPalette.ContainerDefault, amoled.surfaceContainer)
        assertEquals(QingAmoledPalette.ContainerHigh, amoled.surfaceContainerHigh)
        assertEquals(QingAmoledPalette.ContainerHighest, amoled.surfaceContainerHighest)
        assertEquals(accent, amoled.primary)
        assertEquals(base.onBackground, amoled.onBackground)
    }

    @Test
    fun `light container hierarchy decreases monotonically with a clear lowest-to-highest gap`() {
        for (palette in QingSeedPalette.entries) {
            val scheme = palette.buildColorScheme(isDark = false)
            val lowest = scheme.surfaceContainerLowest.luminance()
            val low = scheme.surfaceContainerLow.luminance()
            val container = scheme.surfaceContainer.luminance()
            val high = scheme.surfaceContainerHigh.luminance()
            val highest = scheme.surfaceContainerHighest.luminance()
            assertTrue(
                "$palette light containers must not brighten with elevation: " +
                    "$lowest >= $low >= $container >= $high >= $highest",
                lowest >= low && low >= container && container >= high && high >= highest,
            )
            assertTrue(
                "$palette light container hierarchy is too flat: ${lowest - highest}",
                lowest - highest >= 0.05f,
            )
        }
    }

    @Test
    fun `light primary and surface pairs meet WCAG AA contrast`() {
        fun contrastRatio(first: Color, second: Color): Double {
            val firstLuminance = first.luminance().toDouble()
            val secondLuminance = second.luminance().toDouble()
            val lighter = maxOf(firstLuminance, secondLuminance)
            val darker = minOf(firstLuminance, secondLuminance)
            return (lighter + 0.05) / (darker + 0.05)
        }
        for (palette in QingSeedPalette.entries) {
            val scheme = palette.buildColorScheme(isDark = false)
            assertTrue(
                "$palette primary/onPrimary contrast below AA: " +
                    contrastRatio(scheme.primary, scheme.onPrimary),
                contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5,
            )
            assertTrue(
                "$palette primaryContainer/onPrimaryContainer contrast below AA: " +
                    contrastRatio(scheme.primaryContainer, scheme.onPrimaryContainer),
                contrastRatio(scheme.primaryContainer, scheme.onPrimaryContainer) >= 4.5,
            )
            assertTrue(
                "$palette surface/onSurface contrast below AA: " +
                    contrastRatio(scheme.surface, scheme.onSurface),
                contrastRatio(scheme.surface, scheme.onSurface) >= 4.5,
            )
        }
    }

    @Test
    fun `settings swatch preview matches runtime buildColorScheme for every palette and mode`() {
        PaletteSwatchColorCache.clearForTest()
        for (palette in QingSeedPalette.entries) {
            for ((isDark, amoled) in listOf(false to false, true to false, true to true)) {
                val scheme = palette.buildColorScheme(
                    isDark = isDark,
                    amoledPureBlack = amoled,
                )
                val swatch = PaletteSwatchColorCache.get(
                    palette = palette,
                    isDark = isDark,
                    amoled = amoled,
                )
                assertEquals(
                    "$palette dark=$isDark amoled=$amoled primary",
                    scheme.primary,
                    swatch.primary,
                )
                assertEquals(
                    "$palette dark=$isDark amoled=$amoled primaryContainer",
                    scheme.primaryContainer,
                    swatch.primaryContainer,
                )
                assertEquals(
                    "$palette dark=$isDark amoled=$amoled surfaceContainerHighest",
                    scheme.surfaceContainerHighest,
                    swatch.surfaceContainerHighest,
                )
                assertEquals(
                    "$palette dark=$isDark amoled=$amoled onPrimary",
                    scheme.onPrimary,
                    swatch.onPrimary,
                )
            }
        }
    }

    @Test
    fun `dark and amoled container hierarchies increase monotonically and meet WCAG AA contrast`() {
        fun contrastRatio(first: Color, second: Color): Double {
            val firstLuminance = first.luminance().toDouble()
            val secondLuminance = second.luminance().toDouble()
            val lighter = maxOf(firstLuminance, secondLuminance)
            val darker = minOf(firstLuminance, secondLuminance)
            return (lighter + 0.05) / (darker + 0.05)
        }
        for (palette in QingSeedPalette.entries) {
            for (amoled in listOf(false, true)) {
                val scheme = palette.buildColorScheme(isDark = true, amoledPureBlack = amoled)
                val lowest = scheme.surfaceContainerLowest.luminance()
                val low = scheme.surfaceContainerLow.luminance()
                val container = scheme.surfaceContainer.luminance()
                val high = scheme.surfaceContainerHigh.luminance()
                val highest = scheme.surfaceContainerHighest.luminance()
                assertTrue(
                    "$palette dark amoled=$amoled containers must brighten with elevation: " +
                        "$lowest <= $low <= $container <= $high <= $highest",
                    lowest <= low && low <= container && container <= high && high <= highest,
                )
                assertTrue(
                    "$palette dark amoled=$amoled primary/onPrimary contrast below AA: " +
                        contrastRatio(scheme.primary, scheme.onPrimary),
                    contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5,
                )
                assertTrue(
                    "$palette dark amoled=$amoled primaryContainer/onPrimaryContainer contrast below AA: " +
                        contrastRatio(scheme.primaryContainer, scheme.onPrimaryContainer),
                    contrastRatio(scheme.primaryContainer, scheme.onPrimaryContainer) >= 4.5,
                )
                assertTrue(
                    "$palette dark amoled=$amoled surface/onSurface contrast below AA: " +
                        contrastRatio(scheme.surface, scheme.onSurface),
                    contrastRatio(scheme.surface, scheme.onSurface) >= 4.5,
                )
            }
        }
    }

    @Test
    fun `monochrome ink uses soft graphite palette instead of harsh pure black or white`() {
        assertTrue(QingSeedPalette.MonochromeInk.paletteStyle != PaletteStyle.Monochrome)

        val light = QingSeedPalette.MonochromeInk.buildColorScheme(isDark = false)
        assertEquals(QingGraphiteInkPalette.LightPrimary, light.primary)
        assertEquals(QingGraphiteInkPalette.LightPrimaryContainer, light.primaryContainer)
        assertTrue("Light primary should stay softer than pure black", light.primary.luminance() > 0.03f)
        assertTrue(light.primaryContainer.luminance() > light.primary.luminance())

        val dark = QingSeedPalette.MonochromeInk.buildColorScheme(isDark = true, amoledPureBlack = false)
        assertEquals(QingGraphiteInkPalette.DarkPrimary, dark.primary)
        assertEquals(QingGraphiteInkPalette.DarkPrimaryContainer, dark.primaryContainer)
        assertTrue("Dark primary should stay softer than pure white", dark.primary.luminance() < 0.78f)
        assertTrue(dark.primaryContainer.luminance() > dark.surface.luminance())

        val amoled = QingSeedPalette.MonochromeInk.buildColorScheme(isDark = true, amoledPureBlack = true)
        assertEquals(QingAmoledPalette.PureBlack, amoled.surface)
        assertEquals(QingGraphiteInkPalette.DarkPrimary, amoled.primary)
        assertEquals(QingGraphiteInkPalette.DarkPrimaryContainer, amoled.primaryContainer)
    }
}
