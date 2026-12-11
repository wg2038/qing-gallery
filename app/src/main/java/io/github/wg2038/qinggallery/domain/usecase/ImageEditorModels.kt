package io.github.wg2038.qinggallery.domain.usecase

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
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
    TOP_EDGE,
    BOTTOM_EDGE,
    LEFT_EDGE,
    RIGHT_EDGE,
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
            CropHandle.TOP_EDGE -> {
                t = (top + dyFraction).coerceIn(0f, bottom - MIN_SPAN)
            }
            CropHandle.BOTTOM_EDGE -> {
                b = (bottom + dyFraction).coerceIn(top + MIN_SPAN, 1f)
            }
            CropHandle.LEFT_EDGE -> {
                l = (left + dxFraction).coerceIn(0f, right - MIN_SPAN)
            }
            CropHandle.RIGHT_EDGE -> {
                r = (right + dxFraction).coerceIn(left + MIN_SPAN, 1f)
            }
            CropHandle.MOVE -> Unit
        }

        if (lockedAspect != null && lockedAspect > 0f && imageAspect > 0f) {
            val normRatio = lockedAspect / imageAspect
            when (handle) {
                // Corner drags let whichever axis moved further (the vertical
                // delta converted to width-equivalent units) drive the scale.
                CropHandle.TOP_LEFT, CropHandle.TOP_RIGHT,
                CropHandle.BOTTOM_LEFT, CropHandle.BOTTOM_RIGHT -> {
                    val maxW = if (handle == CropHandle.TOP_LEFT || handle == CropHandle.BOTTOM_LEFT) r else 1f - l
                    val maxH = if (handle == CropHandle.TOP_LEFT || handle == CropHandle.TOP_RIGHT) b else 1f - t
                    // Minimum size that keeps BOTH dimensions at or above MIN_SPAN
                    // at the locked ratio, capped by the available space so the
                    // coerce ranges below are never inverted near the edges.
                    val minW = minOf(maxW, maxOf(MIN_SPAN, MIN_SPAN * normRatio))
                    val minH = minOf(maxH, maxOf(MIN_SPAN, MIN_SPAN / normRatio))
                    val dragW = (right - left) +
                        if (handle == CropHandle.TOP_LEFT || handle == CropHandle.BOTTOM_LEFT) -dxFraction else dxFraction
                    val dragH = (bottom - top) +
                        if (handle == CropHandle.TOP_LEFT || handle == CropHandle.TOP_RIGHT) -dyFraction else dyFraction
                    var w = if (abs(dyFraction) * normRatio > abs(dxFraction)) {
                        dragH * normRatio
                    } else {
                        dragW
                    }
                    w = w.coerceIn(minW, maxW)
                    var h = w / normRatio
                    if (h > maxH) {
                        h = maxH
                        w = h * normRatio
                    }
                    if (h < minH) {
                        h = minH
                        w = h * normRatio
                    }
                    w = w.coerceIn(minW, maxW)
                    h = w / normRatio
                    when (handle) {
                        CropHandle.TOP_LEFT -> {
                            l = (r - w).coerceIn(0f, r - minW)
                            t = (b - h).coerceIn(0f, b - minH)
                        }
                        CropHandle.TOP_RIGHT -> {
                            r = (l + w).coerceIn(l + minW, 1f)
                            t = (b - h).coerceIn(0f, b - minH)
                        }
                        CropHandle.BOTTOM_LEFT -> {
                            l = (r - w).coerceIn(0f, r - minW)
                            b = (t + h).coerceIn(t + minH, 1f)
                        }
                        else -> {
                            r = (l + w).coerceIn(l + minW, 1f)
                            b = (t + h).coerceIn(t + minH, 1f)
                        }
                    }
                }
                // Locked-aspect edge drags keep the dragged edge under the finger and the opposite
                // edge fixed, expanding the other dimension symmetrically around its centre so the
                // ratio survives without the rect jumping sideways.
                CropHandle.TOP_EDGE, CropHandle.BOTTOM_EDGE -> {
                    // Base size comes from the original rect: the free-mode pass above already
                    // moved the dragged edge, so deriving from the mutated vars would double-count.
                    val maxH = (if (handle == CropHandle.TOP_EDGE) b else 1f - t).coerceIn(MIN_SPAN, 1f)
                    val centreX = (l + r) / 2f
                    val maxW = minOf(centreX * 2f, (1f - centreX) * 2f).coerceIn(MIN_SPAN, 1f)
                    val effectiveMaxH = minOf(maxH, maxW / normRatio)
                    val effectiveMinH = minOf(effectiveMaxH, maxOf(MIN_SPAN, MIN_SPAN / normRatio))
                    val targetH = ((bottom - top) + if (handle == CropHandle.TOP_EDGE) -dyFraction else dyFraction)
                        .coerceIn(effectiveMinH, effectiveMaxH)
                    val targetW = (targetH * normRatio).coerceAtMost(maxW).coerceAtMost(1f)
                    l = (centreX - targetW / 2f).coerceIn(0f, (1f - targetW).coerceAtLeast(0f))
                    r = (l + targetW).coerceAtMost(1f)
                    if (handle == CropHandle.TOP_EDGE) {
                        t = (b - targetH).coerceIn(0f, (b - effectiveMinH).coerceAtLeast(0f))
                    } else {
                        b = (t + targetH).coerceIn((t + effectiveMinH).coerceAtMost(1f), 1f)
                    }
                }
                CropHandle.LEFT_EDGE, CropHandle.RIGHT_EDGE -> {
                    val maxW = (if (handle == CropHandle.LEFT_EDGE) r else 1f - l).coerceIn(MIN_SPAN, 1f)
                    val centreY = (t + b) / 2f
                    val maxH = minOf(centreY * 2f, (1f - centreY) * 2f).coerceIn(MIN_SPAN, 1f)
                    val effectiveMaxW = minOf(maxW, maxH * normRatio)
                    val effectiveMinW = minOf(effectiveMaxW, maxOf(MIN_SPAN, MIN_SPAN * normRatio))
                    val targetW = ((right - left) + if (handle == CropHandle.LEFT_EDGE) -dxFraction else dxFraction)
                        .coerceIn(effectiveMinW, effectiveMaxW)
                    val targetH = (targetW / normRatio).coerceAtMost(maxH).coerceAtMost(1f)
                    t = (centreY - targetH / 2f).coerceIn(0f, (1f - targetH).coerceAtLeast(0f))
                    b = (t + targetH).coerceAtMost(1f)
                    if (handle == CropHandle.LEFT_EDGE) {
                        l = (r - targetW).coerceIn(0f, (r - effectiveMinW).coerceAtLeast(0f))
                    } else {
                        r = (l + targetW).coerceIn((l + effectiveMinW).coerceAtMost(1f), 1f)
                    }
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
        val nextTurns = (rotationQuarterTurns + if (flipHorizontal) 3 else 1) % 4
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

    fun toggledFlipHorizontal(): EditorTransformState {
        val mirroredCrop = if (cropRect.isFullFrame) {
            cropRect
        } else {
            NormalizedCropRect(
                left = (1f - cropRect.right).coerceIn(0f, 1f),
                top = cropRect.top,
                right = (1f - cropRect.left).coerceIn(0f, 1f),
                bottom = cropRect.bottom,
            )
        }
        return copy(
            flipHorizontal = !flipHorizontal,
            straightenDegrees = if (abs(straightenDegrees) > 0.01f) -straightenDegrees else 0f,
            cropRect = mirroredCrop,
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
    ALL,
    OPTICAL,
    FILM,
    CLASSIC,
}

/**
 * Exact optical parameters for a master-optic preset. The colour matrix is
 * derived from [contrast]/[saturation]/channel gains (or the monochrome
 * luma weights), while [hlRolloff], [shLift]/[shTint], the vignette and the
 * grain are nonlinear shader terms (see OpticalShader) that a 4x5 matrix
 * cannot express. Every term is linearly interpolated by filter intensity:
 * colour terms through matrix interpolation, shader terms through [scaled].
 */
data class EditorFilterSpec(
    val contrast: Float,
    val saturation: Float,
    val hlRolloff: Float,
    val shLift: Float,
    val gainR: Float = 1f,
    val gainG: Float = 1f,
    val gainB: Float = 1f,
    val tintR: Float = 0f,
    val tintG: Float = 0f,
    val tintB: Float = 0f,
    val vigStrength: Float,
    val vigMidpoint: Float,
    val grainIntensity: Float,
    val grainSizePx: Float,
    val grainChroma: Float,
    val monoWeightR: Float? = null,
    val monoWeightG: Float? = null,
    val monoWeightB: Float? = null,
) {
    val isMonochrome: Boolean
        get() = monoWeightR != null && monoWeightG != null && monoWeightB != null

    /** Shader terms scaled by intensity; colour terms stay in the matrix. */
    fun scaled(intensity: Float): EditorFilterSpec {
        val t = intensity.coerceIn(0f, 1f)
        return copy(
            hlRolloff = hlRolloff * t,
            shLift = shLift * t,
            tintR = tintR * t,
            tintG = tintG * t,
            tintB = tintB * t,
            vigStrength = vigStrength * t,
            grainIntensity = grainIntensity * t,
        )
    }

    val hasNonlinearEffects: Boolean
        get() = abs(hlRolloff) > 0.0005f ||
            abs(shLift) > 0.0005f ||
            abs(tintR) > 0.0005f || abs(tintG) > 0.0005f || abs(tintB) > 0.0005f ||
            vigStrength > 0.0005f ||
            grainIntensity > 0.0005f
}

/**
 * Filter presets shared by the image and video editors. Display names live in
 * string resources and use neutral codenames (L/H/Z optics, film stocks) and
 * never a camera brand. [category] only drives the filter-tab category chips;
 * [EditorFilterCategory.ALL] in the UI means "all presets" and no preset
 * carries it. [spec] is non-null exactly for the master-optic presets.
 */
enum class EditorFilterPreset(
    val category: EditorFilterCategory,
    val spec: EditorFilterSpec? = null,
) {
    ORIGINAL(EditorFilterCategory.CLASSIC),
    L_CLASSIC(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.18f,
            saturation = 0.90f,
            hlRolloff = -0.15f,
            shLift = -0.04f,
            gainR = 1.06f,
            gainG = 1.01f,
            gainB = 0.94f,
            tintR = -0.01f,
            tintG = 0.00f,
            tintB = 0.02f,
            vigStrength = 0.26f,
            vigMidpoint = 0.42f,
            grainIntensity = 0.07f,
            grainSizePx = 0.85f,
            grainChroma = 0.00f,
        ),
    ),
    L_VIVID(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.14f,
            saturation = 1.18f,
            hlRolloff = -0.05f,
            shLift = 0.00f,
            gainR = 1.07f,
            gainG = 1.02f,
            gainB = 1.04f,
            vigStrength = 0.14f,
            vigMidpoint = 0.48f,
            grainIntensity = 0.03f,
            grainSizePx = 0.70f,
            grainChroma = 0.00f,
        ),
    ),
    L_MONOCHROM(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.32f,
            saturation = 0.00f,
            hlRolloff = -0.10f,
            shLift = -0.05f,
            vigStrength = 0.30f,
            vigMidpoint = 0.38f,
            grainIntensity = 0.11f,
            grainSizePx = 0.90f,
            grainChroma = 0.00f,
            monoWeightR = 0.34f,
            monoWeightG = 0.56f,
            monoWeightB = 0.10f,
        ),
    ),
    H_NATURAL(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.06f,
            saturation = 1.04f,
            hlRolloff = -0.10f,
            shLift = 0.06f,
            gainR = 1.02f,
            gainG = 1.04f,
            gainB = 1.02f,
            vigStrength = 0.09f,
            vigMidpoint = 0.55f,
            grainIntensity = 0.015f,
            grainSizePx = 0.50f,
            grainChroma = 0.00f,
        ),
    ),
    H_XPAN(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.14f,
            saturation = 0.82f,
            hlRolloff = -0.08f,
            shLift = 0.03f,
            gainR = 0.96f,
            gainG = 1.01f,
            gainB = 1.07f,
            tintR = -0.01f,
            tintG = 0.01f,
            tintB = 0.03f,
            vigStrength = 0.22f,
            vigMidpoint = 0.45f,
            grainIntensity = 0.09f,
            grainSizePx = 1.05f,
            grainChroma = 0.15f,
        ),
    ),
    Z_NATURAL(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.10f,
            saturation = 1.06f,
            hlRolloff = 0.00f,
            shLift = -0.02f,
            gainR = 0.99f,
            gainG = 1.02f,
            gainB = 1.06f,
            tintB = 0.01f,
            vigStrength = 0.07f,
            vigMidpoint = 0.60f,
            grainIntensity = 0.00f,
            grainSizePx = 0.50f,
            grainChroma = 0.00f,
        ),
    ),
    Z_TEXTURED(
        EditorFilterCategory.OPTICAL,
        EditorFilterSpec(
            contrast = 1.16f,
            saturation = 0.96f,
            hlRolloff = -0.08f,
            shLift = -0.03f,
            gainR = 1.06f,
            gainG = 1.04f,
            gainB = 0.92f,
            tintR = 0.01f,
            tintB = -0.01f,
            vigStrength = 0.25f,
            vigMidpoint = 0.40f,
            grainIntensity = 0.05f,
            grainSizePx = 0.80f,
            grainChroma = 0.08f,
        ),
    ),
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

fun EditorFilterPreset.matchesCategory(category: EditorFilterCategory): Boolean =
    category == EditorFilterCategory.ALL || this.category == category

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
        return computeStraightenCoverScaleForAspect(width.toFloat() / height.toFloat(), degrees)
    }

    fun computeStraightenCoverScaleForAspect(aspect: Float, degrees: Float): Float {
        if (aspect <= 0f || abs(degrees) < 0.05f) return 1f
        val rad = abs(degrees.toDouble()) * PI / 180.0
        val sinA = sin(rad)
        val cosA = cos(rad)
        val a = aspect.toDouble()
        val scaleW = cosA + sinA / a
        val scaleH = cosA + sinA * a
        return max(scaleW, scaleH).toFloat().coerceAtLeast(1f)
    }

    fun remapStrokesRotate90Clockwise(strokes: List<MarkupStroke>): List<MarkupStroke> {
        if (strokes.isEmpty()) return strokes
        return strokes.map { stroke ->
            stroke.copy(
                points = stroke.points.map { p -> NormalizedPoint(x = 1f - p.y, y = p.x) },
            )
        }
    }

    fun remapStrokesFlipHorizontal(strokes: List<MarkupStroke>): List<MarkupStroke> {
        if (strokes.isEmpty()) return strokes
        return strokes.map { stroke ->
            stroke.copy(
                points = stroke.points.map { p -> NormalizedPoint(x = 1f - p.x, y = p.y) },
            )
        }
    }

    fun remapStrokesForCropChange(
        strokes: List<MarkupStroke>,
        oldCrop: NormalizedCropRect,
        newCrop: NormalizedCropRect,
    ): List<MarkupStroke> {
        if (strokes.isEmpty() || oldCrop == newCrop) return strokes
        val oldW = oldCrop.width
        val oldH = oldCrop.height
        val newW = newCrop.width
        val newH = newCrop.height
        return strokes.map { stroke ->
            if (stroke.points.isEmpty()) return@map stroke
            val remapped = stroke.points.map { p ->
                val srcX = oldCrop.left + p.x * oldW
                val srcY = oldCrop.top + p.y * oldH
                NormalizedPoint(
                    x = (srcX - newCrop.left) / newW,
                    y = (srcY - newCrop.top) / newH,
                )
            }
            stroke.copy(points = remapped)
        }
    }

    fun remapStrokesForStraightenChange(
        strokes: List<MarkupStroke>,
        oldDegrees: Float,
        newDegrees: Float,
        stageAspect: Float,
        cropRect: NormalizedCropRect = NormalizedCropRect(),
    ): List<MarkupStroke> {
        if (strokes.isEmpty()) return strokes
        val effOld = if (abs(oldDegrees) > 0.1f) oldDegrees else 0f
        val effNew = if (abs(newDegrees) > 0.1f) newDegrees else 0f
        if (abs(effNew - effOld) < 0.0001f) return strokes
        val aspect = if (stageAspect > 0f) stageAspect else 1f
        val sOld = if (effOld != 0f) computeStraightenCoverScaleForAspect(aspect, effOld) else 1f
        val sNew = if (effNew != 0f) computeStraightenCoverScaleForAspect(aspect, effNew) else 1f
        val scaleRatio = (sNew / sOld).toDouble()
        val deltaRad = (effNew - effOld).toDouble() * PI / 180.0
        val cosD = cos(deltaRad)
        val sinD = sin(deltaRad)
        val cropW = cropRect.width
        val cropH = cropRect.height
        val aspectD = aspect.toDouble()
        return strokes.map { stroke ->
            if (stroke.points.isEmpty()) return@map stroke
            val remapped = stroke.points.map { p ->
                val stageX = cropRect.left + p.x * cropW
                val stageY = cropRect.top + p.y * cropH
                val cx = (stageX - 0.5) * aspectD
                val cy = stageY - 0.5
                val nx = scaleRatio * (cx * cosD - cy * sinD)
                val ny = scaleRatio * (cx * sinD + cy * cosD)
                val newStageX = (nx / aspectD + 0.5).toFloat()
                val newStageY = (ny + 0.5).toFloat()
                NormalizedPoint(
                    x = (newStageX - cropRect.left) / cropW,
                    y = (newStageY - cropRect.top) / cropH,
                )
            }
            stroke.copy(points = remapped)
        }
    }

    /**
     * Presets offered under [category]. [EditorFilterPreset.ORIGINAL] is always offered first so
     * every sub-category keeps a visible way back to no filter, instead of the user having to
     * hunt through the All tab to cancel a preset picked under Master Optics or Film.
     */
    fun presetsForCategory(category: EditorFilterCategory): List<EditorFilterPreset> =
        EditorFilterPreset.entries.filter { preset ->
            preset == EditorFilterPreset.ORIGINAL || preset.matchesCategory(category)
        }

    // ---- Discrete slider steps (QingExpressiveSlider units) ----

    /** Filter intensity lives on 0..10 steps; step 10 is the full preset. */
    fun filterIntensityToStep(intensity: Float): Int =
        (intensity.coerceIn(0f, 1f) * 10f).roundToInt()

    fun filterIntensityForStep(step: Int): Float = step.coerceIn(0, 10) / 10f

    /** Brush/mosaic widths for steps 1..5, thinnest first. */
    val markupWidthStepValues: List<Float> = listOf(0.006f, 0.012f, 0.020f, 0.030f, 0.040f)

    fun markupWidthStepForValue(widthFraction: Float): Int {
        var bestStep = 1
        var bestDistance = Float.MAX_VALUE
        markupWidthStepValues.forEachIndexed { index, stepValue ->
            val distance = abs(widthFraction - stepValue)
            if (distance < bestDistance) {
                bestDistance = distance
                bestStep = index + 1
            }
        }
        return bestStep
    }

    fun markupWidthForStep(step: Int): Float =
        markupWidthStepValues[step.coerceIn(1, markupWidthStepValues.size) - 1]

    /**
     * Bipolar adjustment on -5..+5 steps around [defaultValue]. The two sides
     * scale by their own spans so asymmetric ranges (contrast) still land
     * exactly on the range ends at the outermost steps.
     */
    fun bipolarValueForStep(
        step: Int,
        rangeStart: Float,
        rangeEnd: Float,
        defaultValue: Float,
    ): Float {
        val clamped = step.coerceIn(-5, 5)
        return when {
            clamped < 0 -> defaultValue + (clamped / 5f) * (defaultValue - rangeStart)
            clamped > 0 -> defaultValue + (clamped / 5f) * (rangeEnd - defaultValue)
            else -> defaultValue
        }
    }

    fun bipolarStepForValue(
        value: Float,
        rangeStart: Float,
        rangeEnd: Float,
        defaultValue: Float,
    ): Int {
        val fractional = when {
            value < defaultValue ->
                (value - defaultValue) / (defaultValue - rangeStart).coerceAtLeast(0.0001f) * 5f
            value > defaultValue ->
                (value - defaultValue) / (rangeEnd - defaultValue).coerceAtLeast(0.0001f) * 5f
            else -> 0f
        }
        return fractional.roundToInt().coerceIn(-5, 5)
    }

    /** Unidirectional adjustment (sharpness) on 0..[maxStep] steps. */
    fun unidirectionalValueForStep(
        step: Int,
        rangeStart: Float,
        rangeEnd: Float,
        maxStep: Int = 5,
    ): Float = rangeStart + (step.coerceIn(0, maxStep) / maxStep.toFloat()) * (rangeEnd - rangeStart)

    fun unidirectionalStepForValue(
        value: Float,
        rangeStart: Float,
        rangeEnd: Float,
        maxStep: Int = 5,
    ): Int {
        val span = (rangeEnd - rangeStart).coerceAtLeast(0.0001f)
        return (((value - rangeStart) / span) * maxStep).roundToInt().coerceIn(0, maxStep)
    }

    /**
     * Straighten magnet: an unsnapped drag locks to 0 inside
     * [enterThreshold]; a locked drag stays at 0 until the raw drag passes
     * [exitThreshold], then releases to the raw value. Returns the value to
     * emit and the new lock state.
     */
    fun straightenWithMagnet(
        rawDegrees: Float,
        locked: Boolean,
        enterThreshold: Float = 1.5f,
        exitThreshold: Float = 2.5f,
    ): Pair<Float, Boolean> {
        val raw = rawDegrees.coerceIn(-45f, 45f)
        return if (locked) {
            if (abs(raw) <= exitThreshold) 0f to true else raw to false
        } else {
            if (abs(raw) <= enterThreshold) 0f to true else raw to false
        }
    }

    /**
     * The intensity-scaled nonlinear shader terms for [preset], or null when
     * the preset has no spec, the intensity is effectively zero, or every
     * nonlinear term scaled away. Null means the plain colour-matrix path.
     */
    fun effectiveOpticalSpec(preset: EditorFilterPreset, intensity: Float): EditorFilterSpec? {
        val spec = preset.spec ?: return null
        if (intensity <= 0.005f) return null
        return spec.scaled(intensity).takeIf { it.hasNonlinearEffects }
    }

    /**
     * Colour matrix for a master-optic spec: saturation (or monochrome luma
     * weights) first, then per-channel gain, then contrast about mid-grey.
     * Vignette, tone rolloff and grain are shader terms applied around this
     * matrix, not inside it.
     */
    fun buildSpecColorMatrix4x5(spec: EditorFilterSpec): FloatArray {
        var result = if (spec.isMonochrome) {
            val weights = floatArrayOf(spec.monoWeightR!!, spec.monoWeightG!!, spec.monoWeightB!!)
            floatArrayOf(
                weights[0], weights[1], weights[2], 0f, 0f,
                weights[0], weights[1], weights[2], 0f, 0f,
                weights[0], weights[1], weights[2], 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        } else {
            saturationMatrix(spec.saturation, rec709 = true)
        }
        val gainMatrix = floatArrayOf(
            spec.gainR, 0f, 0f, 0f, 0f,
            0f, spec.gainG, 0f, 0f, 0f,
            0f, 0f, spec.gainB, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        result = concat(gainMatrix, result)
        return concat(contrastAndBrightnessMatrix(spec.contrast, 0f), result)
    }

    /** GLSL/AGSL-style smoothstep on the CPU, for the still-image grain pass. */
    fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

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
        // Master optics: colour matrix derived from the exact spec table;
        // vignette, tone rolloff and grain are shader terms on top of it.
        EditorFilterPreset.L_CLASSIC -> buildSpecColorMatrix4x5(preset.spec!!)
        EditorFilterPreset.L_VIVID -> buildSpecColorMatrix4x5(preset.spec!!)
        EditorFilterPreset.L_MONOCHROM -> buildSpecColorMatrix4x5(preset.spec!!)
        EditorFilterPreset.H_NATURAL -> buildSpecColorMatrix4x5(preset.spec!!)
        EditorFilterPreset.H_XPAN -> buildSpecColorMatrix4x5(preset.spec!!)
        EditorFilterPreset.Z_NATURAL -> buildSpecColorMatrix4x5(preset.spec!!)
        EditorFilterPreset.Z_TEXTURED -> buildSpecColorMatrix4x5(preset.spec!!)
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

    private fun saturationMatrix(sat: Float, rec709: Boolean = false): FloatArray {
        val inv = 1f - sat
        val lr = if (rec709) 0.2126f else 0.213f
        val lg = if (rec709) 0.7152f else 0.715f
        val lb = if (rec709) 0.0722f else 0.072f
        val r = lr * inv
        val g = lg * inv
        val b = lb * inv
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
