package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import io.github.wg2038.qinggallery.R

/**
 * Curated Material 3 Expressive seed palettes inspired by natural daylight and serene skies.
 */
enum class QingSeedPalette(
    val seedColor: Color,
    val paletteStyle: PaletteStyle,
    @param:StringRes val labelRes: Int,
) {
    QingSky(
        seedColor = Color(0xFF1E78D6),
        paletteStyle = PaletteStyle.Expressive,
        labelRes = R.string.palette_qing_sky,
    ),
    WarmSun(
        seedColor = Color(0xFFD97706),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_warm_sun,
    ),
    JadeMist(
        seedColor = Color(0xFF0F8B6D),
        paletteStyle = PaletteStyle.Expressive,
        labelRes = R.string.palette_jade_mist,
    ),
    SakuraCloud(
        seedColor = Color(0xFFC24D78),
        paletteStyle = PaletteStyle.Vibrant,
        labelRes = R.string.palette_sakura_cloud,
    ),
    IrisViolet(
        seedColor = Color(0xFF5E54C7),
        paletteStyle = PaletteStyle.Expressive,
        labelRes = R.string.palette_iris_violet,
    ),
    MonochromeInk(
        seedColor = Color(0xFF525866),
        paletteStyle = PaletteStyle.Monochrome,
        labelRes = R.string.palette_monochrome_ink,
    ),
    CoralSunset(
        seedColor = Color(0xFFE05A3C),
        paletteStyle = PaletteStyle.Expressive,
        labelRes = R.string.palette_coral_sunset,
    ),
    TealLagoon(
        seedColor = Color(0xFF00838F),
        paletteStyle = PaletteStyle.Vibrant,
        labelRes = R.string.palette_teal_lagoon,
    ),
    MatchaMoss(
        seedColor = Color(0xFF5D8A3C),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_matcha_moss,
    ),
    GlacierCyan(
        seedColor = Color(0xFF0284C7),
        paletteStyle = PaletteStyle.FruitSalad,
        labelRes = R.string.palette_glacier_cyan,
    ),
    PlumDusk(
        seedColor = Color(0xFF8E44AD),
        paletteStyle = PaletteStyle.Vibrant,
        labelRes = R.string.palette_plum_dusk,
    ),
    WarmSand(
        seedColor = Color(0xFF8D6E63),
        paletteStyle = PaletteStyle.Fidelity,
        labelRes = R.string.palette_warm_sand,
    ),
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
    val palette: QingSeedPalette = QingSeedPalette.QingSky,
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
