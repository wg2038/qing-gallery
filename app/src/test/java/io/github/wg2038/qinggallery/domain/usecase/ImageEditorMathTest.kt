package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.ui.editor.EditorTab
import io.github.wg2038.qinggallery.ui.editor.ImageEditorUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEditorMathTest {

    @Test
    fun `fitAspect computes centered normalized rect for target aspect ratios`() {
        val squareOnLandscape = NormalizedCropRect.fitAspect(targetAspect = 1f, imageAspect = 4f / 3f)
        assertEquals(0f, squareOnLandscape.top, 0.001f)
        assertEquals(1f, squareOnLandscape.bottom, 0.001f)
        assertEquals(0.75f, squareOnLandscape.width, 0.002f)

        val wideOnSquare = NormalizedCropRect.fitAspect(targetAspect = 16f / 9f, imageAspect = 1f)
        assertEquals(0f, wideOnSquare.left, 0.001f)
        assertEquals(1f, wideOnSquare.right, 0.001f)
        assertEquals(9f / 16f, wideOnSquare.height, 0.002f)

        val portraitOnLandscape = NormalizedCropRect.fitAspect(
            targetAspect = CropAspectPreset.RATIO_9_16.ratio,
            imageAspect = 4f / 3f,
        )
        assertEquals(0f, portraitOnLandscape.top, 0.001f)
        assertEquals(1f, portraitOnLandscape.bottom, 0.001f)
        assertEquals((9f / 16f) / (4f / 3f), portraitOnLandscape.width, 0.002f)

        val classic32OnSquare = NormalizedCropRect.fitAspect(
            targetAspect = CropAspectPreset.RATIO_3_2.ratio,
            imageAspect = 1f,
        )
        assertEquals(0f, classic32OnSquare.left, 0.001f)
        assertEquals(1f, classic32OnSquare.right, 0.001f)
        assertEquals(2f / 3f, classic32OnSquare.height, 0.002f)

        val portrait23OnLandscape = NormalizedCropRect.fitAspect(
            targetAspect = CropAspectPreset.RATIO_2_3.ratio,
            imageAspect = 4f / 3f,
        )
        assertEquals(0f, portrait23OnLandscape.top, 0.001f)
        assertEquals(1f, portrait23OnLandscape.bottom, 0.001f)
        assertEquals(0.5f, portrait23OnLandscape.width, 0.002f)
    }

    @Test
    fun `aspect preset swapping toggles landscape and portrait pairs cleanly`() {
        assertEquals(CropAspectPreset.RATIO_3_4, CropAspectPreset.RATIO_4_3.swapped())
        assertEquals(CropAspectPreset.RATIO_4_3, CropAspectPreset.RATIO_3_4.swapped())
        assertEquals(CropAspectPreset.RATIO_2_3, CropAspectPreset.RATIO_3_2.swapped())
        assertEquals(CropAspectPreset.RATIO_3_2, CropAspectPreset.RATIO_2_3.swapped())
        assertEquals(CropAspectPreset.RATIO_9_16, CropAspectPreset.RATIO_16_9.swapped())
        assertEquals(CropAspectPreset.RATIO_16_9, CropAspectPreset.RATIO_9_16.swapped())
        assertEquals(CropAspectPreset.SQUARE_1_1, CropAspectPreset.SQUARE_1_1.swapped())
        assertEquals(CropAspectPreset.FREE, CropAspectPreset.FREE.swapped())

        assertFalse(CropAspectPreset.FREE.isSwappable(4f / 3f))
        assertFalse(CropAspectPreset.SQUARE_1_1.isSwappable(4f / 3f))
        assertFalse(CropAspectPreset.ORIGINAL.isSwappable(1f))
        assertTrue(CropAspectPreset.ORIGINAL.isSwappable(4f / 3f))
        assertTrue(CropAspectPreset.RATIO_3_2.isSwappable(1f))
    }

    @Test
    fun `original preset resolves image aspect and supports swap toggle`() {
        assertNull(CropAspectPreset.FREE.resolveRatio(16f / 9f))
        assertEquals(16f / 9f, CropAspectPreset.ORIGINAL.resolveRatio(16f / 9f)!!, 0.001f)
        assertEquals(9f / 16f, CropAspectPreset.ORIGINAL.resolveRatio(16f / 9f, originalSwapped = true)!!, 0.001f)

        val swappedState = EditorTransformState()
            .withCropPreset(CropAspectPreset.ORIGINAL, imageAspect = 4f / 3f)
            .withSwappedAspect(imageAspect = 4f / 3f)
        assertEquals(CropAspectPreset.ORIGINAL, swappedState.cropPreset)
        assertTrue(swappedState.isOriginalAspectSwapped)
        assertEquals(0.5625f, swappedState.cropRect.width, 0.002f)
        assertEquals(1f, swappedState.cropRect.height, 0.001f)
    }

    @Test
    fun `rotate 90 clockwise swaps locked non-square aspect and refits crop rect`() {
        val landscape169 = EditorTransformState()
            .withCropPreset(CropAspectPreset.RATIO_16_9, imageAspect = 4f / 3f)
        val rotated = landscape169.rotated90Clockwise(currentImageAspect = 4f / 3f)

        assertEquals(1, rotated.rotationQuarterTurns)
        assertEquals(CropAspectPreset.RATIO_9_16, rotated.cropPreset)
        // Rotated image aspect is 3/4 (0.75), target ratio is 9/16 (0.5625) -> width 0.5625 / 0.75 = 0.75
        assertEquals(0.75f, rotated.cropRect.width, 0.002f)
        assertEquals(1f, rotated.cropRect.height, 0.001f)

        val squareState = EditorTransformState()
            .withCropPreset(CropAspectPreset.SQUARE_1_1, imageAspect = 4f / 3f)
            .rotated90Clockwise(currentImageAspect = 4f / 3f)
        assertEquals(CropAspectPreset.SQUARE_1_1, squareState.cropPreset)
        assertEquals(1f, squareState.cropRect.width, 0.001f)
        assertEquals(0.75f, squareState.cropRect.height, 0.002f)

        val freeState = EditorTransformState()
            .rotated90Clockwise(currentImageAspect = 4f / 3f)
        assertEquals(CropAspectPreset.FREE, freeState.cropPreset)
        assertTrue(freeState.cropRect.isFullFrame)

        // When horizontally flipped, matrix applies R then F (F * R), so a visual 90° CW turn
        // steps quarter turns backward by 1 (mod 4) to match R_90 * F = F * R_270.
        val flippedRotated = EditorTransformState(flipHorizontal = true)
            .rotated90Clockwise(currentImageAspect = 4f / 3f)
        assertEquals(3, flippedRotated.rotationQuarterTurns)
        assertTrue(flippedRotated.flipHorizontal)
        assertEquals(2, flippedRotated.rotated90Clockwise(currentImageAspect = 3f / 4f).rotationQuarterTurns)
    }

    @Test
    fun `toggledFlipHorizontal mirrors straighten angle to preserve visual horizontal flip`() {
        val tilted = EditorTransformState(straightenDegrees = 12.5f)
        val flipped = tilted.toggledFlipHorizontal()
        assertTrue(flipped.flipHorizontal)
        assertEquals(-12.5f, flipped.straightenDegrees, 0.0001f)

        val unflipped = flipped.toggledFlipHorizontal()
        assertFalse(unflipped.flipHorizontal)
        assertEquals(12.5f, unflipped.straightenDegrees, 0.0001f)

        val levelFlipped = EditorTransformState(straightenDegrees = 0f).toggledFlipHorizontal()
        assertTrue(levelFlipped.flipHorizontal)
        assertEquals(0f, levelFlipped.straightenDegrees, 0.0001f)
    }

    @Test
    fun `toggledFlipHorizontal mirrors asymmetric cropRect and keeps cropped strokes aligned on mirrored pixels`() {
        val asymmetricCrop = NormalizedCropRect(left = 0.1f, top = 0.2f, right = 0.5f, bottom = 0.8f)
        val initial = EditorTransformState(cropRect = asymmetricCrop)
        val flipped = initial.toggledFlipHorizontal()

        assertTrue(flipped.flipHorizontal)
        assertEquals(0.5f, flipped.cropRect.left, 0.0001f)
        assertEquals(0.2f, flipped.cropRect.top, 0.0001f)
        assertEquals(0.9f, flipped.cropRect.right, 0.0001f)
        assertEquals(0.8f, flipped.cropRect.bottom, 0.0001f)

        // Full-frame crop remains full-frame.
        val fullFlipped = EditorTransformState().toggledFlipHorizontal()
        assertTrue(fullFlipped.cropRect.isFullFrame)

        // A stroke point inside the cropped region corresponds to a specific pixel on the stage.
        // After horizontal flip, the image pixel moves from stageX -> (1 - stageX), and the
        // remapped stroke inside the mirrored crop must land on that exact mirrored pixel.
        val cropLocalStroke = MarkupStroke(
            id = 7L,
            tool = MarkupTool.BRUSH,
            colorArgb = 0xFFFF0000.toInt(),
            widthFraction = 0.02f,
            points = listOf(NormalizedPoint(x = 0.25f, y = 0.5f)),
        )
        val origStageX = asymmetricCrop.left + cropLocalStroke.points[0].x * asymmetricCrop.width
        val expectedMirroredStageX = 1f - origStageX

        val flippedStrokes = ImageEditorMath.remapStrokesFlipHorizontal(listOf(cropLocalStroke))
        val actualMirroredStageX =
            flipped.cropRect.left + flippedStrokes[0].points[0].x * flipped.cropRect.width
        assertEquals(expectedMirroredStageX, actualMirroredStageX, 0.0001f)
        assertEquals(0.5f, flippedStrokes[0].points[0].y, 0.0001f)

        // Flipping a second time restores both cropRect and stroke coordinates.
        val restored = flipped.toggledFlipHorizontal()
        val restoredStrokes = ImageEditorMath.remapStrokesFlipHorizontal(flippedStrokes)
        assertEquals(asymmetricCrop.left, restored.cropRect.left, 0.0001f)
        assertEquals(asymmetricCrop.right, restored.cropRect.right, 0.0001f)
        assertEquals(0.25f, restoredStrokes[0].points[0].x, 0.0001f)
    }

    @Test
    fun `adjustedBy move clamps crop rect inside normalized unit square`() {
        val initial = NormalizedCropRect(0.2f, 0.2f, 0.6f, 0.6f)
        val moved = initial.adjustedBy(
            handle = CropHandle.MOVE,
            dxFraction = 0.8f,
            dyFraction = -0.8f,
            lockedAspect = null,
            imageAspect = 1f,
        )
        assertEquals(0.6f, moved.left, 0.001f)
        assertEquals(1f, moved.right, 0.001f)
        assertEquals(0f, moved.top, 0.001f)
        assertEquals(0.4f, moved.bottom, 0.001f)
    }

    @Test
    fun `adjustedBy edge handles move only their own edge in free mode`() {
        val initial = NormalizedCropRect(0.2f, 0.2f, 0.6f, 0.6f)
        val topMoved = initial.adjustedBy(CropHandle.TOP_EDGE, 0.3f, -0.1f, null, 1f)
        assertEquals(0.1f, topMoved.top, 0.001f)
        assertEquals(0.6f, topMoved.bottom, 0.001f)
        assertEquals(0.2f, topMoved.left, 0.001f)
        assertEquals(0.6f, topMoved.right, 0.001f)

        val leftMoved = initial.adjustedBy(CropHandle.LEFT_EDGE, -0.1f, 0.3f, null, 1f)
        assertEquals(0.1f, leftMoved.left, 0.001f)
        assertEquals(0.6f, leftMoved.right, 0.001f)
        assertEquals(0.2f, leftMoved.top, 0.001f)
        assertEquals(0.6f, leftMoved.bottom, 0.001f)
    }

    @Test
    fun `adjustedBy edge handles keep locked aspect with opposite edge fixed`() {
        val initial = NormalizedCropRect(0.25f, 0.25f, 0.75f, 0.75f)
        // Dragging the top edge up by 0.1 grows height to 0.6; at a square locked
        // aspect the width must follow symmetrically around the centre (0.5).
        val expanded = initial.adjustedBy(CropHandle.TOP_EDGE, 0f, -0.1f, lockedAspect = 1f, imageAspect = 1f)
        assertEquals(0.15f, expanded.top, 0.001f)
        assertEquals(0.75f, expanded.bottom, 0.001f)
        assertEquals(0.2f, expanded.left, 0.001f)
        assertEquals(0.8f, expanded.right, 0.001f)
    }

    @Test
    fun `adjustedBy locked-aspect edge drags never exceed unit bounds near frame edges`() {
        // Portrait 9:16 photo with 16:9 locked crop (normRatio ~= 3.16) placed near the right edge.
        val nearRightEdge = NormalizedCropRect(left = 0.70f, top = 0.40f, right = 0.98f, bottom = 0.52f)
        for (handle in listOf(CropHandle.TOP_EDGE, CropHandle.BOTTOM_EDGE)) {
            for (dy in listOf(-0.5f, -0.1f, 0.1f, 0.5f)) {
                val next = nearRightEdge.adjustedBy(
                    handle = handle,
                    dxFraction = 0f,
                    dyFraction = dy,
                    lockedAspect = 16f / 9f,
                    imageAspect = 9f / 16f,
                )
                assertTrue("left out of bounds: $next", next.left in 0f..1f)
                assertTrue("right out of bounds: $next", next.right in 0f..1f)
                assertTrue("top out of bounds: $next", next.top in 0f..1f)
                assertTrue("bottom out of bounds: $next", next.bottom in 0f..1f)
                assertTrue("invalid width: $next", next.right > next.left)
                assertTrue("invalid height: $next", next.bottom > next.top)
            }
        }

        // Landscape 16:9 photo with 9:16 locked crop (normRatio ~= 0.316) placed near the bottom edge.
        val nearBottomEdge = NormalizedCropRect(left = 0.40f, top = 0.70f, right = 0.52f, bottom = 0.98f)
        for (handle in listOf(CropHandle.LEFT_EDGE, CropHandle.RIGHT_EDGE)) {
            for (dx in listOf(-0.5f, -0.1f, 0.1f, 0.5f)) {
                val next = nearBottomEdge.adjustedBy(
                    handle = handle,
                    dxFraction = dx,
                    dyFraction = 0f,
                    lockedAspect = 9f / 16f,
                    imageAspect = 16f / 9f,
                )
                assertTrue("left out of bounds: $next", next.left in 0f..1f)
                assertTrue("right out of bounds: $next", next.right in 0f..1f)
                assertTrue("top out of bounds: $next", next.top in 0f..1f)
                assertTrue("bottom out of bounds: $next", next.bottom in 0f..1f)
                assertTrue("invalid width: $next", next.right > next.left)
                assertTrue("invalid height: $next", next.bottom > next.top)
            }
        }
    }

    @Test
    fun `adjustedBy locked corner drag uses the larger axis and preserves ratio at minimum span`() {
        val initial = NormalizedCropRect(0.2f, 0.2f, 0.6f, 0.6f)
        // Vertical delta dominates (0.2 vs 0.02): height drives the scale, so
        // both dimensions grow by the vertical amount at the square ratio.
        val verticalDriven = initial.adjustedBy(
            CropHandle.BOTTOM_RIGHT,
            dxFraction = 0.02f,
            dyFraction = 0.2f,
            lockedAspect = 1f,
            imageAspect = 1f,
        )
        assertEquals(0.8f, verticalDriven.right, 0.001f)
        assertEquals(0.8f, verticalDriven.bottom, 0.001f)
        assertEquals(0.2f, verticalDriven.left, 0.001f)
        assertEquals(0.2f, verticalDriven.top, 0.001f)

        // Wide locked ratio (4:1): shrinking by dx alone would leave height at
        // 0.03 and break the ratio; the minimum span protection stops at
        // width 0.48 / height 0.12 instead.
        val wide = NormalizedCropRect(0.1f, 0.4f, 0.9f, 0.6f)
        val shrunk = wide.adjustedBy(
            CropHandle.BOTTOM_RIGHT,
            dxFraction = -0.7f,
            dyFraction = 0f,
            lockedAspect = 4f,
            imageAspect = 1f,
        )
        assertEquals(0.48f, shrunk.width, 0.001f)
        assertEquals(0.12f, shrunk.height, 0.001f)
        assertEquals(4f, shrunk.width / shrunk.height, 0.01f)
        assertEquals(0.58f, shrunk.right, 0.001f)
        assertEquals(0.52f, shrunk.bottom, 0.001f)
    }

    @Test
    fun `straighten cover scale keeps tilted image free of empty corners`() {
        val scale0 = ImageEditorMath.computeStraightenCoverScale(1600, 1200, 0f)
        assertEquals(1f, scale0, 0.0001f)

        val scale15 = ImageEditorMath.computeStraightenCoverScale(1600, 1200, 15f)
        assertTrue(scale15 > 1.25f)
    }

    @Test
    fun `buildCombinedColorMatrix4x5 handles monochrome noir and neutral identity`() {
        val neutral = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.ORIGINAL,
        )
        assertEquals(1f, neutral[0], 0.001f)
        assertEquals(1f, neutral[6], 0.001f)
        assertEquals(1f, neutral[12], 0.001f)
        assertEquals(0f, neutral[4], 0.001f)

        val noir = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.NOIR_BW,
        )
        // Noir desaturates completely: R row and G row share identical Rec.709 coefficients
        assertEquals(noir[0], noir[5], 0.001f)
        assertEquals(noir[1], noir[6], 0.001f)
        assertEquals(noir[2], noir[7], 0.001f)
    }

    @Test
    fun `new master optic and film presets are categorized and non identity`() {
        val master = ImageEditorMath.presetsForCategory(EditorFilterCategory.OPTICAL)
        assertEquals(
            listOf(
                EditorFilterPreset.ORIGINAL,
                EditorFilterPreset.L_CLASSIC,
                EditorFilterPreset.L_VIVID,
                EditorFilterPreset.L_MONOCHROM,
                EditorFilterPreset.H_NATURAL,
                EditorFilterPreset.H_XPAN,
                EditorFilterPreset.Z_NATURAL,
                EditorFilterPreset.Z_TEXTURED,
            ),
            master,
        )
        val film = ImageEditorMath.presetsForCategory(EditorFilterCategory.FILM)
        // Original stays available in every sub-category as the no-filter escape hatch.
        assertEquals(EditorFilterPreset.ORIGINAL, film.first())
        assertEquals(4, film.size)
        assertTrue(EditorFilterPreset.FILM_SLIDE_CLASSIC in film)
        assertTrue(EditorFilterPreset.FILM_PORTRAIT_NEGATIVE in film)
        assertTrue(EditorFilterPreset.FILM_STREET_CHROME in film)

        val classic = ImageEditorMath.presetsForCategory(EditorFilterCategory.CLASSIC)
        assertTrue(EditorFilterPreset.ORIGINAL in classic)
        assertTrue(EditorFilterPreset.VIVID in classic)
        assertTrue(EditorFilterPreset.NOIR_BW in classic)
        assertEquals(
            EditorFilterPreset.entries.size,
            ImageEditorMath.presetsForCategory(EditorFilterCategory.ALL).size,
        )
        assertTrue(EditorFilterPreset.ORIGINAL.matchesCategory(EditorFilterCategory.ALL))
        assertFalse(EditorFilterPreset.ORIGINAL.matchesCategory(EditorFilterCategory.OPTICAL))

        EditorFilterPreset.entries.filter { it != EditorFilterPreset.ORIGINAL }.forEach { preset ->
            assertFalse(
                "preset $preset must not be identity",
                ImageEditorMath.isIdentityColorMatrix4x5(ImageEditorMath.buildPresetColorMatrix4x5(preset)),
            )
        }
    }

    @Test
    fun `master optic matrices carry their signature channel relationships`() {
        val lMono = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.L_MONOCHROM)
        // Shared grey rows weighted (0.34, 0.56, 0.10) then contrast 1.32 about
        // mid-grey: coefficients scale by 1.32, translation is (1 - 1.32) * 128.
        assertEquals(lMono[0], lMono[5], 0.001f)
        assertEquals(lMono[0], lMono[10], 0.001f)
        assertEquals(lMono[1], lMono[6], 0.001f)
        assertEquals(lMono[1], lMono[11], 0.001f)
        assertEquals(lMono[2], lMono[7], 0.001f)
        assertEquals(lMono[2], lMono[12], 0.001f)
        assertEquals(0.34f * 1.32f, lMono[0], 0.001f)
        assertEquals(0.56f * 1.32f, lMono[1], 0.001f)
        assertEquals(0.10f * 1.32f, lMono[2], 0.001f)
        assertEquals(-40.96f, lMono[4], 0.001f)
        assertTrue(lMono[1] > lMono[0])
        assertTrue(lMono[0] > lMono[2])

        val lClassic = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.L_CLASSIC)
        // Red gain (1.04) ahead of blue gain (0.95) survives into the matrix.
        assertTrue(lClassic[0] > lClassic[12])

        val hXpan = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.H_XPAN)
        assertTrue(hXpan[12] > 1f)
        assertTrue(hXpan[12] > hXpan[0])

        val zNatural = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.Z_NATURAL)
        assertTrue(zNatural[12] > zNatural[0])

        val zTextured = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.Z_TEXTURED)
        assertTrue(zTextured[0] > zTextured[12])

        val street = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.FILM_STREET_CHROME)
        assertTrue(street[0] > 1f)
        assertTrue(street[4] > 0f)
    }

    @Test
    fun `filter intensity interpolates between identity and full preset and clamps`() {
        val full = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.VIVID,
            filterIntensity = 1f,
        )
        val zero = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.VIVID,
            filterIntensity = 0f,
        )
        assertTrue(ImageEditorMath.isIdentityColorMatrix4x5(zero))

        val half = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.VIVID,
            filterIntensity = 0.5f,
        )
        val identity = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.ORIGINAL,
        )
        for (index in 0 until 20) {
            assertEquals((identity[index] + full[index]) * 0.5f, half[index], 0.001f)
        }

        val clampedHigh = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.VIVID,
            filterIntensity = 2f,
        )
        assertTrue(clampedHigh.contentEquals(full))
        val clampedLow = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.VIVID,
            filterIntensity = -1f,
        )
        assertTrue(ImageEditorMath.isIdentityColorMatrix4x5(clampedLow))

        // Adjustments still apply on top of a 0% filter.
        val desaturated = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(saturation = 0f),
            EditorFilterPreset.VIVID,
            filterIntensity = 0f,
        )
        assertEquals(desaturated[0], desaturated[5], 0.001f)
        assertEquals(desaturated[0], desaturated[10], 0.001f)
    }

    @Test
    fun `color matrix 4x5 converts to GL column major 4x4 with normalized translation`() {
        val identityGl = ImageEditorMath.colorMatrix4x5ToGlColumnMajor4x4(
            ImageEditorMath.buildCombinedColorMatrix4x5(EditorAdjustments(), EditorFilterPreset.ORIGINAL),
        )
        assertEquals(1f, identityGl[0], 0.001f)
        assertEquals(1f, identityGl[5], 0.001f)
        assertEquals(1f, identityGl[10], 0.001f)
        assertEquals(1f, identityGl[15], 0.001f)
        assertEquals(0f, identityGl[1], 0.001f)
        assertEquals(0f, identityGl[12], 0.001f)

        val custom = floatArrayOf(
            1f, 2f, 3f, 4f, 255f,
            5f, 6f, 7f, 8f, 128f,
            9f, 10f, 11f, 12f, 0f,
            13f, 14f, 15f, 16f, 255f,
        )
        val gl = ImageEditorMath.colorMatrix4x5ToGlColumnMajor4x4(custom)
        assertEquals(16, gl.size)
        // Column-major transpose of the 4x4 block.
        assertEquals(1f, gl[0], 0.001f)
        assertEquals(5f, gl[1], 0.001f)
        assertEquals(9f, gl[2], 0.001f)
        assertEquals(2f, gl[4], 0.001f)
        assertEquals(6f, gl[5], 0.001f)
        assertEquals(3f, gl[8], 0.001f)
        assertEquals(15f, gl[11], 0.001f)
        // RGB translation column normalized from 0..255 to 0..1, replacing the
        // alpha-input column; the alpha row keeps its homogeneous slot [15].
        assertEquals(1f, gl[12], 0.001f)
        assertEquals(128f / 255f, gl[13], 0.001f)
        assertEquals(0f, gl[14], 0.001f)
        assertEquals(16f, gl[15], 0.001f)
    }

    @Test
    fun `zero intensity filter does not count as an image edit`() {
        assertFalse(
            ImageEditorUiState(
                filterPreset = EditorFilterPreset.L_CLASSIC,
                filterIntensity = 0f,
            ).hasAnyEdits,
        )
        assertTrue(
            ImageEditorUiState(
                filterPreset = EditorFilterPreset.L_CLASSIC,
                filterIntensity = 0.5f,
            ).hasAnyEdits,
        )
        assertFalse(
            ImageEditorUiState(filterIntensity = 0.5f).hasAnyEdits,
        )
    }

    @Test
    fun `optical preset specs match the exact parameter table`() {
        fun spec(preset: EditorFilterPreset): EditorFilterSpec = preset.spec!!

        spec(EditorFilterPreset.L_CLASSIC).also {
            assertEquals(1.16f, it.contrast, 0.0001f)
            assertEquals(0.90f, it.saturation, 0.0001f)
            assertEquals(-0.07f, it.hlRolloff, 0.0001f)
            assertEquals(-0.02f, it.shLift, 0.0001f)
            assertEquals(1.04f, it.gainR, 0.0001f)
            assertEquals(1.00f, it.gainG, 0.0001f)
            assertEquals(0.95f, it.gainB, 0.0001f)
            assertEquals(-0.008f, it.tintR, 0.0001f)
            assertEquals(0.00f, it.tintG, 0.0001f)
            assertEquals(0.016f, it.tintB, 0.0001f)
            assertEquals(0.24f, it.vigStrength, 0.0001f)
            assertEquals(0.42f, it.vigMidpoint, 0.0001f)
            assertEquals(0.06f, it.grainIntensity, 0.0001f)
            assertEquals(0.85f, it.grainSizePx, 0.0001f)
            assertEquals(0.00f, it.grainChroma, 0.0001f)
            assertFalse(it.isMonochrome)
        }
        spec(EditorFilterPreset.L_VIVID).also {
            assertEquals(1.14f, it.contrast, 0.0001f)
            assertEquals(1.16f, it.saturation, 0.0001f)
            assertEquals(-0.05f, it.hlRolloff, 0.0001f)
            assertEquals(0.00f, it.shLift, 0.0001f)
            assertEquals(1.03f, it.gainR, 0.0001f)
            assertEquals(1.00f, it.gainG, 0.0001f)
            assertEquals(1.01f, it.gainB, 0.0001f)
            assertEquals(0.14f, it.vigStrength, 0.0001f)
            assertEquals(0.48f, it.vigMidpoint, 0.0001f)
            assertEquals(0.025f, it.grainIntensity, 0.0001f)
            assertEquals(0.70f, it.grainSizePx, 0.0001f)
        }
        spec(EditorFilterPreset.L_MONOCHROM).also {
            assertEquals(1.32f, it.contrast, 0.0001f)
            assertEquals(0.00f, it.saturation, 0.0001f)
            assertEquals(-0.07f, it.hlRolloff, 0.0001f)
            assertEquals(-0.02f, it.shLift, 0.0001f)
            assertEquals(0.34f, it.monoWeightR!!, 0.0001f)
            assertEquals(0.56f, it.monoWeightG!!, 0.0001f)
            assertEquals(0.10f, it.monoWeightB!!, 0.0001f)
            assertTrue(it.isMonochrome)
            assertEquals(0.30f, it.vigStrength, 0.0001f)
            assertEquals(0.38f, it.vigMidpoint, 0.0001f)
            assertEquals(0.11f, it.grainIntensity, 0.0001f)
            assertEquals(0.90f, it.grainSizePx, 0.0001f)
        }
        spec(EditorFilterPreset.H_NATURAL).also {
            assertEquals(1.05f, it.contrast, 0.0001f)
            assertEquals(1.04f, it.saturation, 0.0001f)
            assertEquals(-0.05f, it.hlRolloff, 0.0001f)
            assertEquals(0.02f, it.shLift, 0.0001f)
            assertEquals(1.01f, it.gainR, 0.0001f)
            assertEquals(1.00f, it.gainG, 0.0001f)
            assertEquals(1.01f, it.gainB, 0.0001f)
            assertEquals(0.08f, it.vigStrength, 0.0001f)
            assertEquals(0.56f, it.vigMidpoint, 0.0001f)
            assertEquals(0.01f, it.grainIntensity, 0.0001f)
            assertEquals(0.50f, it.grainSizePx, 0.0001f)
        }
        spec(EditorFilterPreset.H_XPAN).also {
            assertEquals(1.14f, it.contrast, 0.0001f)
            assertEquals(0.84f, it.saturation, 0.0001f)
            assertEquals(-0.06f, it.hlRolloff, 0.0001f)
            assertEquals(0.02f, it.shLift, 0.0001f)
            assertEquals(0.97f, it.gainR, 0.0001f)
            assertEquals(1.00f, it.gainG, 0.0001f)
            assertEquals(1.05f, it.gainB, 0.0001f)
            assertEquals(-0.008f, it.tintR, 0.0001f)
            assertEquals(0.004f, it.tintG, 0.0001f)
            assertEquals(0.025f, it.tintB, 0.0001f)
            assertEquals(0.22f, it.vigStrength, 0.0001f)
            assertEquals(0.45f, it.vigMidpoint, 0.0001f)
            assertEquals(0.085f, it.grainIntensity, 0.0001f)
            assertEquals(1.05f, it.grainSizePx, 0.0001f)
            assertEquals(0.12f, it.grainChroma, 0.0001f)
        }
        spec(EditorFilterPreset.Z_NATURAL).also {
            assertEquals(1.10f, it.contrast, 0.0001f)
            assertEquals(1.06f, it.saturation, 0.0001f)
            assertEquals(0.00f, it.hlRolloff, 0.0001f)
            assertEquals(-0.015f, it.shLift, 0.0001f)
            assertEquals(0.98f, it.gainR, 0.0001f)
            assertEquals(1.00f, it.gainG, 0.0001f)
            assertEquals(1.04f, it.gainB, 0.0001f)
            assertEquals(0.00f, it.tintB, 0.0001f)
            assertEquals(0.07f, it.vigStrength, 0.0001f)
            assertEquals(0.60f, it.vigMidpoint, 0.0001f)
            assertEquals(0.00f, it.grainIntensity, 0.0001f)
            assertEquals(0.50f, it.grainSizePx, 0.0001f)
        }
        spec(EditorFilterPreset.Z_TEXTURED).also {
            assertEquals(1.20f, it.contrast, 0.0001f)
            assertEquals(1.02f, it.saturation, 0.0001f)
            assertEquals(-0.04f, it.hlRolloff, 0.0001f)
            assertEquals(-0.03f, it.shLift, 0.0001f)
            assertEquals(1.04f, it.gainR, 0.0001f)
            assertEquals(1.00f, it.gainG, 0.0001f)
            assertEquals(0.95f, it.gainB, 0.0001f)
            assertEquals(0.00f, it.tintR, 0.0001f)
            assertEquals(0.00f, it.tintG, 0.0001f)
            assertEquals(0.00f, it.tintB, 0.0001f)
            assertEquals(0.18f, it.vigStrength, 0.0001f)
            assertEquals(0.46f, it.vigMidpoint, 0.0001f)
            assertEquals(0.025f, it.grainIntensity, 0.0001f)
            assertEquals(0.65f, it.grainSizePx, 0.0001f)
            assertEquals(0.00f, it.grainChroma, 0.0001f)
        }
        // Legacy classic and film presets carry no optical spec.
        assertNull(EditorFilterPreset.ORIGINAL.spec)
        assertNull(EditorFilterPreset.VIVID.spec)
        assertNull(EditorFilterPreset.FILM_SLIDE_CLASSIC.spec)
    }

    @Test
    fun `optical spec scales shader terms by intensity and gates the shader path`() {
        val scaled = EditorFilterPreset.L_CLASSIC.spec!!.scaled(0.5f)
        assertEquals(-0.035f, scaled.hlRolloff, 0.0001f)
        assertEquals(-0.01f, scaled.shLift, 0.0001f)
        assertEquals(-0.004f, scaled.tintR, 0.0001f)
        assertEquals(0.008f, scaled.tintB, 0.0001f)
        assertEquals(0.12f, scaled.vigStrength, 0.0001f)
        assertEquals(0.03f, scaled.grainIntensity, 0.0001f)
        // Colour terms and the vignette midpoint are not scaled here; the
        // matrix interpolation owns contrast/saturation/gain.
        assertEquals(0.42f, scaled.vigMidpoint, 0.0001f)
        assertEquals(1.16f, scaled.contrast, 0.0001f)

        assertNull(ImageEditorMath.effectiveOpticalSpec(EditorFilterPreset.ORIGINAL, 1f))
        assertNull(ImageEditorMath.effectiveOpticalSpec(EditorFilterPreset.VIVID, 1f))
        assertNull(ImageEditorMath.effectiveOpticalSpec(EditorFilterPreset.L_CLASSIC, 0f))
        assertEquals(
            0.12f,
            ImageEditorMath.effectiveOpticalSpec(EditorFilterPreset.L_CLASSIC, 0.5f)!!.vigStrength,
            0.0001f,
        )
        // Z Natural has no grain but still has vignette/shadow terms.
        assertTrue(
            ImageEditorMath.effectiveOpticalSpec(EditorFilterPreset.Z_NATURAL, 1f) != null,
        )
    }

    @Test
    fun `AGSL and GLSL shaders carry the specified vignette, rolloff, and grain formulas`() {
        val agsl = OpticalShader.AGSL_SHADER
        val glsl = OpticalShader.GLSL_FRAGMENT_SHADER
        listOf(agsl, glsl).forEach { shader ->
            assertTrue(shader.contains("length(centered) / length(vec2(aspect, 1.0))"))
            assertTrue(shader.contains("smoothstep(uVigMidpoint, 1.0, r)"))
            assertTrue(shader.contains("1.0 - uVigStrength * pow(max(falloff, 0.0001), 2.2)"))
            assertTrue(shader.contains("vec3(0.2126, 0.7152, 0.0722)"))
            assertTrue(shader.contains("smoothstep(0.65, 1.0, luma)"))
            assertTrue(shader.contains("1.0 - smoothstep(0.0, 0.30, luma)"))
            assertTrue(shader.contains("smoothstep(0.0, 0.03, grainLuma)"))
            // Squared form of exp(-pow((luma - 0.48) / 0.32, 2)); GLSL pow is
            // undefined for negative bases, so shaders must square instead.
            assertTrue(shader.contains("(grainLuma - 0.48) / 0.32"))
            assertTrue(shader.contains("exp(-grainDelta * grainDelta)"))
            assertTrue(shader.contains("uGrainIntensity * blackMask * midWeight"))
            assertTrue(shader.contains("uColorMatrix * vec4(rgb, 1.0)"))
        }
        assertTrue(agsl.contains("uContent.eval(coord)"))
        // fp16 mediump safety: no overflowing sin hash, highp when available,
        // grain skipped entirely when intensity is (near) zero.
        listOf(agsl, glsl).forEach { shader ->
            assertFalse(shader.contains("43758.5453123"))
            assertFalse(shader.contains("sin(dot(p"))
            assertTrue(shader.contains("vec2 q = mod(p, 512.0)"))
            assertTrue(shader.contains("if (uGrainIntensity > 0.0005)"))
        }
        assertTrue(glsl.contains("GL_FRAGMENT_PRECISION_HIGH"))
        assertTrue(glsl.contains("precision highp float;"))
        assertTrue(glsl.contains("mod(floor(mod(uTime, 1024.0) * 24.0), 1024.0)"))
        // AGSL unpremultiplies the sampled content and re-premultiplies on return.
        assertTrue(agsl.contains("src.a > 0.0001 ? vec3(src.rgb) / float(src.a) : vec3(0.0)"))
        assertTrue(agsl.contains("return half4(clamp(rgb, 0.0, 1.0) * float(src.a), src.a);"))
        assertTrue(glsl.contains("texture2D(uTexSampler, uv)"))
        assertTrue(glsl.contains("varying vec2 vTexSamplingCoord"))
        assertTrue(OpticalShader.GLSL_VERTEX_SHADER.contains("attribute vec4 aFramePosition"))
        assertTrue(OpticalShader.GLSL_VERTEX_SHADER.contains("uTexTransformationMatrix"))
    }

    @Test
    fun `editor tab order places filter second`() {
        assertEquals(EditorTab.FILTER, EditorTab.entries[1])
        assertEquals(
            listOf(EditorTab.CROP, EditorTab.FILTER, EditorTab.ADJUST, EditorTab.MARKUP),
            EditorTab.entries,
        )
    }

    @Test
    fun `filter intensity steps roundtrip across all eleven positions`() {
        for (step in 0..10) {
            val intensity = ImageEditorMath.filterIntensityForStep(step)
            assertEquals(step / 10f, intensity, 0.0001f)
            assertEquals(step, ImageEditorMath.filterIntensityToStep(intensity))
        }
        assertEquals(0, ImageEditorMath.filterIntensityToStep(-0.5f))
        assertEquals(10, ImageEditorMath.filterIntensityToStep(1.5f))
        assertEquals(0f, ImageEditorMath.filterIntensityForStep(-3), 0.0001f)
        assertEquals(1f, ImageEditorMath.filterIntensityForStep(99), 0.0001f)
    }

    @Test
    fun `markup width steps roundtrip and clamp`() {
        for (step in 1..5) {
            val width = ImageEditorMath.markupWidthForStep(step)
            assertEquals(step, ImageEditorMath.markupWidthStepForValue(width))
        }
        assertEquals(0.006f, ImageEditorMath.markupWidthForStep(0), 0.0001f)
        assertEquals(0.040f, ImageEditorMath.markupWidthForStep(99), 0.0001f)
        // The pre-existing default width lands on the second step.
        assertEquals(2, ImageEditorMath.markupWidthStepForValue(0.014f))
        assertEquals(1, ImageEditorMath.markupWidthStepForValue(0f))
        assertEquals(5, ImageEditorMath.markupWidthStepForValue(1f))
    }

    @Test
    fun `bipolar steps map symmetrically and asymmetrically and roundtrip`() {
        // Brightness-like symmetric range around 0.
        for (step in -5..5) {
            val value = ImageEditorMath.bipolarValueForStep(step, -0.45f, 0.45f, 0f)
            assertEquals(step, ImageEditorMath.bipolarStepForValue(value, -0.45f, 0.45f, 0f))
        }
        assertEquals(0.45f, ImageEditorMath.bipolarValueForStep(5, -0.45f, 0.45f, 0f), 0.0001f)
        assertEquals(-0.45f, ImageEditorMath.bipolarValueForStep(-5, -0.45f, 0.45f, 0f), 0.0001f)
        assertEquals(0.27f, ImageEditorMath.bipolarValueForStep(3, -0.45f, 0.45f, 0f), 0.0001f)

        // Contrast-like asymmetric range around 1: each side uses its own span.
        for (step in -5..5) {
            val value = ImageEditorMath.bipolarValueForStep(step, 0.55f, 1.75f, 1f)
            assertEquals(step, ImageEditorMath.bipolarStepForValue(value, 0.55f, 1.75f, 1f))
        }
        assertEquals(1.75f, ImageEditorMath.bipolarValueForStep(5, 0.55f, 1.75f, 1f), 0.0001f)
        assertEquals(0.55f, ImageEditorMath.bipolarValueForStep(-5, 0.55f, 1.75f, 1f), 0.0001f)
        assertEquals(1.3f, ImageEditorMath.bipolarValueForStep(2, 0.55f, 1.75f, 1f), 0.0001f)
        assertEquals(0.82f, ImageEditorMath.bipolarValueForStep(-2, 0.55f, 1.75f, 1f), 0.0001f)
        assertEquals(0f, ImageEditorMath.bipolarValueForStep(0, 0.55f, 1.75f, 1f) - 1f, 0.0001f)
    }

    @Test
    fun `unidirectional steps map sharpness from zero to full`() {
        for (step in 0..5) {
            val value = ImageEditorMath.unidirectionalValueForStep(step, 0f, 1f)
            assertEquals(step, ImageEditorMath.unidirectionalStepForValue(value, 0f, 1f))
        }
        assertEquals(0.6f, ImageEditorMath.unidirectionalValueForStep(3, 0f, 1f), 0.0001f)
        assertEquals(0, ImageEditorMath.unidirectionalStepForValue(-1f, 0f, 1f))
        assertEquals(5, ImageEditorMath.unidirectionalStepForValue(9f, 0f, 1f))
    }

    @Test
    fun `straighten magnet enters at one point five and exits beyond two point five`() {
        // Entering from either side locks onto zero.
        assertEquals(0f to true, ImageEditorMath.straightenWithMagnet(0.5f, locked = false))
        assertEquals(0f to true, ImageEditorMath.straightenWithMagnet(1.5f, locked = false))
        assertEquals(0f to true, ImageEditorMath.straightenWithMagnet(-1.5f, locked = false))
        // Staying unlocked outside the enter zone.
        assertEquals(1.6f to false, ImageEditorMath.straightenWithMagnet(1.6f, locked = false))
        assertEquals(-4f to false, ImageEditorMath.straightenWithMagnet(-4f, locked = false))
        // Locked holds zero through the exit dead zone, then releases.
        assertEquals(0f to true, ImageEditorMath.straightenWithMagnet(2.5f, locked = true))
        assertEquals(0f to true, ImageEditorMath.straightenWithMagnet(-2f, locked = true))
        assertEquals(2.6f to false, ImageEditorMath.straightenWithMagnet(2.6f, locked = true))
        assertEquals(-3f to false, ImageEditorMath.straightenWithMagnet(-3f, locked = true))
        // Raw drags are clamped to the slider range.
        assertEquals(45f to false, ImageEditorMath.straightenWithMagnet(50f, locked = false))
    }

    @Test
    fun `smoothstep helper clamps and eases like the shader version`() {
        assertEquals(0f, ImageEditorMath.smoothstep(0f, 1f, -1f), 0.0001f)
        assertEquals(0.5f, ImageEditorMath.smoothstep(0f, 1f, 0.5f), 0.0001f)
        assertEquals(1f, ImageEditorMath.smoothstep(0f, 1f, 2f), 0.0001f)
        assertEquals(0f, ImageEditorMath.smoothstep(0.42f, 1f, 0.42f), 0.0001f)
        assertEquals(1f, ImageEditorMath.smoothstep(0.42f, 1f, 1f), 0.0001f)
    }

    @Test
    fun `stroke remapping preserves coordinates under 90 degree rotation and horizontal flip`() {
        val stroke = MarkupStroke(
            id = 1L,
            tool = MarkupTool.MOSAIC_BLUR,
            colorArgb = 0,
            widthFraction = 0.02f,
            points = listOf(NormalizedPoint(0.2f, 0.3f), NormalizedPoint(0.8f, 0.1f)),
        )
        val rotated = ImageEditorMath.remapStrokesRotate90Clockwise(listOf(stroke))
        assertEquals(0.7f, rotated[0].points[0].x, 0.0001f)
        assertEquals(0.2f, rotated[0].points[0].y, 0.0001f)
        assertEquals(0.9f, rotated[0].points[1].x, 0.0001f)
        assertEquals(0.8f, rotated[0].points[1].y, 0.0001f)

        // Four quarter-turns return to the original points.
        var fullTurn = listOf(stroke)
        repeat(4) { fullTurn = ImageEditorMath.remapStrokesRotate90Clockwise(fullTurn) }
        assertEquals(0.2f, fullTurn[0].points[0].x, 0.0001f)
        assertEquals(0.3f, fullTurn[0].points[0].y, 0.0001f)

        val flipped = ImageEditorMath.remapStrokesFlipHorizontal(listOf(stroke))
        assertEquals(0.8f, flipped[0].points[0].x, 0.0001f)
        assertEquals(0.3f, flipped[0].points[0].y, 0.0001f)
        assertEquals(0.2f, flipped[0].points[1].x, 0.0001f)
        assertEquals(0.1f, flipped[0].points[1].y, 0.0001f)
    }

    @Test
    fun `stroke remapping for crop change preserves outside strokes non-destructively and recovers on uncrop`() {
        val insideStroke = MarkupStroke(
            id = 1L,
            tool = MarkupTool.MOSAIC_BLUR,
            colorArgb = 0,
            widthFraction = 0.02f,
            points = listOf(NormalizedPoint(0.5f, 0.5f), NormalizedPoint(0.6f, 0.6f)),
        )
        val outsideStroke = MarkupStroke(
            id = 2L,
            tool = MarkupTool.BRUSH,
            colorArgb = 0xFFFF0000.toInt(),
            widthFraction = 0.02f,
            points = listOf(NormalizedPoint(0.05f, 0.05f), NormalizedPoint(0.1f, 0.1f)),
        )
        val oldCrop = NormalizedCropRect(0f, 0f, 1f, 1f)
        val newCrop = NormalizedCropRect(0.25f, 0.25f, 0.75f, 0.75f)
        val remapped = ImageEditorMath.remapStrokesForCropChange(
            strokes = listOf(insideStroke, outsideStroke),
            oldCrop = oldCrop,
            newCrop = newCrop,
        )
        assertEquals(2, remapped.size)
        assertEquals(1L, remapped[0].id)
        assertEquals(0.5f, remapped[0].points[0].x, 0.0001f)
        assertEquals(0.5f, remapped[0].points[0].y, 0.0001f)
        assertEquals(0.7f, remapped[0].points[1].x, 0.0001f)
        assertEquals(0.7f, remapped[0].points[1].y, 0.0001f)
        assertEquals(2L, remapped[1].id)
        assertTrue(remapped[1].points[0].x < 0f)
        assertTrue(remapped[1].points[0].y < 0f)

        // Restoring the original full-frame crop recovers both strokes cleanly.
        val restored = ImageEditorMath.remapStrokesForCropChange(
            strokes = remapped,
            oldCrop = newCrop,
            newCrop = oldCrop,
        )
        assertEquals(2, restored.size)
        assertEquals(0.05f, restored[1].points[0].x, 0.0001f)
        assertEquals(0.05f, restored[1].points[0].y, 0.0001f)
        assertEquals(0.1f, restored[1].points[1].x, 0.0001f)
        assertEquals(0.1f, restored[1].points[1].y, 0.0001f)
    }

    @Test
    fun `stroke remapping for straighten rotates with cover scale and roundtrips back to zero`() {
        val stroke = MarkupStroke(
            id = 1L,
            tool = MarkupTool.MOSAIC_BLUR,
            colorArgb = 0,
            widthFraction = 0.02f,
            points = listOf(NormalizedPoint(0.5f, 0.5f), NormalizedPoint(0.6f, 0.5f)),
        )
        val aspect = 4f / 3f
        val tilted = ImageEditorMath.remapStrokesForStraightenChange(
            strokes = listOf(stroke),
            oldDegrees = 0f,
            newDegrees = 15f,
            stageAspect = aspect,
        )
        assertEquals(1, tilted.size)
        // Center stays fixed under straighten.
        assertEquals(0.5f, tilted[0].points[0].x, 0.0001f)
        assertEquals(0.5f, tilted[0].points[0].y, 0.0001f)
        // A point to the right of center moves downward under positive (CW) straighten.
        assertTrue(tilted[0].points[1].y > 0.5f)

        // Straightening back to 0° restores the exact original coordinates.
        val restored = ImageEditorMath.remapStrokesForStraightenChange(
            strokes = tilted,
            oldDegrees = 15f,
            newDegrees = 0f,
            stageAspect = aspect,
        )
        assertEquals(1, restored.size)
        assertEquals(0.6f, restored[0].points[1].x, 0.0005f)
        assertEquals(0.5f, restored[0].points[1].y, 0.0005f)

        // Corner strokes pushed outside [0, 1]^2 during heavy straighten are kept and recover cleanly.
        val cornerStroke = MarkupStroke(
            id = 2L,
            tool = MarkupTool.BRUSH,
            colorArgb = 0xFFFF0000.toInt(),
            widthFraction = 0.02f,
            points = listOf(NormalizedPoint(0.02f, 0.02f), NormalizedPoint(0.04f, 0.04f)),
        )
        val heavilyTilted = ImageEditorMath.remapStrokesForStraightenChange(
            strokes = listOf(cornerStroke),
            oldDegrees = 0f,
            newDegrees = 45f,
            stageAspect = aspect,
        )
        assertEquals(1, heavilyTilted.size)
        val recoveredCorner = ImageEditorMath.remapStrokesForStraightenChange(
            strokes = heavilyTilted,
            oldDegrees = 45f,
            newDegrees = 0f,
            stageAspect = aspect,
        )
        assertEquals(1, recoveredCorner.size)
        assertEquals(0.02f, recoveredCorner[0].points[0].x, 0.0005f)
        assertEquals(0.02f, recoveredCorner[0].points[0].y, 0.0005f)
    }
}
