package io.github.wg2038.qinggallery.domain.usecase

import kotlin.math.abs

/**
 * Immutable 2D zoom & pan transform state for full-screen media inspection.
 */
data class ViewerTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    val isZoomed: Boolean
        get() = scale > 1.02f
}

/**
 * Result of applying a single-finger pan delta, explicitly indicating whether horizontal
 * motion was consumed by the image pan or yielded to the parent `HorizontalPager`.
 */
data class PanResult(
    val transform: ViewerTransform,
    val consumedHorizontal: Boolean,
    val consumedVertical: Boolean,
)

/**
 * Pure deterministic math for pinch-zoom, double-tap focus zoom, zoomed pan with automatic
 * boundary handoff to `HorizontalPager`, and drag-to-dismiss visual interpolation.
 */
object ViewerGestureMath {

    const val MIN_SCALE = 1f
    const val MAX_SCALE = 4f
    const val DOUBLE_TAP_ZOOM = 2.5f

    fun maxOffsets(
        scale: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): Pair<Float, Float> {
        val maxX = ((viewportWidth * scale - viewportWidth) / 2f).coerceAtLeast(0f)
        val maxY = ((viewportHeight * scale - viewportHeight) / 2f).coerceAtLeast(0f)
        return maxX to maxY
    }

    fun clamp(
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): ViewerTransform {
        val clampedScale = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        if (clampedScale <= 1.001f) {
            return ViewerTransform(scale = 1f, offsetX = 0f, offsetY = 0f)
        }
        val (maxX, maxY) = maxOffsets(clampedScale, viewportWidth, viewportHeight)
        return ViewerTransform(
            scale = clampedScale,
            offsetX = offsetX.coerceIn(-maxX, maxX),
            offsetY = offsetY.coerceIn(-maxY, maxY),
        )
    }

    fun onDoubleTap(
        current: ViewerTransform,
        tapX: Float,
        tapY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        targetScale: Float = DOUBLE_TAP_ZOOM,
    ): ViewerTransform {
        if (current.isZoomed) {
            return ViewerTransform()
        }
        val cx = tapX - viewportWidth / 2f
        val cy = tapY - viewportHeight / 2f
        val scaleFactor = targetScale - 1f
        return clamp(
            scale = targetScale,
            offsetX = -cx * scaleFactor,
            offsetY = -cy * scaleFactor,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )
    }

    fun onPinchZoom(
        current: ViewerTransform,
        zoomFactor: Float,
        panDx: Float,
        panDy: Float,
        centroidX: Float,
        centroidY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): ViewerTransform {
        if (zoomFactor <= 0f || zoomFactor.isNaN()) return current
        val nextScale = (current.scale * zoomFactor).coerceIn(MIN_SCALE, MAX_SCALE)
        if (nextScale <= 1.001f) {
            return ViewerTransform()
        }
        val actualZoom = nextScale / current.scale
        val cx = centroidX - viewportWidth / 2f
        val cy = centroidY - viewportHeight / 2f
        val nextX = (current.offsetX - cx) * actualZoom + cx + panDx
        val nextY = (current.offsetY - cy) * actualZoom + cy + panDy
        return clamp(
            scale = nextScale,
            offsetX = nextX,
            offsetY = nextY,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )
    }

    /**
     * Applies a single-finger drag delta when zoomed in.
     * When horizontal pan reaches the zoomed image's left or right edge and the user drags outward,
     * [PanResult.consumedHorizontal] returns `false` so `HorizontalPager` seamlessly pages.
     */
    fun onZoomedPan(
        current: ViewerTransform,
        panDx: Float,
        panDy: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): PanResult {
        if (!current.isZoomed) {
            return PanResult(
                transform = current,
                consumedHorizontal = false,
                consumedVertical = false,
            )
        }
        val (maxX, maxY) = maxOffsets(current.scale, viewportWidth, viewportHeight)
        val atLeftEdge = current.offsetX >= maxX - 0.5f && panDx > 0f
        val atRightEdge = current.offsetX <= -maxX + 0.5f && panDx < 0f
        val isMostlyHorizontal = abs(panDx) >= abs(panDy) * 0.85f

        if ((atLeftEdge || atRightEdge) && isMostlyHorizontal) {
            return PanResult(
                transform = current,
                consumedHorizontal = false,
                consumedVertical = false,
            )
        }

        val next = clamp(
            scale = current.scale,
            offsetX = current.offsetX + panDx,
            offsetY = current.offsetY + panDy,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )

        val movedX = abs(next.offsetX - current.offsetX) > 0.01f
        val movedY = abs(next.offsetY - current.offsetY) > 0.01f
        return PanResult(
            transform = next,
            consumedHorizontal = movedX || !(atLeftEdge || atRightEdge),
            consumedVertical = movedY || maxY > 0f,
        )
    }
}

/**
 * Computes live visual scale, rounded corners, and backdrop opacity during drag-to-dismiss.
 */
data class DragDismissVisuals(
    val progress: Float,
    val contentScale: Float,
    val backdropAlpha: Float,
    val cornerRadiusDp: Float,
)

object DragDismissMath {

    fun visualsForOffset(
        dragOffsetY: Float,
        thresholdPx: Float,
    ): DragDismissVisuals {
        val safeThreshold = thresholdPx.coerceAtLeast(1f)
        val progress = (dragOffsetY.coerceAtLeast(0f) / safeThreshold).coerceIn(0f, 1f)
        return DragDismissVisuals(
            progress = progress,
            contentScale = 1f - progress * 0.28f,
            backdropAlpha = (1f - progress * 0.82f).coerceIn(0.18f, 1f),
            cornerRadiusDp = progress * 28f,
        )
    }

    fun shouldDismiss(
        dragOffsetY: Float,
        velocityY: Float,
        thresholdPx: Float,
    ): Boolean = dragOffsetY > thresholdPx || (dragOffsetY > thresholdPx * 0.35f && velocityY > 950f)
}

/**
 * Symmetric upward-swipe gesture helper for opening the EXIF Info Sheet from the 1x viewer state.
 */
object ExifSwipeMath {

    fun dampedLiftOffsetY(
        rawDragY: Float,
        maxLiftPx: Float,
    ): Float {
        if (rawDragY >= 0f || maxLiftPx <= 0f) return 0f
        return -((-rawDragY) * 0.28f).coerceAtMost(maxLiftPx)
    }

    fun shouldOpenExif(
        dragOffsetY: Float,
        velocityY: Float,
        thresholdPx: Float,
    ): Boolean {
        val upwardDistance = (-dragOffsetY).coerceAtLeast(0f)
        val upwardVelocity = (-velocityY).coerceAtLeast(0f)
        return upwardDistance > thresholdPx ||
            (upwardDistance > thresholdPx * 0.4f && upwardVelocity > 900f)
    }
}
