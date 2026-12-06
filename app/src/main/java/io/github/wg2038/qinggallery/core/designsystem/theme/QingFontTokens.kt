package io.github.wg2038.qinggallery.core.designsystem.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle as PlatformFontStyle
import androidx.annotation.FontRes
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import io.github.wg2038.qinggallery.R
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontListFontFamily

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

/**
 * Discrete standard weights shared cleanly across Latin variable axes and Android CJK system
 * fallback fonts (never fractional values like 450/550/650 that break ROM CJK matching).
 */
internal val QingStandardFontWeights: List<FontWeight> = listOf(
    FontWeight.Normal,   // 400
    FontWeight.Medium,   // 500
    FontWeight.SemiBold, // 600
    FontWeight.Bold,     // 700
)

object QingFontAxisBuilder {

    const val DEFAULT_OPTICAL_SIZE_SP = 18f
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

    internal fun formatGoogleSansFlexAxes(spec: QingFontAxisSpec): String = String.format(
        Locale.US,
        "'wght' %d, 'wdth' %.0f, 'opsz' %.0f, 'ROND' %.0f",
        spec.weight.roundToInt().coerceIn(1, 1000),
        spec.width,
        spec.opticalSizeSp,
        spec.roundness,
    )

    internal fun formatWeightAxis(weight: FontWeight): String =
        "'wght' ${weight.weight}"
}

/**
 * Compose [AndroidFont] backed by Android's [PlatformFont.Builder] + [Typeface.CustomFallbackBuilder].
 *
 * Why this is required for Latin + Chinese parity:
 * Compose's `ResourceFont` sets OpenType `wght` via `Paint.setFontVariationSettings` only on the
 * Latin `.ttf` while leaving the underlying native `Typeface.getWeight()` at `400`, causing
 * Minikin to render Chinese fallback glyphs at 400 Regular even on `SemiBold`/`Bold`. Constructing
 * each weight tier with `.setStyle(PlatformFontStyle(weight, UPRIGHT)).setSystemFallback("sans-serif")`
 * forces Skia/Minikin to synchronize the system CJK fallback weight with the Latin variable weight,
 * and reserves [cjkFallbackResId] to prepend an explicit bundled CJK font per weight.
 */
internal class QingVariableFont(
    @param:FontRes val resId: Int,
    override val weight: FontWeight,
    override val style: FontStyle = FontStyle.Normal,
    variationSettings: FontVariation.Settings,
    val axisString: String,
    @param:FontRes val cjkFallbackResId: Int? = null,
    val cjkAxisString: String = "",
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Async,
    typefaceLoader = QingVariableTypefaceLoader,
    variationSettings = variationSettings,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QingVariableFont) return false
        return resId == other.resId &&
            weight == other.weight &&
            style == other.style &&
            axisString == other.axisString &&
            cjkFallbackResId == other.cjkFallbackResId &&
            cjkAxisString == other.cjkAxisString
    }

    override fun hashCode(): Int {
        var result = resId
        result = 31 * result + weight.hashCode()
        result = 31 * result + style.hashCode()
        result = 31 * result + axisString.hashCode()
        result = 31 * result + (cjkFallbackResId ?: 0)
        result = 31 * result + cjkAxisString.hashCode()
        return result
    }
}

internal object QingVariableTypefaceLoader : AndroidFont.TypefaceLoader {

    private val typefaceCache = ConcurrentHashMap<QingVariableFont, Typeface>()

    internal fun cachedCountForTest(): Int = typefaceCache.size

    internal fun getCachedForTest(font: QingVariableFont): Typeface? = typefaceCache[font]

    internal fun clearCacheForTest() {
        typefaceCache.clear()
    }

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        val qingFont = font as? QingVariableFont ?: return null
        typefaceCache[qingFont]?.let { return it }
        return typefaceCache.computeIfAbsent(qingFont) {
            runCatching { buildPlatformFallbackTypeface(context, qingFont) }
                .getOrElse { loadLegacyFallbackTypeface(context, qingFont) }
        }
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? {
        val qingFont = font as? QingVariableFont ?: return null
        typefaceCache[qingFont]?.let { return it }
        val appContext = context.applicationContext ?: context
        return withContext(Dispatchers.IO) {
            loadBlocking(appContext, qingFont)
        }
    }

    private fun buildPlatformFallbackTypeface(context: Context, qingFont: QingVariableFont): Typeface {
        val slant = PlatformFontStyle.FONT_SLANT_UPRIGHT
        val targetWeight = qingFont.weight.weight

        val primaryFont = PlatformFont.Builder(context.resources, qingFont.resId)
            .setFontVariationSettings(qingFont.axisString)
            .setWeight(targetWeight)
            .setSlant(slant)
            .build()
        val primaryFamily = PlatformFontFamily.Builder(primaryFont).build()

        val builder = Typeface.CustomFallbackBuilder(primaryFamily)
        if (qingFont.cjkFallbackResId != null) {
            val cjkFont = PlatformFont.Builder(context.resources, qingFont.cjkFallbackResId)
                .apply {
                    if (qingFont.cjkAxisString.isNotEmpty()) {
                        setFontVariationSettings(qingFont.cjkAxisString)
                    }
                }
                .setWeight(targetWeight)
                .setSlant(slant)
                .build()
            builder.addCustomFallback(PlatformFontFamily.Builder(cjkFont).build())
        }

        return builder
            .setStyle(PlatformFontStyle(targetWeight, slant))
            .setSystemFallback("sans-serif")
            .build()
    }

    private fun loadLegacyFallbackTypeface(context: Context, qingFont: QingVariableFont): Typeface {
        val base = runCatching { ResourcesCompat.getFont(context, qingFont.resId) }.getOrNull()
            ?: Typeface.SANS_SERIF
        return Typeface.create(base, qingFont.weight.weight, false)
    }
}

/**
 * Builds one unified variable [FontFamily] registering [QingStandardFontWeights] (`Normal` 400,
 * `Medium` 500, `SemiBold` 600, `Bold` 700) with outer [FontWeight] locked to inner `wght` axis.
 */
@OptIn(ExperimentalTextApi::class)
internal fun buildUnifiedVariableFontFamily(
    @FontRes latinResId: Int,
    axisStringForWeight: (FontWeight) -> String = QingFontAxisBuilder::formatWeightAxis,
    variationSettingsForWeight: (FontWeight) -> FontVariation.Settings = { w ->
        FontVariation.Settings(FontVariation.weight(w.weight))
    },
    cjkFallbackProvider: ((FontWeight) -> Int?)? = null,
    cjkAxisStringForWeight: ((FontWeight) -> String)? = null,
): FontFamily = FontFamily(
    QingStandardFontWeights.map { standardWeight ->
        QingVariableFont(
            resId = latinResId,
            weight = standardWeight,
            style = FontStyle.Normal,
            variationSettings = variationSettingsForWeight(standardWeight),
            axisString = axisStringForWeight(standardWeight),
            cjkFallbackResId = cjkFallbackProvider?.invoke(standardWeight),
            cjkAxisString = cjkAxisStringForWeight?.invoke(standardWeight).orEmpty(),
        )
    },
)

/**
 * Unified Google Sans Flex font family (`W400..W700`, `ROND=100`, `opsz=18sp`) shared across all
 * Material 3 typography levels and synced to system/bundled CJK weights.
 */
@OptIn(ExperimentalTextApi::class)
val GoogleSansFlexFontFamily: FontFamily by lazy {
    buildUnifiedVariableFontFamily(
        latinResId = R.font.google_sans_flex,
        axisStringForWeight = { weight ->
            val spec = QingFontAxisBuilder.resolveAxes(
                weight = weight.weight,
                opticalSizeSp = QingFontAxisBuilder.DEFAULT_OPTICAL_SIZE_SP,
                isDark = false,
            )
            QingFontAxisBuilder.formatGoogleSansFlexAxes(spec)
        },
        variationSettingsForWeight = { weight ->
            val spec = QingFontAxisBuilder.resolveAxes(
                weight = weight.weight,
                opticalSizeSp = QingFontAxisBuilder.DEFAULT_OPTICAL_SIZE_SP,
                isDark = false,
            )
            FontVariation.Settings(
                FontVariation.weight(weight.weight),
                FontVariation.width(spec.width),
                FontVariation.opticalSizing(spec.opticalSizeSp.sp),
                FontVariation.Setting("ROND", spec.roundness),
            )
        },
        // Future bundled CJK slot: e.g. { w -> when (w) { FontWeight.Normal -> R.font.noto_sc_regular ... } }
        cjkFallbackProvider = null,
    )
}

/**
 * Unified Plus Jakarta Sans variable font family (`W400..W700`) for technical/EXIF typography.
 */
val PlusJakartaFontFamily: FontFamily by lazy {
    buildUnifiedVariableFontFamily(latinResId = R.font.plus_jakarta_sans)
}

/**
 * Prewarms frequently used variable font weights (`400`, `500`, `600`) on [Dispatchers.IO] so the
 * initial Compose frame hits [QingVariableTypefaceLoader]'s in-memory cache instead of blocking
 * on TTF parsing during first draw.
 */
internal suspend fun prewarmPrimaryFonts(context: Context) {
    val appContext = context.applicationContext ?: context
    val listFamily = GoogleSansFlexFontFamily as? FontListFontFamily ?: return
    val warmupWeights = setOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)
    withContext(Dispatchers.IO) {
        for (font in listFamily.fonts) {
            val androidFont = font as? AndroidFont ?: continue
            if (androidFont.weight in warmupWeights) {
                try {
                    QingVariableTypefaceLoader.awaitLoad(appContext, androidFont)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort font warmup; Compose retries lazily via FontFamily.Resolver if needed.
                }
            }
        }
    }
}

/**
 * Unified Outfit variable font family (`W400..W700`) for display badges and accent pills.
 */
val OutfitFontFamily: FontFamily by lazy {
    buildUnifiedVariableFontFamily(latinResId = R.font.outfit_variable)
}
