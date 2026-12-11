package io.github.wg2038.qinggallery.domain.usecase

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class RegionRequestSpec(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val sampleSize: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isValid: Boolean get() = width > 0 && height > 0
}

/**
 * Pure viewport-to-image-pixel region calculator for `BitmapRegionDecoder` high-resolution
 * zooming, including inverse mapping across EXIF orientations (`0`, `90`, `180`, `270`).
 */
object TileRegionCalculator {

    const val MAX_TILE_EDGE_PX = 4096

    fun calculateSampleSize(
        regionWidth: Int,
        regionHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ): Int {
        if (regionWidth <= 0 || regionHeight <= 0 || viewportWidth <= 0 || viewportHeight <= 0) {
            return 1
        }
        val maxEdge = max(regionWidth, regionHeight)
        var sample = 1
        while (sample <= Int.MAX_VALUE / 2 &&
            sample < maxEdge &&
            (((regionWidth / (sample * 2)) >= viewportWidth &&
                (regionHeight / (sample * 2)) >= viewportHeight) ||
                (maxEdge / sample) > MAX_TILE_EDGE_PX)
        ) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    /**
     * Computes the visible rectangle in oriented (displayed) image pixel coordinates `[0..displayW, 0..displayH]`,
     * expanded slightly by [paddingRatio] to avoid visible tile edges during panning.
     */
    fun computeDisplayedRegion(
        transform: ViewerTransform,
        viewportWidth: Float,
        viewportHeight: Float,
        displayImageWidth: Int,
        displayImageHeight: Int,
        paddingRatio: Float = 0.18f,
    ): RegionRequestSpec? {
        if (!transform.isZoomed ||
            viewportWidth <= 1f ||
            viewportHeight <= 1f ||
            displayImageWidth <= 0 ||
            displayImageHeight <= 0
        ) {
            return null
        }

        // Fit-center base rect at scale = 1f
        val imageAspect = displayImageWidth.toFloat() / displayImageHeight.toFloat()
        val viewAspect = viewportWidth / viewportHeight
        val fittedWidth: Float
        val fittedHeight: Float
        if (imageAspect > viewAspect) {
            fittedWidth = viewportWidth
            fittedHeight = viewportWidth / imageAspect
        } else {
            fittedHeight = viewportHeight
            fittedWidth = viewportHeight * imageAspect
        }

        val scaledW = fittedWidth * transform.scale
        val scaledH = fittedHeight * transform.scale
        val imageLeftInView = (viewportWidth - scaledW) / 2f + transform.offsetX
        val imageTopInView = (viewportHeight - scaledH) / 2f + transform.offsetY

        val visLeftNorm = ((0f - imageLeftInView) / scaledW).coerceIn(0f, 1f)
        val visTopNorm = ((0f - imageTopInView) / scaledH).coerceIn(0f, 1f)
        val visRightNorm = ((viewportWidth - imageLeftInView) / scaledW).coerceIn(0f, 1f)
        val visBottomNorm = ((viewportHeight - imageTopInView) / scaledH).coerceIn(0f, 1f)

        if (visRightNorm <= visLeftNorm || visBottomNorm <= visTopNorm) return null

        val padX = (visRightNorm - visLeftNorm) * paddingRatio
        val padY = (visBottomNorm - visTopNorm) * paddingRatio

        val leftPx = floor(((visLeftNorm - padX).coerceIn(0f, 1f)) * displayImageWidth).toInt()
        val topPx = floor(((visTopNorm - padY).coerceIn(0f, 1f)) * displayImageHeight).toInt()
        val rightPx = ceil(((visRightNorm + padX).coerceIn(0f, 1f)) * displayImageWidth).toInt()
            .coerceAtMost(displayImageWidth)
        val bottomPx = ceil(((visBottomNorm + padY).coerceIn(0f, 1f)) * displayImageHeight).toInt()
            .coerceAtMost(displayImageHeight)

        if (rightPx <= leftPx || bottomPx <= topPx) return null

        val sample = calculateSampleSize(
            regionWidth = rightPx - leftPx,
            regionHeight = bottomPx - topPx,
            viewportWidth = viewportWidth.toInt(),
            viewportHeight = viewportHeight.toInt(),
        )
        return RegionRequestSpec(
            left = max(0, leftPx),
            top = max(0, topPx),
            right = min(displayImageWidth, rightPx),
            bottom = min(displayImageHeight, bottomPx),
            sampleSize = sample,
        )
    }

    /**
     * Maps a displayed-orientation region back into raw unrotated decoder coordinates
     * for `BitmapRegionDecoder.decodeRegion`.
     *
     * Android EXIF orientation decomposes into horizontal flip (when [isFlipped] is true)
     * followed by clockwise rotation by [rotationDegrees], so the inverse undoes rotation
     * first and horizontal flip second.
     */
    fun mapDisplayedRectToRaw(
        displayed: RegionRequestSpec,
        rawWidth: Int,
        rawHeight: Int,
        rotationDegrees: Int,
        isFlipped: Boolean = false,
    ): RegionRequestSpec {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        val unrotated = when (normRot) {
            90 -> RegionRequestSpec(
                left = displayed.top.coerceIn(0, rawWidth),
                top = (rawHeight - displayed.right).coerceIn(0, rawHeight),
                right = displayed.bottom.coerceIn(0, rawWidth),
                bottom = (rawHeight - displayed.left).coerceIn(0, rawHeight),
                sampleSize = displayed.sampleSize,
            )

            180 -> RegionRequestSpec(
                left = (rawWidth - displayed.right).coerceIn(0, rawWidth),
                top = (rawHeight - displayed.bottom).coerceIn(0, rawHeight),
                right = (rawWidth - displayed.left).coerceIn(0, rawWidth),
                bottom = (rawHeight - displayed.top).coerceIn(0, rawHeight),
                sampleSize = displayed.sampleSize,
            )

            270 -> RegionRequestSpec(
                left = (rawWidth - displayed.bottom).coerceIn(0, rawWidth),
                top = displayed.left.coerceIn(0, rawHeight),
                right = (rawWidth - displayed.top).coerceIn(0, rawWidth),
                bottom = displayed.right.coerceIn(0, rawHeight),
                sampleSize = displayed.sampleSize,
            )

            else -> displayed
        }
        if (!isFlipped) return unrotated
        return RegionRequestSpec(
            left = (rawWidth - unrotated.right).coerceIn(0, rawWidth),
            top = unrotated.top,
            right = (rawWidth - unrotated.left).coerceIn(0, rawWidth),
            bottom = unrotated.bottom,
            sampleSize = unrotated.sampleSize,
        )
    }
}
