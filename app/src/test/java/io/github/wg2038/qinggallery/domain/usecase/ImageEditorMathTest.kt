package io.github.wg2038.qinggallery.domain.usecase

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
}
