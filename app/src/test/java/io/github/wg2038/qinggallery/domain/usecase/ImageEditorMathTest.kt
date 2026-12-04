package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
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
