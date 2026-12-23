package io.github.wg2038.qinggallery.core.designsystem.theme

import android.app.UiModeManager
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import org.json.JSONObject

/**
 * Resolves Material You dynamic colors.
 *
 * Android's SystemUI owns the authoritative tonal palette: it parses
 * `Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES` (`system_palette` / `accent_color`,
 * `theme_style`, `color_source`) and fabricates overlays for `android:color/system_*` roles.
 * On Pixel / API 34+ that overlay can be read straight through Compose Material 3
 * (`dynamicLightColorScheme` / `dynamicDarkColorScheme`).
 *
 * Samsung One UI still leaves those system semantic roles at their static default blue while
 * exposing the selected seed in the same setting. For Samsung we therefore rebuild the scheme
 * from the official overlay spec (seed + theme style + system contrast, same Material Color
 * Utilities algorithm) and fall back to the native scheme when the overlay has no usable seed.
 */
internal object QingDynamicColorResolver {

    private const val OVERLAY_SETTING = "theme_customization_overlay_packages"
    private const val KEY_SYSTEM_PALETTE = "android.theme.customization.system_palette"
    private const val KEY_ACCENT_COLOR = "android.theme.customization.accent_color"
    private const val KEY_THEME_STYLE = "android.theme.customization.theme_style"
    private const val KEY_COLOR_SOURCE = "android.theme.customization.color_source"
    private const val COLOR_SOURCE_LOCK = "lock_wallpaper"

    internal data class OverlayThemeSpec(
        val seedArgb: Int,
        val style: PaletteStyle,
        val contrastLevel: Double,
    )

    fun resolve(
        context: Context,
        isDark: Boolean,
        amoledPureBlack: Boolean,
    ): ColorScheme {
        val native = if (isDark) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }

        val overlaySpec = if (isSamsung()) readOverlayThemeSpec(context) else null
        val resolved = if (overlaySpec != null) {
            dynamicColorScheme(
                seedColor = Color(overlaySpec.seedArgb),
                isDark = isDark,
                isAmoled = false,
                style = overlaySpec.style,
                contrastLevel = overlaySpec.contrastLevel,
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
            )
        } else {
            native
        }

        return if (isDark && amoledPureBlack) {
            QingAmoledPalette.apply(resolved)
        } else {
            resolved
        }
    }

    private fun isSamsung(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    private fun readOverlayThemeSpec(context: Context): OverlayThemeSpec? {
        val raw = try {
            Settings.Secure.getString(context.contentResolver, OVERLAY_SETTING)
        } catch (_: Throwable) {
            null
        }
        val contrast = try {
            if (Build.VERSION.SDK_INT >= 34) {
                context.getSystemService(UiModeManager::class.java)?.getContrast()
                    ?.toDouble()
                    ?.coerceIn(-1.0, 1.0) ?: 0.0
            } else {
                0.0
            }
        } catch (_: Throwable) {
            0.0
        }
        val wallpaperSeed = readWallpaperSeed(context, raw)
        return parseOverlayThemeSpec(raw, contrastLevel = contrast, wallpaperSeedArgb = wallpaperSeed)
    }

    private fun readWallpaperSeed(context: Context, raw: String?): Int? {
        val source = try {
            raw?.let { JSONObject(it).optString(KEY_COLOR_SOURCE).trim() } ?: ""
        } catch (_: Throwable) {
            ""
        }
        if (!source.endsWith("wallpaper")) return null
        return try {
            val manager = WallpaperManager.getInstance(context)
            val flag = if (source == COLOR_SOURCE_LOCK) {
                WallpaperManager.FLAG_LOCK
            } else {
                WallpaperManager.FLAG_SYSTEM
            }
            (manager.getWallpaperColors(flag)
                ?: manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM))
                ?.primaryColor
                ?.toArgb()
        } catch (_: Throwable) {
            null
        }
    }

    internal fun parseOverlaySeedArgb(raw: String?): Int? =
        parseOverlayThemeSpec(raw)?.seedArgb

    internal fun parseOverlayThemeSpec(
        raw: String?,
        contrastLevel: Double = 0.0,
        wallpaperSeedArgb: Int? = null,
    ): OverlayThemeSpec? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "{}" || !trimmed.startsWith("{")) return null
        return try {
            val json = JSONObject(trimmed)
            val seed = listOf(KEY_SYSTEM_PALETTE, KEY_ACCENT_COLOR)
                .asSequence()
                .map { json.optString(it).trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull(::parseHexColor)
                .firstOrNull() ?: wallpaperSeedArgb ?: return null
            val style = when (json.optString(KEY_THEME_STYLE).trim().uppercase()) {
                "VIBRANT" -> PaletteStyle.Vibrant
                "EXPRESSIVE" -> PaletteStyle.Expressive
                "RAINBOW" -> PaletteStyle.Rainbow
                "FRUIT_SALAD" -> PaletteStyle.FruitSalad
                "MONOCHROMATIC" -> PaletteStyle.Monochrome
                "SPRITZ" -> PaletteStyle.Neutral
                "TONAL_SPOT", "" -> PaletteStyle.TonalSpot
                else -> PaletteStyle.TonalSpot
            }
            OverlayThemeSpec(
                seedArgb = seed,
                style = style,
                contrastLevel = contrastLevel.coerceIn(-1.0, 1.0),
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseHexColor(raw: String): Int? {
        val cleaned = raw.trim()
            .removePrefix("#")
            .removePrefix("0x")
            .removePrefix("0X")
        if (cleaned.length != 6 && cleaned.length != 8) return null
        if (!cleaned.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        val argb = if (cleaned.length == 6) "FF$cleaned" else cleaned
        return argb.toLongOrNull(16)?.toInt()
    }
}
