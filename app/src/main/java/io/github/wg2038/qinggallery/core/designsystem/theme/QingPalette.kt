package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import io.github.wg2038.qinggallery.R

/**
 * Curated Material 3 Expressive seed palettes inspired by natural daylight and serene skies.
 */
enum class QingSeedPalette(
    val seedColor: Color,
    val paletteStyle: PaletteStyle,
    @param:StringRes val labelRes: Int,
) {
    SakuraCloud(
        seedColor = Color(0xFFC94B7C),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_sakura_cloud,
    ),
    WarmSun(
        seedColor = Color(0xFFD95F2B),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_warm_sun,
    ),
    MonochromeInk(
        seedColor = Color(0xFF4A5568),
        paletteStyle = PaletteStyle.Neutral,
        labelRes = R.string.palette_monochrome_ink,
    ),
    TealLagoon(
        seedColor = Color(0xFF007B8A),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_teal_lagoon,
    ),
    MatchaMoss(
        seedColor = Color(0xFF3D8043),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_matcha_moss,
    ),
    PlumDusk(
        seedColor = Color(0xFF6D54C8),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_plum_dusk,
    ),
}

/**
 * Single source of truth for building a curated M3E (2025 spec) [ColorScheme]
 * from a [QingSeedPalette], shared by runtime theming and settings swatch previews.
 */
fun QingSeedPalette.buildColorScheme(
    isDark: Boolean,
    amoledPureBlack: Boolean = false,
): ColorScheme {
    val effectiveAmoled = isDark && amoledPureBlack
    val baseScheme = dynamicColorScheme(
        seedColor = seedColor,
        isDark = isDark,
        isAmoled = effectiveAmoled,
        style = paletteStyle,
        contrastLevel = 0.0,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
    return if (effectiveAmoled) {
        QingAmoledPalette.apply(baseScheme)
    } else {
        baseScheme
    }
}

/**
 * Theme brightness preference.
 */
enum class QingThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * User-configurable appearance configuration applied at root [QingGalleryTheme].
 */
data class QingThemeConfig(
    val useDynamicColor: Boolean = true,
    val palette: QingSeedPalette = QingSeedPalette.SakuraCloud,
    val themeMode: QingThemeMode = QingThemeMode.SYSTEM,
    val amoledPureBlack: Boolean = false,
    val useSystemFont: Boolean = false,
)

/**
 * Pure transformation that adapts any dark [ColorScheme] into a true AMOLED pure-black hierarchy
 * while preserving all 5 surface container elevation steps (`surfaceContainerLowest`..`surfaceContainerHighest`).
 */
object QingAmoledPalette {
    val PureBlack = Color(0xFF000000)
    val ContainerLow = Color(0xFF0A0A0D)
    val ContainerDefault = Color(0xFF121216)
    val ContainerHigh = Color(0xFF1A1A20)
    val ContainerHighest = Color(0xFF222229)

    fun apply(baseDarkScheme: ColorScheme): ColorScheme = baseDarkScheme.copy(
        background = PureBlack,
        surface = PureBlack,
        surfaceDim = PureBlack,
        surfaceContainerLowest = PureBlack,
        surfaceContainerLow = ContainerLow,
        surfaceContainer = ContainerDefault,
        surfaceContainerHigh = ContainerHigh,
        surfaceContainerHighest = ContainerHighest,
    )
}
