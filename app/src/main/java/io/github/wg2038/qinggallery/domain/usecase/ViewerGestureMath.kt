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
        get() = scale > ViewerGestureMath.ZOOMED_THRESHOLD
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
    const val ZOOMED_THRESHOLD = 1.05f
    const val PINCH_ZOOM_MIN_FRAME_RATIO = 0.85f
    const val PINCH_ZOOM_MAX_FRAME_RATIO = 1.18f
    const val PINCH_SNAP_RESET_MAX_SCALE = 1.12f

    /**
     * Computes a bounded per-frame pinch zoom ratio from previous and current finger spans.
     * Guards against near-zero denominators when fingers start or pinch close together, and
     * clamps each frame's ratio to [[minFrameRatio], [maxFrameRatio]].
     */
    fun computeSafePinchZoom(
        previousSpan: Float,
        currentSpan: Float,
        minSpanPx: Float,
        minFrameRatio: Float = PINCH_ZOOM_MIN_FRAME_RATIO,
        maxFrameRatio: Float = PINCH_ZOOM_MAX_FRAME_RATIO,
    ): Float {
        if (!previousSpan.isFinite() ||
            !currentSpan.isFinite() ||
            !minSpanPx.isFinite() ||
            previousSpan <= 0f ||
            currentSpan <= 0f
        ) {
            return 1f
        }
        val safeMinSpan = minSpanPx.coerceAtLeast(1f)
        if (previousSpan < safeMinSpan && currentSpan < safeMinSpan) {
            return 1f
        }
        val safePrev = maxOf(previousSpan, safeMinSpan)
        val safeCurr = maxOf(currentSpan, safeMinSpan)
        val ratio = safeCurr / safePrev
        if (!ratio.isFinite() || ratio <= 0f) return 1f
        return ratio.coerceIn(minFrameRatio, maxFrameRatio)
    }

    private fun resolveFittedSize(
        viewportWidth: Float,
        viewportHeight: Float,
        mediaWidth: Float,
        mediaHeight: Float,
    ): HeroBoundsRect {
        val safeVw = viewportWidth.coerceAtLeast(1f)
        val safeVh = viewportHeight.coerceAtLeast(1f)
        return if (mediaWidth > 0f && mediaHeight > 0f) {
            HeroBoundsMath.computeFittedBounds(
                viewportWidth = safeVw,
                viewportHeight = safeVh,
                mediaWidth = mediaWidth,
                mediaHeight = mediaHeight,
            )
        } else {
            HeroBoundsRect(0f, 0f, safeVw, safeVh)
        }
    }

    fun maxOffsets(
        scale: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        mediaWidth: Float = 0f,
        mediaHeight: Float = 0f,
    ): Pair<Float, Float> {
        val fitted = resolveFittedSize(viewportWidth, viewportHeight, mediaWidth, mediaHeight)
        val maxX = ((fitted.width * scale - viewportWidth) / 2f).coerceAtLeast(0f)
        val maxY = ((fitted.height * scale - viewportHeight) / 2f).coerceAtLeast(0f)
        return maxX to maxY
    }

    fun clamp(
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        mediaWidth: Float = 0f,
        mediaHeight: Float = 0f,
    ): ViewerTransform {
        val safeScale = if (scale.isFinite() && scale > 0f) scale else 1f
        val clampedScale = safeScale.coerceIn(MIN_SCALE, MAX_SCALE)
        if (clampedScale <= 1.001f) {
            return ViewerTransform(scale = 1f, offsetX = 0f, offsetY = 0f)
        }
        val (maxX, maxY) = maxOffsets(
            scale = clampedScale,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            mediaWidth = mediaWidth,
            mediaHeight = mediaHeight,
        )
        val safeOffsetX = if (offsetX.isFinite()) offsetX else 0f
        val safeOffsetY = if (offsetY.isFinite()) offsetY else 0f
        return ViewerTransform(
            scale = clampedScale,
            offsetX = safeOffsetX.coerceIn(-maxX, maxX),
            offsetY = safeOffsetY.coerceIn(-maxY, maxY),
        )
    }

    fun onDoubleTap(
        current: ViewerTransform,
        tapX: Float,
        tapY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        targetScale: Float = DOUBLE_TAP_ZOOM,
        mediaWidth: Float = 0f,
        mediaHeight: Float = 0f,
    ): ViewerTransform {
        if (current.isZoomed) {
            return ViewerTransform()
        }
        val fitted = resolveFittedSize(viewportWidth, viewportHeight, mediaWidth, mediaHeight)
        val clampedTapX = tapX.coerceIn(fitted.left, fitted.right)
        val clampedTapY = tapY.coerceIn(fitted.top, fitted.bottom)
        val cx = clampedTapX - viewportWidth / 2f
        val cy = clampedTapY - viewportHeight / 2f
        return clamp(
            scale = targetScale,
            offsetX = -cx * targetScale,
            offsetY = -cy * targetScale,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            mediaWidth = mediaWidth,
            mediaHeight = mediaHeight,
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
        mediaWidth: Float = 0f,
        mediaHeight: Float = 0f,
    ): ViewerTransform {
        if (current.scale <= 0f ||
            !current.scale.isFinite() ||
            !zoomFactor.isFinite() ||
            zoomFactor <= 0f ||
            !centroidX.isFinite() ||
            !centroidY.isFinite() ||
            !panDx.isFinite() ||
            !panDy.isFinite()
        ) {
            return if (current.scale.isFinite() && current.scale > 0f &&
                current.offsetX.isFinite() && current.offsetY.isFinite()
            ) {
                current
            } else {
                ViewerTransform()
            }
        }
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
            mediaWidth = mediaWidth,
            mediaHeight = mediaHeight,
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
        mediaWidth: Float = 0f,
        mediaHeight: Float = 0f,
    ): PanResult {
        if (!current.isZoomed) {
            return PanResult(
                transform = current,
                consumedHorizontal = false,
                consumedVertical = false,
            )
        }
        val (maxX, _) = maxOffsets(
            scale = current.scale,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            mediaWidth = mediaWidth,
            mediaHeight = mediaHeight,
        )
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
            mediaWidth = mediaWidth,
            mediaHeight = mediaHeight,
        )

        val movedX = abs(next.offsetX - current.offsetX) > 0.01f
        val movedY = abs(next.offsetY - current.offsetY) > 0.01f
        return PanResult(
            transform = next,
            consumedHorizontal = movedX || (!atLeftEdge && !atRightEdge && maxX > 0f && abs(panDx) > 0.01f),
            consumedVertical = movedY,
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

data class WallpaperTransformState(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

/**
 * Pure deterministic cover-fit zoom, clamped pan, and normalized crop calculation for
 * the in-app screen-aspect wallpaper framing preview.
 */
object WallpaperCropMath {

    const val MIN_SCALE = 1f
    const val MAX_SCALE = 4f

    fun baseCoverScale(
        imageWidth: Float,
        imageHeight: Float,
        frameWidth: Float,
        frameHeight: Float,
    ): Float {
        if (!imageWidth.isFinite() || !imageHeight.isFinite() ||
            !frameWidth.isFinite() || !frameHeight.isFinite() ||
            imageWidth <= 0f || imageHeight <= 0f || frameWidth <= 0f || frameHeight <= 0f
        ) {
            return 1f
        }
        val scale = maxOf(frameWidth / imageWidth, frameHeight / imageHeight)
        return if (scale.isFinite() && scale > 0f) scale else 1f
    }

    fun maxOffsets(
        imageWidth: Float,
        imageHeight: Float,
        frameWidth: Float,
        frameHeight: Float,
        userScale: Float,
    ): Pair<Float, Float> {
        if (!imageWidth.isFinite() || !imageHeight.isFinite() ||
            !frameWidth.isFinite() || !frameHeight.isFinite() ||
            imageWidth <= 0f || imageHeight <= 0f || frameWidth <= 0f || frameHeight <= 0f
        ) {
            return 0f to 0f
        }
        val safeScale = if (userScale.isFinite()) userScale.coerceIn(MIN_SCALE, MAX_SCALE) else 1f
        val totalScale = baseCoverScale(imageWidth, imageHeight, frameWidth, frameHeight) * safeScale
        val displayedW = imageWidth * totalScale
        val displayedH = imageHeight * totalScale
        if (!displayedW.isFinite() || !displayedH.isFinite()) {
            return 0f to 0f
        }
        val maxX = ((displayedW - frameWidth) / 2f).coerceAtLeast(0f)
        val maxY = ((displayedH - frameHeight) / 2f).coerceAtLeast(0f)
        return (if (maxX.isFinite()) maxX else 0f) to (if (maxY.isFinite()) maxY else 0f)
    }

    fun applyGesture(
        current: WallpaperTransformState,
        zoomFactor: Float,
        panDx: Float,
        panDy: Float,
        imageWidth: Float,
        imageHeight: Float,
        frameWidth: Float,
        frameHeight: Float,
    ): WallpaperTransformState {
        val safeCurrentScale = if (current.scale.isFinite() && current.scale > 0f) current.scale else 1f
        val safeCurrentOffsetX = if (current.offsetX.isFinite()) current.offsetX else 0f
        val safeCurrentOffsetY = if (current.offsetY.isFinite()) current.offsetY else 0f
        val safeZoom = if (zoomFactor.isFinite() && zoomFactor > 0f) zoomFactor else 1f
        val safePanDx = if (panDx.isFinite()) panDx else 0f
        val safePanDy = if (panDy.isFinite()) panDy else 0f
        val nextScale = (safeCurrentScale * safeZoom).coerceIn(MIN_SCALE, MAX_SCALE)
        val actualZoom = nextScale / safeCurrentScale
        val rawX = safeCurrentOffsetX * actualZoom + safePanDx
        val rawY = safeCurrentOffsetY * actualZoom + safePanDy
        val (maxX, maxY) = maxOffsets(imageWidth, imageHeight, frameWidth, frameHeight, nextScale)
        val safeRawX = if (rawX.isFinite()) rawX else 0f
        val safeRawY = if (rawY.isFinite()) rawY else 0f
        return WallpaperTransformState(
            scale = nextScale,
            offsetX = safeRawX.coerceIn(-maxX, maxX),
            offsetY = safeRawY.coerceIn(-maxY, maxY),
        )
    }

    fun computeNormalizedCrop(
        imageWidth: Float,
        imageHeight: Float,
        frameWidth: Float,
        frameHeight: Float,
        transform: WallpaperTransformState,
    ): NormalizedCropRect {
        if (!imageWidth.isFinite() || !imageHeight.isFinite() ||
            !frameWidth.isFinite() || !frameHeight.isFinite() ||
            imageWidth <= 0f || imageHeight <= 0f || frameWidth <= 0f || frameHeight <= 0f
        ) {
            return NormalizedCropRect(0f, 0f, 1f, 1f)
        }
        val safeScale = if (transform.scale.isFinite()) {
            transform.scale.coerceIn(MIN_SCALE, MAX_SCALE)
        } else {
            1f
        }
        val totalScale = baseCoverScale(imageWidth, imageHeight, frameWidth, frameHeight) * safeScale
        val displayedW = imageWidth * totalScale
        val displayedH = imageHeight * totalScale
        if (!displayedW.isFinite() || !displayedH.isFinite() || displayedW <= 0f || displayedH <= 0f) {
            return NormalizedCropRect(0f, 0f, 1f, 1f)
        }
        val (maxX, maxY) = maxOffsets(imageWidth, imageHeight, frameWidth, frameHeight, safeScale)
        val rawOffsetX = if (transform.offsetX.isFinite()) transform.offsetX else 0f
        val rawOffsetY = if (transform.offsetY.isFinite()) transform.offsetY else 0f
        val offsetX = rawOffsetX.coerceIn(-maxX, maxX)
        val offsetY = rawOffsetY.coerceIn(-maxY, maxY)
        val imgLeftInFrame = frameWidth / 2f + offsetX - displayedW / 2f
        val imgTopInFrame = frameHeight / 2f + offsetY - displayedH / 2f
        val left = ((0f - imgLeftInFrame) / displayedW).coerceIn(0f, 1f)
        val top = ((0f - imgTopInFrame) / displayedH).coerceIn(0f, 1f)
        val right = ((frameWidth - imgLeftInFrame) / displayedW).coerceIn(left, 1f)
        val bottom = ((frameHeight - imgTopInFrame) / displayedH).coerceIn(top, 1f)
        if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) {
            return NormalizedCropRect(0f, 0f, 1f, 1f)
        }
        return NormalizedCropRect(left = left, top = top, right = right, bottom = bottom)
    }

    fun calculateSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
        var sample = 1
        while (srcWidth / (sample * 2) >= reqWidth && srcHeight / (sample * 2) >= reqHeight) {
            sample *= 2
        }
        return sample
    }

    fun resolveTargetDecodeSize(
        screenWidth: Int,
        screenHeight: Int,
        crop: NormalizedCropRect,
    ): Pair<Int, Int> {
        val safeW = screenWidth.coerceAtLeast(1)
        val safeH = screenHeight.coerceAtLeast(1)
        val cropWFraction = (crop.right - crop.left).coerceAtLeast(0.15f)
        val cropHFraction = (crop.bottom - crop.top).coerceAtLeast(0.15f)
        val reqW = (safeW / cropWFraction).toInt().coerceIn(safeW, 4096)
        val reqH = (safeH / cropHFraction).toInt().coerceIn(safeH, 4096)
        return reqW to reqH
    }
}

/**
 * Pure screen-space rectangle used for Hero shared-bounds geometry calculations.
 */
data class HeroBoundsRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Target center-offset and uniform cover scale aligning a fitted fullscreen media item
 * with a thumbnail tile in the underlying grid.
 */
data class HeroTargetTransform(
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
)

/**
 * Deterministic hero shared-bounds geometry math bridging `ContentScale.Fit` fullscreen media
 * and `ContentScale.Crop` square grid thumbnails without aspect distortion.
 */
object HeroBoundsMath {

    fun computeFittedBounds(
        viewportWidth: Float,
        viewportHeight: Float,
        mediaWidth: Float,
        mediaHeight: Float,
    ): HeroBoundsRect {
        val safeVw = viewportWidth.coerceAtLeast(1f)
        val safeVh = viewportHeight.coerceAtLeast(1f)
        val imgAspect = if (mediaWidth > 0f && mediaHeight > 0f) {
            mediaWidth / mediaHeight
        } else {
            1f
        }
        val viewAspect = safeVw / safeVh
        val fitW: Float
        val fitH: Float
        if (imgAspect > viewAspect) {
            fitW = safeVw
            fitH = safeVw / imgAspect
        } else {
            fitH = safeVh
            fitW = safeVh * imgAspect
        }
        val left = (safeVw - fitW) / 2f
        val top = (safeVh - fitH) / 2f
        return HeroBoundsRect(
            left = left,
            top = top,
            right = left + fitW,
            bottom = top + fitH,
        )
    }

    fun computeTargetTransform(
        fittedBounds: HeroBoundsRect,
        viewportWidth: Float,
        viewportHeight: Float,
        targetRect: HeroBoundsRect,
    ): HeroTargetTransform {
        val safeFitW = fittedBounds.width.coerceAtLeast(1f)
        val safeFitH = fittedBounds.height.coerceAtLeast(1f)
        val targetScale = maxOf(
            targetRect.width / safeFitW,
            targetRect.height / safeFitH,
        ).coerceAtLeast(0.01f)
        return HeroTargetTransform(
            scale = targetScale,
            translationX = targetRect.centerX - viewportWidth / 2f,
            translationY = targetRect.centerY - viewportHeight / 2f,
        )
    }

    fun computeCurrentScreenClipRect(
        fittedBounds: HeroBoundsRect,
        viewportWidth: Float,
        viewportHeight: Float,
        scale: Float,
        translationX: Float,
        translationY: Float,
    ): HeroBoundsRect {
        val centerX = viewportWidth / 2f + translationX
        val centerY = viewportHeight / 2f + translationY
        val halfW = (fittedBounds.width * scale) / 2f
        val halfH = (fittedBounds.height * scale) / 2f
        val raw = HeroBoundsRect(
            left = centerX - halfW,
            top = centerY - halfH,
            right = centerX + halfW,
            bottom = centerY + halfH,
        )
        if (scale <= 1.02f) {
            return raw
        }
        val clampedLeft = raw.left.coerceIn(0f, viewportWidth)
        val clampedTop = raw.top.coerceIn(0f, viewportHeight)
        val clampedRight = raw.right.coerceIn(clampedLeft, viewportWidth)
        val clampedBottom = raw.bottom.coerceIn(clampedTop, viewportHeight)
        return if (clampedRight - clampedLeft >= 1f && clampedBottom - clampedTop >= 1f) {
            HeroBoundsRect(clampedLeft, clampedTop, clampedRight, clampedBottom)
        } else {
            HeroBoundsRect(0f, 0f, viewportWidth, viewportHeight)
        }
    }
}
