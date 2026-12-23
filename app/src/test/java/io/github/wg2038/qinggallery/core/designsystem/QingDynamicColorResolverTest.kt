package io.github.wg2038.qinggallery.core.designsystem

import com.materialkolor.PaletteStyle
import io.github.wg2038.qinggallery.core.designsystem.theme.QingDynamicColorResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDynamicColorResolverTest {

    @Test
    fun `parses overlay palette seed style and contrast`() {
        val spec = QingDynamicColorResolver.parseOverlayThemeSpec(
            """{
                "android.theme.customization.system_palette":"B1611C",
                "android.theme.customization.theme_style":"EXPRESSIVE"
            }""",
            contrastLevel = 0.5,
        )
        assertEquals(0xFFB1611C.toInt(), spec?.seedArgb)
        assertEquals(PaletteStyle.Expressive, spec?.style)
        assertEquals(0.5, spec?.contrastLevel)

        val legacy = QingDynamicColorResolver.parseOverlayThemeSpec(
            """{"android.theme.customization.accent_color":"#FF007F"}""",
        )
        assertEquals(0xFFFF007F.toInt(), legacy?.seedArgb)
        assertEquals(PaletteStyle.TonalSpot, legacy?.style)

        val wallpaper = QingDynamicColorResolver.parseOverlayThemeSpec(
            """{"android.theme.customization.color_source":"home_wallpaper"}""",
            wallpaperSeedArgb = 0xFFD97757.toInt(),
        )
        assertEquals(0xFFD97757.toInt(), wallpaper?.seedArgb)

        assertNull(QingDynamicColorResolver.parseOverlaySeedArgb(null))
        assertNull(QingDynamicColorResolver.parseOverlaySeedArgb("{}"))
        assertNull(QingDynamicColorResolver.parseOverlaySeedArgb("not-json"))
        assertNull(
            QingDynamicColorResolver.parseOverlayThemeSpec(
                """{"android.theme.customization.system_palette":"not-a-color"}""",
                wallpaperSeedArgb = null,
            ),
        )
        assertNull(
            QingDynamicColorResolver.parseOverlayThemeSpec(
                """{"android.theme.customization.color_source":"home_wallpaper"}""",
                wallpaperSeedArgb = null,
            ),
        )
    }

    @Test
    fun `maps official AOSP theme styles to MaterialKolor styles`() {
        fun styleOf(value: String) = QingDynamicColorResolver.parseOverlayThemeSpec(
            """{"android.theme.customization.system_palette":"D97757","android.theme.customization.theme_style":"$value"}""",
        )?.style

        assertEquals(PaletteStyle.Vibrant, styleOf("VIBRANT"))
        assertEquals(PaletteStyle.Expressive, styleOf("EXPRESSIVE"))
        assertEquals(PaletteStyle.Rainbow, styleOf("RAINBOW"))
        assertEquals(PaletteStyle.FruitSalad, styleOf("FRUIT_SALAD"))
        assertEquals(PaletteStyle.Monochrome, styleOf("MONOCHROMATIC"))
        assertEquals(PaletteStyle.Neutral, styleOf("SPRITZ"))
        assertEquals(PaletteStyle.TonalSpot, styleOf("TONAL_SPOT"))
    }
}
