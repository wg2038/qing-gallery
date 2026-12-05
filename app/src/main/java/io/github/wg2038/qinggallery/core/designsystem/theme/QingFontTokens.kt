package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.R
import kotlin.math.roundToInt

/**
 * Pure-Kotlin clamped variable font axis descriptor for Material 3 Expressive typography.
 * Axes are normalized to the bundled SIL OFL 1.1 variable TTF bounds (`wght`, `wdth`, `opsz`, `ROND`, `GRAD`).
 */
data class QingFontAxisSpec(
    val weight: Float,
    val width: Float,
    val opticalSizeSp: Float,
    val roundness: Float,
    val grade: Float,
)

object QingFontAxisBuilder {

    const val DEFAULT_ROUNDNESS = 100f
    const val LIGHT_GRADE = 0f
    const val DARK_GRADE = 25f

    fun resolveAxes(
        weight: Int,
        opticalSizeSp: Float,
        isDark: Boolean,
        width: Float = 100f,
        roundness: Float = DEFAULT_ROUNDNESS,
    ): QingFontAxisSpec = QingFontAxisSpec(
        weight = weight.toFloat().coerceIn(1f, 1000f),
        width = width.coerceIn(25f, 151f),
        opticalSizeSp = opticalSizeSp.coerceIn(8f, 144f),
        roundness = roundness.coerceIn(0f, 100f),
        grade = if (isDark) DARK_GRADE else LIGHT_GRADE,
    )
}

/**
 * Builds a multi-weight variable [FontFamily] anchored on `google_sans_flex.ttf` (`W400..W700`)
 * with `opsz`, `wdth`, `ROND`, and dark-mode `GRAD` compensation, falling back cleanly to
 * system `sans-serif` for Chinese and non-Latin scripts.
 */
@OptIn(ExperimentalTextApi::class)
internal fun buildGoogleSansFlexFamily(
    opticalSizeSp: Float,
    isDark: Boolean,
    width: Float = 100f,
    roundness: Float = QingFontAxisBuilder.DEFAULT_ROUNDNESS,
): FontFamily {
    val weights = listOf(400, 500, 600, 700)
    val customEntries = weights.map { targetWeight ->
        val axes = QingFontAxisBuilder.resolveAxes(
            weight = targetWeight,
            opticalSizeSp = opticalSizeSp,
            isDark = isDark,
            width = width,
            roundness = roundness,
        )
        val w = axes.weight.roundToInt().coerceIn(1, 1000)
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight(w),
            style = FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(w),
                FontVariation.width(axes.width),
                FontVariation.opticalSizing(axes.opticalSizeSp.sp),
                FontVariation.Setting("ROND", axes.roundness),
                FontVariation.Setting("GRAD", axes.grade),
            ),
        )
    }
    val systemFallbackEntries = weights.map { targetWeight ->
        Font(
            familyName = DeviceFontFamilyName("sans-serif"),
            weight = FontWeight(targetWeight),
            style = FontStyle.Normal,
        )
    }
    return FontFamily(customEntries + systemFallbackEntries)
}

@OptIn(ExperimentalTextApi::class)
internal fun buildPlusJakartaFamily(): FontFamily {
    val weights = listOf(400, 500, 600, 700)
    val custom = weights.map { w ->
        Font(
            resId = R.font.plus_jakarta_sans,
            weight = FontWeight(w),
            style = FontStyle.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    }
    val fallback = weights.map { w ->
        Font(
            familyName = DeviceFontFamilyName("sans-serif"),
            weight = FontWeight(w),
            style = FontStyle.Normal,
        )
    }
    return FontFamily(custom + fallback)
}

@OptIn(ExperimentalTextApi::class)
internal fun buildOutfitDisplayFamily(weight: Int): FontFamily {
    val w = weight.coerceIn(100, 900)
    return FontFamily(
        Font(
            resId = R.font.outfit_variable,
            weight = FontWeight(w),
            style = FontStyle.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        ),
        Font(
            familyName = DeviceFontFamilyName("sans-serif"),
            weight = FontWeight(w),
            style = FontStyle.Normal,
        ),
    )
}
