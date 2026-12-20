package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerGestureMathTest {

    @Test
    fun `double tap toggles between 1x and 2_5x clamped inside viewport`() {
        val zoomed = ViewerGestureMath.onDoubleTap(
            current = ViewerTransform(),
            tapX = 900f,
            tapY = 1600f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )

        assertTrue(zoomed.isZoomed)
        assertEquals(2.5f, zoomed.scale, 0.001f)
        // maxX = (2500 - 1000) / 2 = 750
        assertTrue(zoomed.offsetX in -750f..750f)
        assertTrue(zoomed.offsetY in -1500f..1500f)

        val reset = ViewerGestureMath.onDoubleTap(
            current = zoomed,
            tapX = 500f,
            tapY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )

        assertFalse(reset.isZoomed)
        assertEquals(1f, reset.scale, 0.001f)
        assertEquals(0f, reset.offsetX, 0.001f)
        assertEquals(0f, reset.offsetY, 0.001f)
    }

    @Test
    fun `zoomed pan consumes inside bounds and keeps ownership at left or right edge`() {
        val zoomedAtLeftEdge = ViewerTransform(
            scale = 2f,
            offsetX = 500f, // maxX for width=1000, scale=2 is 500
            offsetY = 0f,
        )

        // Dragging right (dx > 0) while already at left edge stays consumed and clamped
        val edgeRight = ViewerGestureMath.onZoomedPan(
            current = zoomedAtLeftEdge,
            panDx = 30f,
            panDy = 2f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertTrue(edgeRight.consumedHorizontal)
        assertEquals(500f, edgeRight.transform.offsetX, 0.001f)

        // Dragging left (dx < 0) moves inward and is consumed by pan
        val inwardLeft = ViewerGestureMath.onZoomedPan(
            current = zoomedAtLeftEdge,
            panDx = -40f,
            panDy = 0f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertTrue(inwardLeft.consumedHorizontal)
        assertFalse(inwardLeft.consumedVertical)
        assertEquals(460f, inwardLeft.transform.offsetX, 0.001f)
    }

    @Test
    fun `double tap centers focus within actual fitted media bounds and keeps unoverflowed axis centered`() {
        // 4:3 landscape image (4000x3000) in 1080x2400 viewport -> fitted size is 1080x810.
        // At 2.5x scale: fittedW*2.5 = 2700 (>1080, maxX=810), fittedH*2.5 = 2025 (<2400, maxY=0).
        val landscapeCentered = ViewerGestureMath.onDoubleTap(
            current = ViewerTransform(),
            tapX = 700f, // 160px right of center
            tapY = 900f, // 300px above center (still inside image)
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            mediaWidth = 4000f,
            mediaHeight = 3000f,
        )
        assertEquals(2.5f, landscapeCentered.scale, 0.001f)
        // Tapped point (+160) should be pulled cleanly to screen center: -160 * 2.5 = -400
        assertEquals(-400f, landscapeCentered.offsetX, 0.01f)
        // Vertical axis still fits inside 2400px viewport -> must remain strictly centered (0f)
        assertEquals(0f, landscapeCentered.offsetY, 0.001f)

        // Tapping in black letterbox bar outside portrait image clamps focus to image edge rather than overshooting
        // 9:32 ultra-tall image (900x3200) in 1080x2400 viewport -> fitted size 675x2400, left=202.5, right=877.5
        // At 2.5x: fittedW*2.5 = 1687.5 -> maxX = (1687.5 - 1080) / 2 = 303.75
        val tallEdgeTap = ViewerGestureMath.onDoubleTap(
            current = ViewerTransform(),
            tapX = 40f, // inside left black bar
            tapY = 1200f,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            mediaWidth = 900f,
            mediaHeight = 3200f,
        )
        assertEquals(303.75f, tallEdgeTap.offsetX, 0.01f)
        assertEquals(0f, tallEdgeTap.offsetY, 0.01f)
    }

    @Test
    fun `zoomed pan at edge still consumes horizontal drag so pager never peeks`() {
        // Portrait image 1000x2000 in 1080x2400 -> fitted 1080x2160.
        // At 2x scale: maxX = 540, maxY = (4320 - 2400)/2 = 960 (> 0!).
        val atRightEdge = ViewerTransform(scale = 2f, offsetX = -540f, offsetY = 0f)
        val swipeNext = ViewerGestureMath.onZoomedPan(
            current = atRightEdge,
            panDx = -25f,
            panDy = 4f,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            mediaWidth = 1000f,
            mediaHeight = 2000f,
        )
        assertTrue(swipeNext.consumedHorizontal)
        assertEquals(-540f, swipeNext.transform.offsetX, 0.001f)

        // At top-right corner with diagonal drag that cannot move either X or Y further
        val atTopRightCorner = ViewerTransform(scale = 2f, offsetX = -540f, offsetY = 960f)
        val stuckDiagonal = ViewerGestureMath.onZoomedPan(
            current = atTopRightCorner,
            panDx = -10f,
            panDy = 20f,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            mediaWidth = 1000f,
            mediaHeight = 2000f,
        )
        assertTrue(stuckDiagonal.consumedHorizontal)
        assertTrue(stuckDiagonal.consumedVertical)
        assertEquals(-540f, stuckDiagonal.transform.offsetX, 0.001f)
        assertEquals(960f, stuckDiagonal.transform.offsetY, 0.001f)
    }

    @Test
    fun `zoomed pan leaves zero-delta tap unconsumed so double tap reset still works`() {
        val zoomed = ViewerTransform(scale = 2f, offsetX = 120f, offsetY = 30f)
        val tap = ViewerGestureMath.onZoomedPan(
            current = zoomed,
            panDx = 0f,
            panDy = 0f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertFalse(tap.consumedHorizontal)
        assertFalse(tap.consumedVertical)
        assertEquals(zoomed, tap.transform)
    }

    @Test
    fun `pinch zoom clamps to min 1x and max 4x`() {
        val overZoomed = ViewerGestureMath.onPinchZoom(
            current = ViewerTransform(scale = 3f),
            zoomFactor = 2f,
            panDx = 0f,
            panDy = 0f,
            centroidX = 500f,
            centroidY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(4f, overZoomed.scale, 0.001f)

        val underZoomed = ViewerGestureMath.onPinchZoom(
            current = ViewerTransform(scale = 1.2f, offsetX = 40f, offsetY = 20f),
            zoomFactor = 0.5f,
            panDx = 0f,
            panDy = 0f,
            centroidX = 500f,
            centroidY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(1f, underZoomed.scale, 0.001f)
        assertEquals(0f, underZoomed.offsetX, 0.001f)
    }

    @Test
    fun `drag dismiss visuals interpolate scale and backdrop alpha smoothly`() {
        val mid = DragDismissMath.visualsForOffset(dragOffsetY = 150f, thresholdPx = 300f)
        assertEquals(0.5f, mid.progress, 0.001f)
        assertEquals(0.86f, mid.contentScale, 0.001f)
        assertTrue(mid.backdropAlpha in 0.4f..0.7f)

        assertTrue(DragDismissMath.shouldDismiss(dragOffsetY = 310f, velocityY = 100f, thresholdPx = 300f))
        assertTrue(DragDismissMath.shouldDismiss(dragOffsetY = 120f, velocityY = 1200f, thresholdPx = 300f))
        assertFalse(DragDismissMath.shouldDismiss(dragOffsetY = 80f, velocityY = 200f, thresholdPx = 300f))
    }

    @Test
    fun `upward swipe math symmetrically opens exif on distance or flick and damps lift`() {
        assertTrue(ExifSwipeMath.shouldOpenExif(dragOffsetY = -180f, velocityY = -50f, thresholdPx = 160f))
        assertTrue(ExifSwipeMath.shouldOpenExif(dragOffsetY = -80f, velocityY = -1100f, thresholdPx = 160f))
        assertFalse(ExifSwipeMath.shouldOpenExif(dragOffsetY = -40f, velocityY = -200f, thresholdPx = 160f))
        assertFalse(ExifSwipeMath.shouldOpenExif(dragOffsetY = 120f, velocityY = 1000f, thresholdPx = 160f))

        assertEquals(0f, ExifSwipeMath.dampedLiftOffsetY(rawDragY = 20f, maxLiftPx = 48f), 0.001f)
        assertEquals(-28f, ExifSwipeMath.dampedLiftOffsetY(rawDragY = -100f, maxLiftPx = 48f), 0.001f)
        assertEquals(-48f, ExifSwipeMath.dampedLiftOffsetY(rawDragY = -500f, maxLiftPx = 48f), 0.001f)
    }

    @Test
    fun `wallpaper crop math computes centered cover crop, pan bounds, zoom crop, and sampling`() {
        val centered = WallpaperCropMath.computeNormalizedCrop(
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
            transform = WallpaperTransformState(),
        )
        assertEquals(0.25f, centered.left, 0.001f)
        assertEquals(0.75f, centered.right, 0.001f)
        assertEquals(0.0f, centered.top, 0.001f)
        assertEquals(1.0f, centered.bottom, 0.001f)

        val pannedLeftEdge = WallpaperCropMath.applyGesture(
            current = WallpaperTransformState(),
            zoomFactor = 1f,
            panDx = 500f, // should clamp at +150
            panDy = 100f, // should clamp at 0
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
        )
        assertEquals(150f, pannedLeftEdge.offsetX, 0.001f)
        assertEquals(0f, pannedLeftEdge.offsetY, 0.001f)

        val leftCrop = WallpaperCropMath.computeNormalizedCrop(
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
            transform = pannedLeftEdge,
        )
        assertEquals(0.0f, leftCrop.left, 0.001f)
        assertEquals(0.5f, leftCrop.right, 0.001f)

        val zoomed = WallpaperCropMath.computeNormalizedCrop(
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
            transform = WallpaperTransformState(scale = 2f),
        )
        assertEquals(0.375f, zoomed.left, 0.001f)
        assertEquals(0.625f, zoomed.right, 0.001f)
        assertEquals(0.25f, zoomed.top, 0.001f)
        assertEquals(0.75f, zoomed.bottom, 0.001f)

        assertEquals(2, WallpaperCropMath.calculateSampleSize(4000, 3000, 1080, 1400))
        val (reqW, reqH) = WallpaperCropMath.resolveTargetDecodeSize(1080, 2400, zoomed)
        assertEquals(4096, reqW)
        assertEquals(4096, reqH)
    }

    @Test
    fun `hero bounds math aligns landscape and portrait fit bounds cleanly to square grid tiles`() {
        // Landscape 4:3 on 1080x2400 viewport -> fitted size 1080x810 centered at (540, 1200)
        val landscapeFit = HeroBoundsMath.computeFittedBounds(
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            mediaWidth = 4000f,
            mediaHeight = 3000f,
        )
        assertEquals(1080f, landscapeFit.width, 0.01f)
        assertEquals(810f, landscapeFit.height, 0.01f)
        assertEquals(0f, landscapeFit.left, 0.01f)
        assertEquals(795f, landscapeFit.top, 0.01f)

        val tileRect = HeroBoundsRect(left = 360f, top = 400f, right = 720f, bottom = 760f) // 360x360
        val landscapeTarget = HeroBoundsMath.computeTargetTransform(
            fittedBounds = landscapeFit,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            targetRect = tileRect,
        )
        // Cover scale must match height (360 / 810) so scaled width covers 360 cleanly
        assertEquals(360f / 810f, landscapeTarget.scale, 0.001f)
        assertEquals(0f, landscapeTarget.translationX, 0.01f)
        assertEquals(580f - 1200f, landscapeTarget.translationY, 0.01f)

        // Portrait 9:16 on 1080x2400 viewport -> fitted size 1080x1920 centered at (540, 1200)
        val portraitFit = HeroBoundsMath.computeFittedBounds(
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            mediaWidth = 1080f,
            mediaHeight = 1920f,
        )
        assertEquals(1080f, portraitFit.width, 0.01f)
        assertEquals(1920f, portraitFit.height, 0.01f)
        val portraitTarget = HeroBoundsMath.computeTargetTransform(
            fittedBounds = portraitFit,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            targetRect = tileRect,
        )
        // Cover scale must match width (360 / 1080)
        assertEquals(360f / 1080f, portraitTarget.scale, 0.001f)

        // Screen clip rect preserves dragged full bounds when scale <= 1.02f and clamps to viewport when zoomed
        val draggedClip = HeroBoundsMath.computeCurrentScreenClipRect(
            fittedBounds = landscapeFit,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            scale = 0.72f,
            translationX = 40f,
            translationY = 300f,
        )
        assertEquals(1080f * 0.72f, draggedClip.width, 0.01f)
        assertEquals(810f * 0.72f, draggedClip.height, 0.01f)
        assertEquals(580f, draggedClip.centerX, 0.01f)
        assertEquals(1500f, draggedClip.centerY, 0.01f)

        val zoomedClip = HeroBoundsMath.computeCurrentScreenClipRect(
            fittedBounds = portraitFit,
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            scale = 2.5f,
            translationX = 0f,
            translationY = 0f,
        )
        assertEquals(0f, zoomedClip.left, 0.01f)
        assertEquals(0f, zoomedClip.top, 0.01f)
        assertEquals(1080f, zoomedClip.right, 0.01f)
        assertEquals(2400f, zoomedClip.bottom, 0.01f)
    }

    @Test
    fun `pinch zoom and clamp reject NaN and Infinity inputs without producing non-finite transforms`() {
        val valid = ViewerTransform(scale = 2f, offsetX = 50f, offsetY = -30f)

        val nanZoom = ViewerGestureMath.onPinchZoom(
            current = valid,
            zoomFactor = Float.NaN,
            panDx = 10f,
            panDy = 10f,
            centroidX = 500f,
            centroidY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(valid, nanZoom)

        val infZoom = ViewerGestureMath.onPinchZoom(
            current = valid,
            zoomFactor = Float.POSITIVE_INFINITY,
            panDx = 0f,
            panDy = 0f,
            centroidX = 500f,
            centroidY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(valid, infZoom)

        val nanCentroid = ViewerGestureMath.onPinchZoom(
            current = valid,
            zoomFactor = 1.5f,
            panDx = 0f,
            panDy = 0f,
            centroidX = Float.NaN,
            centroidY = Float.NEGATIVE_INFINITY,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(valid, nanCentroid)

        val infPan = ViewerGestureMath.onPinchZoom(
            current = valid,
            zoomFactor = 1.5f,
            panDx = Float.POSITIVE_INFINITY,
            panDy = Float.NaN,
            centroidX = 500f,
            centroidY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(valid, infPan)

        val badCurrent = ViewerGestureMath.onPinchZoom(
            current = ViewerTransform(scale = Float.NaN, offsetX = Float.NaN, offsetY = Float.POSITIVE_INFINITY),
            zoomFactor = 1.5f,
            panDx = 0f,
            panDy = 0f,
            centroidX = 500f,
            centroidY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertTrue(badCurrent.scale.isFinite())
        assertTrue(badCurrent.offsetX.isFinite())
        assertTrue(badCurrent.offsetY.isFinite())
        assertEquals(1f, badCurrent.scale, 0.001f)

        val clampedNanScale = ViewerGestureMath.clamp(
            scale = Float.NaN,
            offsetX = 100f,
            offsetY = 100f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(ViewerTransform(scale = 1f, offsetX = 0f, offsetY = 0f), clampedNanScale)

        val clampedInfOffsets = ViewerGestureMath.clamp(
            scale = 2f,
            offsetX = Float.NaN,
            offsetY = Float.POSITIVE_INFINITY,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(2f, clampedInfOffsets.scale, 0.001f)
        assertEquals(0f, clampedInfOffsets.offsetX, 0.001f)
        assertEquals(0f, clampedInfOffsets.offsetY, 0.001f)
    }

    @Test
    fun `wallpaper crop applyGesture guards non-finite scale, zoom, and pan inputs`() {
        val fromNanInputs = WallpaperCropMath.applyGesture(
            current = WallpaperTransformState(scale = 2f, offsetX = 40f, offsetY = -20f),
            zoomFactor = Float.POSITIVE_INFINITY,
            panDx = Float.NaN,
            panDy = Float.NEGATIVE_INFINITY,
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
        )
        assertTrue(fromNanInputs.scale.isFinite())
        assertTrue(fromNanInputs.offsetX.isFinite())
        assertTrue(fromNanInputs.offsetY.isFinite())
        assertEquals(2f, fromNanInputs.scale, 0.001f)
        assertEquals(40f, fromNanInputs.offsetX, 0.001f)
        assertEquals(-20f, fromNanInputs.offsetY, 0.001f)

        val fromCorruptState = WallpaperCropMath.applyGesture(
            current = WallpaperTransformState(
                scale = Float.NaN,
                offsetX = Float.POSITIVE_INFINITY,
                offsetY = Float.NaN,
            ),
            zoomFactor = 1.5f,
            panDx = 10f,
            panDy = -10f,
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
        )
        assertTrue(fromCorruptState.scale.isFinite())
        assertTrue(fromCorruptState.offsetX.isFinite())
        assertTrue(fromCorruptState.offsetY.isFinite())
        assertEquals(1.5f, fromCorruptState.scale, 0.001f)
    }

    @Test
    fun `isZoomed uses 1_05f threshold consistently across pan and double tap`() {
        assertFalse(ViewerTransform(scale = 1.0f).isZoomed)
        assertFalse(ViewerTransform(scale = 1.02f).isZoomed)
        assertFalse(ViewerTransform(scale = 1.05f).isZoomed)
        assertTrue(ViewerTransform(scale = 1.051f).isZoomed)
        assertTrue(ViewerTransform(scale = 1.12f).isZoomed)

        // Sub-threshold scale must not consume pan and double-tap should zoom in rather than reset.
        val slight = ViewerTransform(scale = 1.04f)
        val panAtSlight = ViewerGestureMath.onZoomedPan(
            current = slight,
            panDx = -20f,
            panDy = -10f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertFalse(panAtSlight.consumedHorizontal)
        assertFalse(panAtSlight.consumedVertical)

        val doubleTapFromSlight = ViewerGestureMath.onDoubleTap(
            current = slight,
            tapX = 500f,
            tapY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(ViewerGestureMath.DOUBLE_TAP_ZOOM, doubleTapFromSlight.scale, 0.001f)

        val doubleTapAboveThreshold = ViewerGestureMath.onDoubleTap(
            current = ViewerTransform(scale = 1.06f),
            tapX = 500f,
            tapY = 1000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
        )
        assertEquals(1f, doubleTapAboveThreshold.scale, 0.001f)
    }

    @Test
    fun `computeSafePinchZoom enforces minSpanPx deadzone, prevents ratio spikes, and clamps per-frame ratio`() {
        val minSpan = 48f

        // Both spans below minSpanPx -> deadzone returns 1f (no jitter or blowup).
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(10f, 35f, minSpan), 0.0001f)
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(47.9f, 12f, minSpan), 0.0001f)

        // Near-zero previousSpan jumping outward -> denominator protected by minSpanPx and clamped to maxFrameRatio.
        val spikeOut = ViewerGestureMath.computeSafePinchZoom(4f, 200f, minSpan)
        assertEquals(ViewerGestureMath.PINCH_ZOOM_MAX_FRAME_RATIO, spikeOut, 0.0001f)

        // Sharp pinch-in collapsing below minSpanPx -> clamped to minFrameRatio.
        val spikeIn = ViewerGestureMath.computeSafePinchZoom(300f, 20f, minSpan)
        assertEquals(ViewerGestureMath.PINCH_ZOOM_MIN_FRAME_RATIO, spikeIn, 0.0001f)

        // Smooth normal pinch in / out within bounds -> exact ratio preserved.
        assertEquals(1.1f, ViewerGestureMath.computeSafePinchZoom(200f, 220f, minSpan), 0.0001f)
        assertEquals(0.9f, ViewerGestureMath.computeSafePinchZoom(200f, 180f, minSpan), 0.0001f)

        // Non-finite or non-positive spans -> safe neutral 1f.
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(0f, 100f, minSpan), 0.0001f)
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(100f, 0f, minSpan), 0.0001f)
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(-50f, 100f, minSpan), 0.0001f)
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(Float.NaN, 100f, minSpan), 0.0001f)
        assertEquals(1f, ViewerGestureMath.computeSafePinchZoom(100f, Float.POSITIVE_INFINITY, minSpan), 0.0001f)
    }

    @Test
    fun `wallpaper crop math guards NaN and Infinity in dimensions, scale, and offsets`() {
        assertEquals(1f, WallpaperCropMath.baseCoverScale(Float.NaN, 1000f, 300f, 600f), 0.0001f)
        assertEquals(1f, WallpaperCropMath.baseCoverScale(1000f, Float.POSITIVE_INFINITY, 300f, 600f), 0.0001f)
        assertEquals(1f, WallpaperCropMath.baseCoverScale(1000f, 1000f, Float.NaN, 600f), 0.0001f)

        val badOffsets = WallpaperCropMath.maxOffsets(
            imageWidth = 1000f,
            imageHeight = Float.NaN,
            frameWidth = 300f,
            frameHeight = 600f,
            userScale = Float.POSITIVE_INFINITY,
        )
        assertEquals(0f to 0f, badOffsets)

        val nanScaleOffsets = WallpaperCropMath.maxOffsets(
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
            userScale = Float.NaN,
        )
        assertEquals(150f, nanScaleOffsets.first, 0.001f)
        assertEquals(0f, nanScaleOffsets.second, 0.001f)

        val fullCrop = NormalizedCropRect(0f, 0f, 1f, 1f)
        assertEquals(
            fullCrop,
            WallpaperCropMath.computeNormalizedCrop(
                imageWidth = Float.NaN,
                imageHeight = 1000f,
                frameWidth = 300f,
                frameHeight = 600f,
                transform = WallpaperTransformState(),
            ),
        )
        val fromBadTransform = WallpaperCropMath.computeNormalizedCrop(
            imageWidth = 1000f,
            imageHeight = 1000f,
            frameWidth = 300f,
            frameHeight = 600f,
            transform = WallpaperTransformState(
                scale = Float.NaN,
                offsetX = Float.POSITIVE_INFINITY,
                offsetY = Float.NEGATIVE_INFINITY,
            ),
        )
        assertEquals(0.25f, fromBadTransform.left, 0.001f)
        assertEquals(0.75f, fromBadTransform.right, 0.001f)
        assertEquals(0.0f, fromBadTransform.top, 0.001f)
        assertEquals(1.0f, fromBadTransform.bottom, 0.001f)
    }
}
