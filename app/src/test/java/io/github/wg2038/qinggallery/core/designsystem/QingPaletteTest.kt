package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import io.github.wg2038.qinggallery.core.designsystem.theme.QingAmoledPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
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
        assertEquals(QingSeedPalette.QingSky, config.palette)
        assertEquals(QingThemeMode.SYSTEM, config.themeMode)
        assertFalse(config.amoledPureBlack)
    }

    @Test
    fun `curated seed palettes expose twelve distinct seed colors`() {
        assertEquals(12, QingSeedPalette.entries.size)
        val distinctColors = QingSeedPalette.entries.map { it.seedColor }.toSet()
        assertEquals(12, distinctColors.size)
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
}
