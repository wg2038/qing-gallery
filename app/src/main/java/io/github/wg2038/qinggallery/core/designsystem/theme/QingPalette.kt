package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
    // Enum id retained for persisted preferences; visible label is now Rose Red.
    SakuraCloud(
        seedColor = Color(0xFFFF007F),
        paletteStyle = PaletteStyle.Vibrant,
        labelRes = R.string.palette_sakura_cloud,
    ),
    // Enum id retained for persisted preferences; now hosts the Claude-inspired Clay Sunset scheme.
    WarmSun(
        seedColor = Color(0xFFD97757),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_warm_sun,
    ),
    MonochromeInk(
        seedColor = Color(0xFF4B515A),
        paletteStyle = PaletteStyle.Neutral,
        labelRes = R.string.palette_monochrome_ink,
    ),
    TealLagoon(
        seedColor = Color(0xFF0E7C86),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_teal_lagoon,
    ),
    MatchaMoss(
        seedColor = Color(0xFF3F7D47),
        paletteStyle = PaletteStyle.TonalSpot,
        labelRes = R.string.palette_matcha_moss,
    ),
    PlumDusk(
        seedColor = Color(0xFF7558B8),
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
    val resolved = when {
        this == QingSeedPalette.MonochromeInk ->
            QingGraphiteInkPalette.apply(baseScheme = baseScheme, isDark = isDark)
        this == QingSeedPalette.SakuraCloud -> {
            val roseScheme = QingRoseRedPalette.apply(baseScheme = baseScheme, isDark = isDark)
            if (effectiveAmoled) roseScheme else softenSurfaceChroma(roseScheme)
        }
        this == QingSeedPalette.WarmSun -> {
            val clayScheme = QingClaySunsetPalette.apply(baseScheme = baseScheme, isDark = isDark)
            if (effectiveAmoled) clayScheme else softenSurfaceChroma(clayScheme)
        }
        effectiveAmoled -> baseScheme
        else -> softenSurfaceChroma(baseScheme)
    }
    return if (effectiveAmoled) {
        QingAmoledPalette.apply(resolved)
    } else {
        resolved
    }
}

/**
 * Hand-tuned soft graphite / ink-wash scheme for [QingSeedPalette.MonochromeInk], avoiding
 * MaterialKolor's `PaletteStyle.Monochrome` (which collapses chroma to 0 and produces harsh
 * pure-black/pure-white accents with flat grays).
 */
internal object QingGraphiteInkPalette {
    val LightPrimary = Color(0xFF343942)
    val LightPrimaryContainer = Color(0xFFDDE1E7)
    val DarkPrimary = Color(0xFFCFD5DF)
    val DarkPrimaryContainer = Color(0xFF39404A)

    fun apply(baseScheme: ColorScheme, isDark: Boolean): ColorScheme = if (isDark) {
        baseScheme.copy(
            primary = DarkPrimary,
            onPrimary = Color(0xFF20242B),
            primaryContainer = DarkPrimaryContainer,
            onPrimaryContainer = Color(0xFFE8ECF2),
            inversePrimary = Color(0xFF3D434E),
            secondary = Color(0xFFB6BDC8),
            onSecondary = Color(0xFF232830),
            secondaryContainer = Color(0xFF333942),
            onSecondaryContainer = Color(0xFFDCE0E6),
            tertiary = Color(0xFFAFC0D1),
            onTertiary = Color(0xFF1B2733),
            tertiaryContainer = Color(0xFF303E4D),
            onTertiaryContainer = Color(0xFFD8E3EE),
            background = Color(0xFF131417),
            onBackground = Color(0xFFE4E6EB),
            surface = Color(0xFF131417),
            onSurface = Color(0xFFE4E6EB),
            surfaceVariant = Color(0xFF383C43),
            onSurfaceVariant = Color(0xFFB5BAC3),
            surfaceTint = DarkPrimary,
            inverseSurface = Color(0xFFE4E6EB),
            inverseOnSurface = Color(0xFF26292F),
            outline = Color(0xFF858B95),
            outlineVariant = Color(0xFF434750),
            surfaceDim = Color(0xFF131417),
            surfaceBright = Color(0xFF383B42),
            surfaceContainerLowest = Color(0xFF0E0F12),
            surfaceContainerLow = Color(0xFF1A1C20),
            surfaceContainer = Color(0xFF202227),
            surfaceContainerHigh = Color(0xFF292C32),
            surfaceContainerHighest = Color(0xFF33363D),
        )
    } else {
        baseScheme.copy(
            primary = LightPrimary,
            onPrimary = Color(0xFFF5F6F8),
            primaryContainer = LightPrimaryContainer,
            onPrimaryContainer = Color(0xFF1C2026),
            inversePrimary = Color(0xFFC4CAD3),
            secondary = Color(0xFF535A64),
            onSecondary = Color(0xFFF6F7F9),
            secondaryContainer = Color(0xFFE4E7EC),
            onSecondaryContainer = Color(0xFF22262C),
            tertiary = Color(0xFF475666),
            onTertiary = Color(0xFFF4F7FA),
            tertiaryContainer = Color(0xFFD9E2EC),
            onTertiaryContainer = Color(0xFF1B2632),
            background = Color(0xFFF7F8FA),
            onBackground = Color(0xFF1A1C20),
            surface = Color(0xFFF7F8FA),
            onSurface = Color(0xFF1A1C20),
            surfaceVariant = Color(0xFFE5E7EB),
            onSurfaceVariant = Color(0xFF4A4F57),
            surfaceTint = LightPrimary,
            inverseSurface = Color(0xFF2C2F35),
            inverseOnSurface = Color(0xFFF1F2F4),
            outline = Color(0xFF727882),
            outlineVariant = Color(0xFFC8CCD3),
            surfaceDim = Color(0xFFDBDDE2),
            surfaceBright = Color(0xFFFAFBFC),
            surfaceContainerLowest = Color(0xFFFDFDFE),
            surfaceContainerLow = Color(0xFFF3F4F6),
            surfaceContainer = Color(0xFFECEEF1),
            surfaceContainerHigh = Color(0xFFE5E7EB),
            surfaceContainerHighest = Color(0xFFDFE1E6),
        )
    }
}

/**
 * Claude-inspired warm terracotta scheme for [QingSeedPalette.WarmSun]:
 * terracotta primary, cream-sand secondary containers and restrained sage-teal tertiary contrast.
 * The base surface hierarchy is softened like other palettes outside AMOLED mode.
 */
internal object QingClaySunsetPalette {
    val Seed = Color(0xFFD97757)

    val LightPrimary = Color(0xFFA9471F)
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryContainer = Color(0xFFD97757)
    val LightOnPrimaryContainer = Color(0xFF3B1200)
    val LightSecondary = Color(0xFF7A5A45)
    val LightOnSecondary = Color(0xFFFFFFFF)
    val LightSecondaryContainer = Color(0xFFF4DDC9)
    val LightOnSecondaryContainer = Color(0xFF3D2A1C)
    val LightTertiary = Color(0xFF2F6F65)
    val LightOnTertiary = Color(0xFFFFFFFF)
    val LightTertiaryContainer = Color(0xFFB8E7DA)
    val LightOnTertiaryContainer = Color(0xFF00201B)

    val DarkPrimary = Color(0xFFFFB59E)
    val DarkOnPrimary = Color(0xFF5A1C00)
    val DarkPrimaryContainer = Color(0xFF8C4326)
    val DarkOnPrimaryContainer = Color(0xFFFFDBCF)
    val DarkSecondary = Color(0xFFE4C4AD)
    val DarkOnSecondary = Color(0xFF4A2E20)
    val DarkSecondaryContainer = Color(0xFF5A4030)
    val DarkOnSecondaryContainer = Color(0xFFF4DDC9)
    val DarkTertiary = Color(0xFF9BD5C8)
    val DarkOnTertiary = Color(0xFF003731)
    val DarkTertiaryContainer = Color(0xFF1F5148)
    val DarkOnTertiaryContainer = Color(0xFFB8E7DA)

    fun apply(baseScheme: ColorScheme, isDark: Boolean): ColorScheme = if (isDark) {
        baseScheme.copy(
            primary = DarkPrimary,
            onPrimary = DarkOnPrimary,
            primaryContainer = DarkPrimaryContainer,
            onPrimaryContainer = DarkOnPrimaryContainer,
            secondary = DarkSecondary,
            onSecondary = DarkOnSecondary,
            secondaryContainer = DarkSecondaryContainer,
            onSecondaryContainer = DarkOnSecondaryContainer,
            tertiary = DarkTertiary,
            onTertiary = DarkOnTertiary,
            tertiaryContainer = DarkTertiaryContainer,
            onTertiaryContainer = DarkOnTertiaryContainer,
            inversePrimary = LightPrimary,
            surfaceTint = DarkPrimary,
        )
    } else {
        baseScheme.copy(
            primary = LightPrimary,
            onPrimary = LightOnPrimary,
            primaryContainer = LightPrimaryContainer,
            onPrimaryContainer = LightOnPrimaryContainer,
            secondary = LightSecondary,
            onSecondary = LightOnSecondary,
            secondaryContainer = LightSecondaryContainer,
            onSecondaryContainer = LightOnSecondaryContainer,
            tertiary = LightTertiary,
            onTertiary = LightOnTertiary,
            tertiaryContainer = LightTertiaryContainer,
            onTertiaryContainer = LightOnTertiaryContainer,
            inversePrimary = DarkPrimary,
            surfaceTint = LightPrimary,
        )
    }
}

/**
 * Curated rose-red scheme for [QingSeedPalette.SakuraCloud] (`#FF007F` seed).
 * MaterialKolor's generated accents put rose red on primary and hot pink on containers; this
 * mapping swaps those positions so tonal containers and selected pills carry the rose red while
 * high-emphasis controls use an accessible sakura pink.
 */
internal object QingRoseRedPalette {
    val LightPrimary = Color(0xFFB84368)
    val LightOnPrimary = Color(0xFFFFF7F8)
    val LightPrimaryContainer = Color(0xFFAE1D59)
    val LightOnPrimaryContainer = Color(0xFFFFEFF1)
    val LightSecondary = Color(0xFFFFB7C5)
    val LightOnSecondary = Color(0xFF5A1630)
    val LightSecondaryContainer = Color(0xFFA61B56)
    val LightOnSecondaryContainer = Color(0xFFFFEFF4)

    val DarkPrimary = Color(0xFFFFB7C5)
    val DarkOnPrimary = Color(0xFF5A1630)
    val DarkPrimaryContainer = Color(0xFF8E0E4C)
    val DarkOnPrimaryContainer = Color(0xFFFFD9E3)
    val DarkSecondary = Color(0xFFFFA8BC)
    val DarkOnSecondary = Color(0xFF501026)
    val DarkSecondaryContainer = Color(0xFF870A45)
    val DarkOnSecondaryContainer = Color(0xFFFFD9E3)

    fun apply(baseScheme: ColorScheme, isDark: Boolean): ColorScheme = if (isDark) {
        baseScheme.copy(
            primary = DarkPrimary,
            onPrimary = DarkOnPrimary,
            primaryContainer = DarkPrimaryContainer,
            onPrimaryContainer = DarkOnPrimaryContainer,
            secondary = DarkSecondary,
            onSecondary = DarkOnSecondary,
            secondaryContainer = DarkSecondaryContainer,
            onSecondaryContainer = DarkOnSecondaryContainer,
            inversePrimary = LightPrimaryContainer,
            surfaceTint = DarkPrimary,
        )
    } else {
        baseScheme.copy(
            primary = LightPrimary,
            onPrimary = LightOnPrimary,
            primaryContainer = LightPrimaryContainer,
            onPrimaryContainer = LightOnPrimaryContainer,
            secondary = LightSecondary,
            onSecondary = LightOnSecondary,
            secondaryContainer = LightSecondaryContainer,
            onSecondaryContainer = LightOnSecondaryContainer,
            inversePrimary = DarkPrimary,
            surfaceTint = LightPrimary,
        )
    }
}

/**
 * Pulls background and container surfaces 55% toward a perceptual neutral gray of equal
 * brightness so light mode stays crisp white/gray and dark mode stays clean charcoal while
 * preserving M3 tonal elevation steps and subtle palette warmth.
 */
private fun softenSurfaceChroma(scheme: ColorScheme): ColorScheme {
    fun soften(color: Color): Color {
        val luma = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
        return lerp(color, Color(luma, luma, luma, color.alpha), 0.55f)
    }
    return scheme.copy(
        background = soften(scheme.background),
        surface = soften(scheme.surface),
        surfaceDim = soften(scheme.surfaceDim),
        surfaceBright = soften(scheme.surfaceBright),
        surfaceContainerLowest = soften(scheme.surfaceContainerLowest),
        surfaceContainerLow = soften(scheme.surfaceContainerLow),
        surfaceContainer = soften(scheme.surfaceContainer),
        surfaceContainerHigh = soften(scheme.surfaceContainerHigh),
        surfaceContainerHighest = soften(scheme.surfaceContainerHighest),
        surfaceVariant = soften(scheme.surfaceVariant),
    )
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
    val ContainerLow = Color(0xFF0B0B0B)
    val ContainerDefault = Color(0xFF121212)
    val ContainerHigh = Color(0xFF1A1A1A)
    val ContainerHighest = Color(0xFF232323)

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
