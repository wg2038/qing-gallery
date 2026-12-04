package io.github.wg2038.qinggallery.domain.usecase

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CollageSlot(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

enum class CollageAspectRatio(val ratio: Float) {
    RATIO_3_4(3f / 4f),
    SQUARE_1_1(1f),
    RATIO_4_5(4f / 5f),
    RATIO_9_16(9f / 16f),
}

enum class StitchOrientation {
    VERTICAL,
    HORIZONTAL,
}

data class StitchLayoutResult(
    val totalWidth: Int,
    val totalHeight: Int,
    val segmentRects: List<PixelRect>,
)

/**
 * Pure JVM geometric layout engine for 2..9 photo collage templates and
 * vertical/horizontal long-image stitching.
 */
object CollageLayoutEngine {

    fun templateCountFor(itemCount: Int): Int = when (itemCount.coerceIn(2, 9)) {
        2, 3, 4, 5, 6 -> 3
        7, 8, 9 -> 2
        else -> 1
    }

    fun generateSlots(itemCount: Int, templateIndex: Int = 0): List<CollageSlot> {
        val count = itemCount.coerceIn(2, 9)
        val variant = templateIndex.mod(templateCountFor(count))
        return when (count) {
            2 -> when (variant) {
                0 -> listOf(CollageSlot(0f, 0f, 0.5f, 1f), CollageSlot(0.5f, 0f, 1f, 1f))
                1 -> listOf(CollageSlot(0f, 0f, 1f, 0.5f), CollageSlot(0f, 0.5f, 1f, 1f))
                else -> listOf(CollageSlot(0f, 0f, 0.65f, 1f), CollageSlot(0.65f, 0f, 1f, 1f))
            }
            3 -> when (variant) {
                0 -> listOf(
                    CollageSlot(0f, 0f, 0.56f, 1f),
                    CollageSlot(0.56f, 0f, 1f, 0.5f),
                    CollageSlot(0.56f, 0.5f, 1f, 1f),
                )
                1 -> listOf(
                    CollageSlot(0f, 0f, 1f, 0.56f),
                    CollageSlot(0f, 0.56f, 0.5f, 1f),
                    CollageSlot(0.5f, 0.56f, 1f, 1f),
                )
                else -> evenColumns(3)
            }
            4 -> when (variant) {
                0 -> gridSlots(cols = 2, rows = 2)
                1 -> listOf(CollageSlot(0f, 0f, 1f, 0.56f)) + rowBand(3, top = 0.56f, bottom = 1f)
                else -> listOf(CollageSlot(0f, 0f, 0.58f, 1f)) + columnBand(3, left = 0.58f, right = 1f)
            }
            5 -> when (variant) {
                0 -> rowBand(2, top = 0f, bottom = 0.5f) + rowBand(3, top = 0.5f, bottom = 1f)
                1 -> columnBand(2, left = 0f, right = 0.48f) + columnBand(3, left = 0.48f, right = 1f)
                else -> listOf(CollageSlot(0f, 0f, 1f, 0.44f)) +
                    rowBand(2, top = 0.44f, bottom = 0.72f) +
                    rowBand(2, top = 0.72f, bottom = 1f)
            }
            6 -> when (variant) {
                0 -> gridSlots(cols = 2, rows = 3)
                1 -> gridSlots(cols = 3, rows = 2)
                else -> listOf(
                    CollageSlot(0f, 0f, 0.667f, 0.667f),
                    CollageSlot(0.667f, 0f, 1f, 0.333f),
                    CollageSlot(0.667f, 0.333f, 1f, 0.667f),
                ) + rowBand(3, top = 0.667f, bottom = 1f)
            }
            7 -> when (variant) {
                0 -> rowBand(2, 0f, 0.34f) + rowBand(2, 0.34f, 0.67f) + rowBand(3, 0.67f, 1f)
                else -> listOf(CollageSlot(0f, 0f, 1f, 0.36f)) +
                    rowBand(3, 0.36f, 0.68f) +
                    rowBand(3, 0.68f, 1f)
            }
            8 -> when (variant) {
                0 -> gridSlots(cols = 2, rows = 4)
                else -> rowBand(3, 0f, 0.34f) + rowBand(2, 0.34f, 0.67f) + rowBand(3, 0.67f, 1f)
            }
            else -> when (variant) {
                0 -> gridSlots(cols = 3, rows = 3)
                else -> listOf(
                    CollageSlot(0f, 0f, 0.5f, 0.5f),
                    CollageSlot(0.5f, 0f, 1f, 0.25f),
                    CollageSlot(0.5f, 0.25f, 1f, 0.5f),
                ) + rowBand(3, 0.5f, 0.75f) + rowBand(3, 0.75f, 1f)
            }
        }
    }

    fun computePixelRects(
        canvasWidth: Int,
        canvasHeight: Int,
        spacingPx: Int,
        slots: List<CollageSlot>,
    ): List<PixelRect> {
        val outerPad = spacingPx.toFloat()
        val innerW = (canvasWidth - outerPad * 2f).coerceAtLeast(10f)
        val innerH = (canvasHeight - outerPad * 2f).coerceAtLeast(10f)
        val halfGap = spacingPx / 2f

        return slots.map { slot ->
            val lPad = if (slot.left <= 0.001f) 0f else halfGap
            val tPad = if (slot.top <= 0.001f) 0f else halfGap
            val rPad = if (slot.right >= 0.999f) 0f else halfGap
            val bPad = if (slot.bottom >= 0.999f) 0f else halfGap

            val l = (outerPad + slot.left * innerW + lPad).roundToInt()
            val t = (outerPad + slot.top * innerH + tPad).roundToInt()
            val r = (outerPad + slot.right * innerW - rPad).roundToInt().coerceAtLeast(l + 1)
            val b = (outerPad + slot.bottom * innerH - bPad).roundToInt().coerceAtLeast(t + 1)
            PixelRect(l, t, r, b)
        }
    }

    fun computeStitchLayout(
        sourceDimensions: List<Pair<Int, Int>>,
        orientation: StitchOrientation,
        spacingPx: Int,
        targetCrossSizePx: Int = 1200,
        maxTotalMainSizePx: Int = 11500,
    ): StitchLayoutResult {
        if (sourceDimensions.isEmpty()) return StitchLayoutResult(1, 1, emptyList())
        val safeTargetCross = targetCrossSizePx.coerceAtLeast(120)
        val gap = spacingPx.coerceAtLeast(0)

        if (orientation == StitchOrientation.VERTICAL) {
            val rawHeights = sourceDimensions.map { (w, h) ->
                val sw = w.coerceAtLeast(1)
                val sh = h.coerceAtLeast(1)
                ((safeTargetCross.toFloat() / sw.toFloat()) * sh.toFloat()).roundToInt().coerceAtLeast(32)
            }
            val totalGapSpace = gap * (sourceDimensions.size + 1)
            val rawTotalH = rawHeights.sum() + totalGapSpace
            val scaleDown = if (rawTotalH > maxTotalMainSizePx) {
                (maxTotalMainSizePx - totalGapSpace).coerceAtLeast(200).toFloat() /
                    rawHeights.sum().coerceAtLeast(1).toFloat()
            } else {
                1f
            }
            val finalCrossW = (safeTargetCross * scaleDown).roundToInt().coerceAtLeast(120)
            var cursorY = gap
            val rects = rawHeights.map { rh ->
                val scaledH = (rh * scaleDown).roundToInt().coerceAtLeast(24)
                val rect = PixelRect(left = gap, top = cursorY, right = gap + finalCrossW, bottom = cursorY + scaledH)
                cursorY += scaledH + gap
                rect
            }
            return StitchLayoutResult(
                totalWidth = finalCrossW + gap * 2,
                totalHeight = max(1, cursorY),
                segmentRects = rects,
            )
        } else {
            val rawWidths = sourceDimensions.map { (w, h) ->
                val sw = w.coerceAtLeast(1)
                val sh = h.coerceAtLeast(1)
                ((safeTargetCross.toFloat() / sh.toFloat()) * sw.toFloat()).roundToInt().coerceAtLeast(32)
            }
            val totalGapSpace = gap * (sourceDimensions.size + 1)
            val rawTotalW = rawWidths.sum() + totalGapSpace
            val scaleDown = if (rawTotalW > maxTotalMainSizePx) {
                (maxTotalMainSizePx - totalGapSpace).coerceAtLeast(200).toFloat() /
                    rawWidths.sum().coerceAtLeast(1).toFloat()
            } else {
                1f
            }
            val finalCrossH = (safeTargetCross * scaleDown).roundToInt().coerceAtLeast(120)
            var cursorX = gap
            val rects = rawWidths.map { rw ->
                val scaledW = (rw * scaleDown).roundToInt().coerceAtLeast(24)
                val rect = PixelRect(left = cursorX, top = gap, right = cursorX + scaledW, bottom = gap + finalCrossH)
                cursorX += scaledW + gap
                rect
            }
            return StitchLayoutResult(
                totalWidth = max(1, cursorX),
                totalHeight = finalCrossH + gap * 2,
                segmentRects = rects,
            )
        }
    }

    private fun evenColumns(n: Int): List<CollageSlot> =
        (0 until n).map { i -> CollageSlot(i.toFloat() / n, 0f, (i + 1).toFloat() / n, 1f) }

    private fun rowBand(cols: Int, top: Float, bottom: Float): List<CollageSlot> =
        (0 until cols).map { c -> CollageSlot(c.toFloat() / cols, top, (c + 1).toFloat() / cols, bottom) }

    private fun columnBand(rows: Int, left: Float, right: Float): List<CollageSlot> =
        (0 until rows).map { r -> CollageSlot(left, r.toFloat() / rows, right, (r + 1).toFloat() / rows) }

    private fun gridSlots(cols: Int, rows: Int): List<CollageSlot> = buildList(cols * rows) {
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                add(
                    CollageSlot(
                        left = c.toFloat() / cols,
                        top = r.toFloat() / rows,
                        right = (c + 1).toFloat() / cols,
                        bottom = (r + 1).toFloat() / rows,
                    ),
                )
            }
        }
    }
}
