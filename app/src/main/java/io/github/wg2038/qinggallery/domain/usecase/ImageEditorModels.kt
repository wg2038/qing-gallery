package io.github.wg2038.qinggallery.domain.usecase

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class CropAspectPreset(val ratio: Float?) {
    FREE(null),
    ORIGINAL(null),
    SQUARE_1_1(1f),
    RATIO_4_3(4f / 3f),
    RATIO_3_4(3f / 4f),
    RATIO_3_2(3f / 2f),
    RATIO_2_3(2f / 3f),
    RATIO_16_9(16f / 9f),
    RATIO_9_16(9f / 16f);

    fun resolveRatio(imageAspect: Float, originalSwapped: Boolean = false): Float? = when (this) {
        FREE -> null
        ORIGINAL -> if (imageAspect > 0f) {
            if (originalSwapped) 1f / imageAspect else imageAspect
        } else {
            null
        }
        else -> ratio
    }

    fun swapped(): CropAspectPreset = when (this) {
        RATIO_4_3 -> RATIO_3_4
        RATIO_3_4 -> RATIO_4_3
        RATIO_3_2 -> RATIO_2_3
        RATIO_2_3 -> RATIO_3_2
        RATIO_16_9 -> RATIO_9_16
        RATIO_9_16 -> RATIO_16_9
        else -> this
    }

    fun isSwappable(imageAspect: Float): Boolean = when (this) {
        FREE, SQUARE_1_1 -> false
        ORIGINAL -> imageAspect > 0f && abs(imageAspect - 1f) > 0.01f
        else -> true
    }
}

enum class CropHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE,
}

data class NormalizedPoint(
    val x: Float,
    val y: Float,
)

data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val width: Float get() = (right - left).coerceAtLeast(MIN_SPAN)
    val height: Float get() = (bottom - top).coerceAtLeast(MIN_SPAN)
    val isFullFrame: Boolean
        get() = left < 0.002f && top < 0.002f && right > 0.998f && bottom > 0.998f

    companion object {
        const val MIN_SPAN = 0.12f

        fun fitAspect(targetAspect: Float?, imageAspect: Float): NormalizedCropRect {
            if (targetAspect == null || targetAspect <= 0f || imageAspect <= 0f) {
                return NormalizedCropRect()
            }
            val normalizedRatio = targetAspect / imageAspect
            return if (normalizedRatio >= 1f) {
                val h = (1f / normalizedRatio).coerceIn(MIN_SPAN, 1f)
                val padY = (1f - h) / 2f
                NormalizedCropRect(left = 0f, top = padY, right = 1f, bottom = 1f - padY)
            } else {
                val w = normalizedRatio.coerceIn(MIN_SPAN, 1f)
                val padX = (1f - w) / 2f
                NormalizedCropRect(left = padX, top = 0f, right = 1f - padX, bottom = 1f)
            }
        }
    }

    fun adjustedBy(
        handle: CropHandle,
        dxFraction: Float,
        dyFraction: Float,
        lockedAspect: Float?,
        imageAspect: Float,
    ): NormalizedCropRect {
        if (handle == CropHandle.MOVE) {
            val w = right - left
            val h = bottom - top
            val newLeft = (left + dxFraction).coerceIn(0f, 1f - w)
            val newTop = (top + dyFraction).coerceIn(0f, 1f - h)
            return NormalizedCropRect(newLeft, newTop, newLeft + w, newTop + h)
        }

        var l = left
        var t = top
        var r = right
        var b = bottom
        when (handle) {
            CropHandle.TOP_LEFT -> {
                l = (left + dxFraction).coerceIn(0f, right - MIN_SPAN)
                t = (top + dyFraction).coerceIn(0f, bottom - MIN_SPAN)
            }
            CropHandle.TOP_RIGHT -> {
                r = (right + dxFraction).coerceIn(left + MIN_SPAN, 1f)
                t = (top + dyFraction).coerceIn(0f, bottom - MIN_SPAN)
            }
            CropHandle.BOTTOM_LEFT -> {
                l = (left + dxFraction).coerceIn(0f, right - MIN_SPAN)
                b = (bottom + dyFraction).coerceIn(top + MIN_SPAN, 1f)
            }
            CropHandle.BOTTOM_RIGHT -> {
                r = (right + dxFraction).coerceIn(left + MIN_SPAN, 1f)
                b = (bottom + dyFraction).coerceIn(top + MIN_SPAN, 1f)
            }
            CropHandle.MOVE -> Unit
        }

        if (lockedAspect != null && lockedAspect > 0f && imageAspect > 0f) {
            val normRatio = lockedAspect / imageAspect
            var w = (r - l).coerceAtLeast(MIN_SPAN)
            var h = w / normRatio
            when (handle) {
                CropHandle.TOP_LEFT -> {
                    val maxH = b
                    val maxW = r
                    if (h > maxH) {
                        h = maxH
                        w = h * normRatio
                    }
                    if (w > maxW) {
                        w = maxW
                        h = w / normRatio
                    }
                    l = (r - w).coerceIn(0f, r - MIN_SPAN)
                    t = (b - h).coerceIn(0f, b - MIN_SPAN)
                }
                CropHandle.TOP_RIGHT -> {
                    val maxH = b
                    val maxW = 1f - l
                    if (h > maxH) {
                        h = maxH
                        w = h * normRatio
                    }
                    if (w > maxW) {
                        w = maxW
                        h = w / normRatio
                    }
                    r = (l + w).coerceIn(l + MIN_SPAN, 1f)
                    t = (b - h).coerceIn(0f, b - MIN_SPAN)
                }
                CropHandle.BOTTOM_LEFT -> {
                    val maxH = 1f - t
                    val maxW = r
                    if (h > maxH) {
                        h = maxH
                        w = h * normRatio
                    }
                    if (w > maxW) {
                        w = maxW
                        h = w / normRatio
                    }
                    l = (r - w).coerceIn(0f, r - MIN_SPAN)
                    b = (t + h).coerceIn(t + MIN_SPAN, 1f)
                }
                CropHandle.BOTTOM_RIGHT -> {
                    val maxH = 1f - t
                    val maxW = 1f - l
                    if (h > maxH) {
                        h = maxH
                        w = h * normRatio
                    }
                    if (w > maxW) {
                        w = maxW
                        h = w / normRatio
                    }
                    r = (l + w).coerceIn(l + MIN_SPAN, 1f)
                    b = (t + h).coerceIn(t + MIN_SPAN, 1f)
                }
                CropHandle.MOVE -> Unit
            }
        }
        return NormalizedCropRect(l, t, r, b)
    }
}

data class EditorTransformState(
    val rotationQuarterTurns: Int = 0,
    val flipHorizontal: Boolean = false,
    val straightenDegrees: Float = 0f,
    val cropPreset: CropAspectPreset = CropAspectPreset.FREE,
    val isOriginalAspectSwapped: Boolean = false,
    val cropRect: NormalizedCropRect = NormalizedCropRect(),
) {
    val hasGeometricChanges: Boolean
        get() = (rotationQuarterTurns % 4) != 0 ||
            flipHorizontal ||
            abs(straightenDegrees) > 0.1f ||
            !cropRect.isFullFrame

    fun withCropPreset(preset: CropAspectPreset, imageAspect: Float): EditorTransformState {
        val targetRatio = preset.resolveRatio(imageAspect, originalSwapped = false)
        return copy(
            cropPreset = preset,
            isOriginalAspectSwapped = false,
            cropRect = NormalizedCropRect.fitAspect(targetRatio, imageAspect),
        )
    }

    fun withSwappedAspect(imageAspect: Float): EditorTransformState {
        if (!cropPreset.isSwappable(imageAspect)) return this
        val nextPreset = cropPreset.swapped()
        val nextOriginalSwapped = if (cropPreset == CropAspectPreset.ORIGINAL) !isOriginalAspectSwapped else false
        val targetRatio = nextPreset.resolveRatio(imageAspect, originalSwapped = nextOriginalSwapped)
        return copy(
            cropPreset = nextPreset,
            isOriginalAspectSwapped = nextOriginalSwapped,
            cropRect = NormalizedCropRect.fitAspect(targetRatio, imageAspect),
        )
    }

    fun rotated90Clockwise(currentImageAspect: Float): EditorTransformState {
        val nextTurns = (rotationQuarterTurns + 1) % 4
        val nextImageAspect = if (currentImageAspect > 0f) 1f / currentImageAspect else 1f
        val nextPreset = cropPreset.swapped()
        val nextCropRect = if (nextPreset == CropAspectPreset.FREE) {
            NormalizedCropRect()
        } else {
            val targetRatio = nextPreset.resolveRatio(nextImageAspect, originalSwapped = isOriginalAspectSwapped)
            NormalizedCropRect.fitAspect(targetRatio, nextImageAspect)
        }
        return copy(
            rotationQuarterTurns = nextTurns,
            cropPreset = nextPreset,
            cropRect = nextCropRect,
        )
    }
}

data class EditorAdjustments(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val sharpness: Float = 0f,
) {
    val isDefault: Boolean
        get() = abs(brightness) < 0.005f &&
            abs(contrast - 1f) < 0.005f &&
            abs(saturation - 1f) < 0.005f &&
            abs(warmth) < 0.005f &&
            abs(highlights) < 0.005f &&
            abs(shadows) < 0.005f &&
            sharpness < 0.005f
}

enum class EditorFilterCategory {
    MASTER_OPTIC,
    FILM,
    CLASSIC,
}

/**
 * Filter presets shared by the image and video editors. Display names live in
 * string resources and use neutral codenames (L/H/Z optics, film stocks) and
 * never a camera brand. [category] only drives the filter-tab category chips;
 * a null chip selection in the UI means "all presets".
 */
enum class EditorFilterPreset(val category: EditorFilterCategory) {
    ORIGINAL(EditorFilterCategory.CLASSIC),
    L_CLASSIC(EditorFilterCategory.MASTER_OPTIC),
    L_VIVID(EditorFilterCategory.MASTER_OPTIC),
    L_MONO(EditorFilterCategory.MASTER_OPTIC),
    H_NATURAL(EditorFilterCategory.MASTER_OPTIC),
    H_DUSK_BLUE(EditorFilterCategory.MASTER_OPTIC),
    Z_NATURAL(EditorFilterCategory.MASTER_OPTIC),
    Z_WARM(EditorFilterCategory.MASTER_OPTIC),
    FILM_SLIDE_CLASSIC(EditorFilterCategory.FILM),
    FILM_PORTRAIT_NEGATIVE(EditorFilterCategory.FILM),
    FILM_STREET_CHROME(EditorFilterCategory.FILM),
    VIVID(EditorFilterCategory.CLASSIC),
    WARM_FILM(EditorFilterCategory.CLASSIC),
    COOL_CINEMA(EditorFilterCategory.CLASSIC),
    MORNING_FADE(EditorFilterCategory.CLASSIC),
    NOIR_BW(EditorFilterCategory.CLASSIC),
    FOREST_GREEN(EditorFilterCategory.CLASSIC),
    GOLDEN_HOUR(EditorFilterCategory.CLASSIC),
}

fun EditorFilterPreset.matchesCategory(category: EditorFilterCategory?): Boolean =
    category == null || this.category == category

enum class MarkupTool {
    BRUSH,
    HIGHLIGHTER,
    RECTANGLE,
    ARROW,
    MOSAIC_BLUR,
}

data class MarkupStroke(
    val id: Long,
    val tool: MarkupTool,
    val colorArgb: Int,
    val widthFraction: Float,
    val points: List<NormalizedPoint>,
)

/**
 * Pure JVM color matrix math & geometric crop helpers powering both 60fps Compose previews
 * and full-resolution MediaStore exports.
 */
object ImageEditorMath {

    fun computeStraightenCoverScale(width: Int, height: Int, degrees: Float): Float {
        if (width <= 0 || height <= 0 || abs(degrees) < 0.05f) return 1f
        val rad = abs(degrees.toDouble()) * PI / 180.0
        val sinA = sin(rad)
        val cosA = cos(rad)
        val aspect = width.toDouble() / height.toDouble()
        val scaleW = cosA + sinA / aspect
        val scaleH = cosA + sinA * aspect
        return max(scaleW, scaleH).toFloat().coerceAtLeast(1f)
    }

    fun presetsForCategory(category: EditorFilterCategory?): List<EditorFilterPreset> =
        EditorFilterPreset.entries.filter { it.matchesCategory(category) }

    /** Full-strength preset matrix (no adjustments), used for filter thumbnails. */
    fun buildPresetColorMatrix4x5(preset: EditorFilterPreset): FloatArray = presetMatrix(preset)

    fun buildPresetColorMatrix4x5(preset: EditorFilterPreset, intensity: Float): FloatArray =
        lerpColorMatrix4x5(identity(), presetMatrix(preset), intensity)

    /**
     * Linear interpolation between two 4x5 matrices. [fraction] is clamped to
     * 0..1 so slider overshoot can never extrapolate past the preset.
     */
    fun lerpColorMatrix4x5(from: FloatArray, to: FloatArray, fraction: Float): FloatArray {
        require(from.size == 20 && to.size == 20) { "Color matrices must be 4x5 (20 floats)" }
        val t = fraction.coerceIn(0f, 1f)
        return FloatArray(20) { index -> from[index] + (to[index] - from[index]) * t }
    }

    fun isIdentityColorMatrix4x5(matrix: FloatArray, epsilon: Float = 0.001f): Boolean {
        if (matrix.size != 20) return false
        val identity = identity()
        return matrix.indices.all { abs(matrix[it] - identity[it]) <= epsilon }
    }

    /**
     * Converts an Android 4x5 (row-major, translations in 0..255 space) color
     * matrix to the OpenGL column-major 4x4 layout expected by Media3
     * `RgbMatrix` (translations normalized to 0..1 space). Following Media3's
     * own brightness/contrast matrices, the RGB translation column replaces
     * the alpha-input column (video frames are opaque, alpha = 1) while the
     * alpha row — including the homogeneous 1 at [15] — is preserved.
     */
    fun colorMatrix4x5ToGlColumnMajor4x4(matrix4x5: FloatArray): FloatArray {
        require(matrix4x5.size == 20) { "Color matrix must be 4x5 (20 floats)" }
        val gl = FloatArray(16)
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                gl[col * 4 + row] = matrix4x5[row * 5 + col]
            }
        }
        gl[12] = matrix4x5[4] / 255f
        gl[13] = matrix4x5[9] / 255f
        gl[14] = matrix4x5[14] / 255f
        return gl
    }

    fun buildCombinedColorMatrix4x5(
        adjustments: EditorAdjustments,
        preset: EditorFilterPreset,
        filterIntensity: Float = 1f,
    ): FloatArray {
        var result = buildPresetColorMatrix4x5(preset, filterIntensity)
        if (abs(adjustments.saturation - 1f) > 0.001f) {
            result = concat(saturationMatrix(adjustments.saturation), result)
        }
        val effectiveContrast = (adjustments.contrast + adjustments.highlights * 0.14f - adjustments.shadows * 0.12f)
            .coerceIn(0.4f, 2.2f)
        val effectiveBrightness = (
            adjustments.brightness * 120f +
                adjustments.shadows * 28f +
                adjustments.highlights * 18f
            )
        if (abs(effectiveContrast - 1f) > 0.001f || abs(effectiveBrightness) > 0.05f) {
            result = concat(contrastAndBrightnessMatrix(effectiveContrast, effectiveBrightness), result)
        }
        if (abs(adjustments.warmth) > 0.001f) {
            val rShift = adjustments.warmth * 26f
            val bShift = -adjustments.warmth * 26f
            val warmMat = floatArrayOf(
                1f + adjustments.warmth * 0.08f, 0f, 0f, 0f, rShift,
                0f, 1f + adjustments.warmth * 0.02f, 0f, 0f, adjustments.warmth * 4f,
                0f, 0f, 1f - adjustments.warmth * 0.08f, 0f, bShift,
                0f, 0f, 0f, 1f, 0f,
            )
            result = concat(warmMat, result)
        }
        return result
    }

    private fun presetMatrix(preset: EditorFilterPreset): FloatArray = when (preset) {
        EditorFilterPreset.ORIGINAL -> identity()
        EditorFilterPreset.VIVID -> concat(
            contrastAndBrightnessMatrix(1.12f, 4f),
            saturationMatrix(1.32f),
        )
        EditorFilterPreset.WARM_FILM -> floatArrayOf(
            1.12f, 0.05f, 0f, 0f, 10f,
            0.02f, 1.04f, 0f, 0f, 4f,
            0f, 0.02f, 0.88f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f,
        )
        EditorFilterPreset.COOL_CINEMA -> floatArrayOf(
            0.90f, 0f, 0.04f, 0f, -4f,
            0f, 1.02f, 0.05f, 0f, 2f,
            0.02f, 0.04f, 1.15f, 0f, 10f,
            0f, 0f, 0f, 1f, 0f,
        )
        EditorFilterPreset.MORNING_FADE -> floatArrayOf(
            0.94f, 0.06f, 0.04f, 0f, 16f,
            0.03f, 0.96f, 0.04f, 0f, 14f,
            0.03f, 0.05f, 1.02f, 0f, 20f,
            0f, 0f, 0f, 1f, 0f,
        )
        EditorFilterPreset.NOIR_BW -> concat(
            contrastAndBrightnessMatrix(1.24f, -6f),
            saturationMatrix(0f),
        )
        EditorFilterPreset.FOREST_GREEN -> floatArrayOf(
            0.94f, 0f, 0f, 0f, -2f,
            0f, 1.12f, 0.04f, 0f, 6f,
            0f, 0.04f, 0.96f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        EditorFilterPreset.GOLDEN_HOUR -> floatArrayOf(
            1.18f, 0.08f, 0f, 0f, 14f,
            0.04f, 1.05f, 0f, 0f, 6f,
            0f, 0f, 0.82f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Master optics: high-contrast German-style tonality, thick warm
        // red/yellow midtones, restrained cold shadows.
        EditorFilterPreset.L_CLASSIC -> floatArrayOf(
            1.16f, 0.06f, 0f, 0f, 6f,
            0.03f, 1.06f, 0.02f, 0f, 0f,
            0f, 0.02f, 0.84f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Master optic: transparent, crisp colour with clean highlights.
        EditorFilterPreset.L_VIVID -> concat(
            contrastAndBrightnessMatrix(1.10f, 2f),
            saturationMatrix(1.24f),
        )
        // Master optic mono: red-channel-weighted silver-halide monochrome.
        // Every row is shared, with the red coefficient ahead of green.
        EditorFilterPreset.L_MONO -> concat(
            contrastAndBrightnessMatrix(1.28f, 14f),
            floatArrayOf(
                0.45f, 0.42f, 0.13f, 0f, 0f,
                0.45f, 0.42f, 0.13f, 0f, 0f,
                0.45f, 0.42f, 0.13f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        // Master optic: gentle skin tones, fresh greens, smooth highlights.
        EditorFilterPreset.H_NATURAL -> floatArrayOf(
            1.05f, 0.02f, 0f, 0f, 4f,
            0f, 1.10f, 0.03f, 0f, 6f,
            0f, 0.03f, 0.98f, 0f, 2f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Master optic: widescreen cinematic dusk — cold cyan shadows,
        // desaturated earth tones, lifted blue channel.
        EditorFilterPreset.H_DUSK_BLUE -> floatArrayOf(
            0.90f, 0.02f, 0.05f, 0f, -2f,
            0f, 0.99f, 0.07f, 0f, 4f,
            0.02f, 0.05f, 1.14f, 0f, 12f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Master optic: optically clear, neutral-cool white balance,
        // limpid blue-cyan rendering.
        EditorFilterPreset.Z_NATURAL -> floatArrayOf(
            0.98f, 0f, 0.02f, 0f, -2f,
            0f, 1.02f, 0.03f, 0f, 1f,
            0f, 0.03f, 1.10f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Master optic: vintage-lens warm glow with a deep rich green.
        EditorFilterPreset.Z_WARM -> floatArrayOf(
            1.12f, 0.04f, 0f, 0f, 10f,
            0.02f, 1.08f, 0.02f, 0f, 6f,
            0f, 0.05f, 0.88f, 0f, -4f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Film simulation: punchy classic slide transparency.
        EditorFilterPreset.FILM_SLIDE_CLASSIC -> concat(
            contrastAndBrightnessMatrix(1.16f, 2f),
            saturationMatrix(1.34f),
        )
        // Film simulation: soft portrait negative — pastel skin, lifted shadows.
        EditorFilterPreset.FILM_PORTRAIT_NEGATIVE -> floatArrayOf(
            1.04f, 0.02f, 0f, 0f, 10f,
            0.01f, 1.00f, 0.02f, 0f, 8f,
            0f, 0.02f, 0.94f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Film simulation: street slide — strong contrast, faded blacks,
        // cyan-green shadows against warm highlights.
        EditorFilterPreset.FILM_STREET_CHROME -> floatArrayOf(
            1.10f, 0.03f, 0f, 0f, 8f,
            0.01f, 1.05f, 0.04f, 0f, 10f,
            0f, 0.05f, 1.00f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    private fun saturationMatrix(sat: Float): FloatArray {
        val inv = 1f - sat
        val r = 0.213f * inv
        val g = 0.715f * inv
        val b = 0.072f * inv
        return floatArrayOf(
            r + sat, g, b, 0f, 0f,
            r, g + sat, b, 0f, 0f,
            r, g, b + sat, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private fun contrastAndBrightnessMatrix(contrast: Float, translate: Float): FloatArray {
        val pivot = (1f - contrast) * 128f + translate
        return floatArrayOf(
            contrast, 0f, 0f, 0f, pivot,
            0f, contrast, 0f, 0f, pivot,
            0f, 0f, contrast, 0f, pivot,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    fun concat(post: FloatArray, pre: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            val rOff = row * 5
            for (col in 0 until 4) {
                out[rOff + col] =
                    post[rOff] * pre[col] +
                    post[rOff + 1] * pre[5 + col] +
                    post[rOff + 2] * pre[10 + col] +
                    post[rOff + 3] * pre[15 + col]
            }
            out[rOff + 4] =
                post[rOff] * pre[4] +
                post[rOff + 1] * pre[9] +
                post[rOff + 2] * pre[14] +
                post[rOff + 3] * pre[19] +
                post[rOff + 4]
        }
        return out
    }
}
