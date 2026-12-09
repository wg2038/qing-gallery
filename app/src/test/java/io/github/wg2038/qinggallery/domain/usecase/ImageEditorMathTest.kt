package io.github.wg2038.qinggallery.domain.usecase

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

    @Test
    fun `new master optic and film presets are categorized and non identity`() {
        val master = ImageEditorMath.presetsForCategory(EditorFilterCategory.MASTER_OPTIC)
        assertEquals(
            listOf(
                EditorFilterPreset.L_CLASSIC,
                EditorFilterPreset.L_VIVID,
                EditorFilterPreset.L_MONO,
                EditorFilterPreset.H_NATURAL,
                EditorFilterPreset.H_DUSK_BLUE,
                EditorFilterPreset.Z_NATURAL,
                EditorFilterPreset.Z_WARM,
            ),
            master,
        )
        val film = ImageEditorMath.presetsForCategory(EditorFilterCategory.FILM)
        assertEquals(3, film.size)
        assertTrue(EditorFilterPreset.FILM_SLIDE_CLASSIC in film)
        assertTrue(EditorFilterPreset.FILM_PORTRAIT_NEGATIVE in film)
        assertTrue(EditorFilterPreset.FILM_STREET_CHROME in film)

        val classic = ImageEditorMath.presetsForCategory(EditorFilterCategory.CLASSIC)
        assertTrue(EditorFilterPreset.ORIGINAL in classic)
        assertTrue(EditorFilterPreset.VIVID in classic)
        assertTrue(EditorFilterPreset.NOIR_BW in classic)
        assertEquals(EditorFilterPreset.entries.size, ImageEditorMath.presetsForCategory(null).size)

        EditorFilterPreset.entries.filter { it != EditorFilterPreset.ORIGINAL }.forEach { preset ->
            assertFalse(
                "preset $preset must not be identity",
                ImageEditorMath.isIdentityColorMatrix4x5(ImageEditorMath.buildPresetColorMatrix4x5(preset)),
            )
        }
    }

    @Test
    fun `master optic matrices carry their signature channel relationships`() {
        val lMono = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.L_MONO)
        // Shared grey rows, red coefficient ahead of green ahead of blue.
        assertEquals(lMono[0], lMono[5], 0.001f)
        assertEquals(lMono[0], lMono[10], 0.001f)
        assertEquals(lMono[1], lMono[6], 0.001f)
        assertEquals(lMono[1], lMono[11], 0.001f)
        assertEquals(lMono[2], lMono[7], 0.001f)
        assertEquals(lMono[2], lMono[12], 0.001f)
        assertTrue(lMono[0] > lMono[1])
        assertTrue(lMono[1] > lMono[2])

        val lClassic = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.L_CLASSIC)
        assertTrue(lClassic[0] > lClassic[6])
        assertTrue(lClassic[12] < 1f)

        val hDuskBlue = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.H_DUSK_BLUE)
        assertTrue(hDuskBlue[12] > 1f)
        assertTrue(hDuskBlue[12] > hDuskBlue[0])

        val zNatural = ImageEditorMath.buildPresetColorMatrix4x5(EditorFilterPreset.Z_NATURAL)
        assertTrue(zNatural[12] > zNatural[0])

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
}
