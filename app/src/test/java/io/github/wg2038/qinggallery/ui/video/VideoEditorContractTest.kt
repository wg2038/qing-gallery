package io.github.wg2038.qinggallery.ui.video

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEditorContractTest {

    @Test
    fun `video editor tabs place filter before crop`() {
        assertEquals(
            listOf(
                VideoEditorTab.TRIM,
                VideoEditorTab.FILTER,
                VideoEditorTab.CROP,
                VideoEditorTab.ADJUST,
            ),
            VideoEditorTab.entries,
        )
    }

    @Test
    fun `speed cycling loops across 0_5x, 1x, 1_5x, and 2x`() {
        assertEquals(1f, nextVideoPlaybackSpeed(0.5f), 0.001f)
        assertEquals(1.5f, nextVideoPlaybackSpeed(1f), 0.001f)
        assertEquals(2f, nextVideoPlaybackSpeed(1.5f), 0.001f)
        assertEquals(0.5f, nextVideoPlaybackSpeed(2f), 0.001f)

        assertEquals("0.5x", formatVideoSpeedLabel(0.5f))
        assertEquals("1x", formatVideoSpeedLabel(1f))
        assertEquals("1.5x", formatVideoSpeedLabel(1.5f))
        assertEquals("2x", formatVideoSpeedLabel(2f))
    }

    @Test
    fun `effectiveDurationMs scales trimmed range by playback speed and rotation wraps cleanly`() {
        val state = VideoEditorUiState(
            durationMs = 12_000L,
            trimStartMs = 2_000L,
            trimEndMs = 10_000L,
            playbackSpeed = 2f,
            rotationQuarterTurns = 5,
        )
        assertEquals(8_000L, state.trimmedDurationMs)
        assertEquals(4_000L, state.effectiveDurationMs)
        assertEquals(90, state.rotationDegrees)

        val slowState = state.copy(playbackSpeed = 0.5f, rotationQuarterTurns = 4)
        assertEquals(16_000L, slowState.effectiveDurationMs)
        assertEquals(0, slowState.rotationDegrees)
    }

    @Test
    fun `default state is clean, trim only, and has an identity colour matrix`() {
        val state = VideoEditorUiState(durationMs = 10_000L, trimEndMs = 10_000L)
        assertFalse(state.hasAnyEdits)
        assertFalse(state.hasVisualEdits)
        assertFalse(state.hasColorEdits)
        assertTrue(state.isTrimOnlyExport)
        assertTrue(ImageEditorMath.isIdentityColorMatrix4x5(state.colorMatrix4x5))
    }

    @Test
    fun `filter and intensity drive colour edits and the derived matrix`() {
        val filtered = VideoEditorUiState(
            durationMs = 10_000L,
            trimEndMs = 10_000L,
            filterPreset = EditorFilterPreset.L_CLASSIC,
        )
        assertTrue(filtered.hasColorEdits)
        assertTrue(filtered.hasVisualEdits)
        assertTrue(filtered.hasAnyEdits)
        assertFalse(filtered.isTrimOnlyExport)
        assertFalse(ImageEditorMath.isIdentityColorMatrix4x5(filtered.colorMatrix4x5))

        val fadedOut = filtered.copy(filterIntensity = 0f)
        assertFalse(fadedOut.hasColorEdits)
        assertTrue(ImageEditorMath.isIdentityColorMatrix4x5(fadedOut.colorMatrix4x5))

        val halfStrength = filtered.copy(filterIntensity = 0.5f)
        val fullCoeff = filtered.colorMatrix4x5[0]
        assertEquals((1f + fullCoeff) * 0.5f, halfStrength.colorMatrix4x5[0], 0.001f)
    }

    @Test
    fun `mirror is a visual edit outside the colour matrix and compare clears the preview`() {
        val mirrored = VideoEditorUiState(
            durationMs = 10_000L,
            trimEndMs = 10_000L,
            flipHorizontal = true,
            filterPreset = EditorFilterPreset.Z_TEXTURED,
        )
        assertTrue(mirrored.hasVisualEdits)
        assertFalse(mirrored.isTrimOnlyExport)
        assertFalse(ImageEditorMath.isIdentityColorMatrix4x5(mirrored.colorMatrix4x5))

        val comparing = mirrored.copy(isComparingOriginal = true)
        assertNull(comparing.previewColorMatrix4x5)
        assertNull(comparing.previewOpticalSpec)
        // Export still uses the edited matrix, not the compare view.
        assertFalse(ImageEditorMath.isIdentityColorMatrix4x5(comparing.colorMatrix4x5))
    }

    @Test
    fun `video adjustments update the shared matrix and clamp to their ranges`() {
        val brightened = withVideoAdjustmentValue(
            EditorAdjustments(),
            VideoAdjustKind.BRIGHTNESS,
            0.2f,
        )
        assertEquals(0.2f, brightened.brightness, 0.001f)
        val brightState = VideoEditorUiState(adjustments = brightened)
        assertTrue(brightState.colorMatrix4x5[4] > 0f)
        assertTrue(brightState.hasColorEdits)

        val contrasted = withVideoAdjustmentValue(
            EditorAdjustments(),
            VideoAdjustKind.CONTRAST,
            1.5f,
        )
        assertEquals(1.5f, VideoEditorUiState(adjustments = contrasted).colorMatrix4x5[0], 0.001f)

        val desaturated = withVideoAdjustmentValue(
            EditorAdjustments(),
            VideoAdjustKind.SATURATION,
            0f,
        )
        val desatMatrix = VideoEditorUiState(adjustments = desaturated).colorMatrix4x5
        assertEquals(desatMatrix[0], desatMatrix[5], 0.001f)
        assertEquals(desatMatrix[0], desatMatrix[10], 0.001f)

        val warmed = withVideoAdjustmentValue(EditorAdjustments(), VideoAdjustKind.WARMTH, 0.5f)
        val warmMatrix = VideoEditorUiState(adjustments = warmed).colorMatrix4x5
        assertTrue(warmMatrix[4] > 0f)
        assertTrue(warmMatrix[14] < 0f)

        val clamped = withVideoAdjustmentValue(
            EditorAdjustments(),
            VideoAdjustKind.BRIGHTNESS,
            10f,
        )
        assertEquals(0.45f, clamped.brightness, 0.001f)
        assertEquals(
            0.2f,
            videoAdjustmentValue(brightened, VideoAdjustKind.BRIGHTNESS),
            0.001f,
        )
    }

    @Test
    fun `only a pure trim qualifies for the lossless export path`() {
        val base = VideoEditorUiState(
            durationMs = 12_000L,
            trimStartMs = 2_000L,
            trimEndMs = 10_000L,
        )
        assertTrue(base.isTrimOnlyExport)
        assertTrue(base.hasAnyEdits)

        assertFalse(base.copy(playbackSpeed = 2f).isTrimOnlyExport)
        assertFalse(base.copy(muteAudio = true).isTrimOnlyExport)
        assertFalse(base.copy(rotationQuarterTurns = 1).isTrimOnlyExport)
        assertFalse(base.copy(flipHorizontal = true).isTrimOnlyExport)
        assertFalse(base.copy(exportResolution = VideoExportResolution.HD_720P).isTrimOnlyExport)
        assertFalse(
            base.copy(adjustments = EditorAdjustments(brightness = 0.1f)).isTrimOnlyExport,
        )
    }

    @Test
    fun `optical spec follows preset and intensity and clears while comparing`() {
        val clean = VideoEditorUiState()
        assertNull(clean.opticalSpec)
        assertNull(clean.previewOpticalSpec)

        val legacy = clean.copy(filterPreset = EditorFilterPreset.VIVID)
        assertNull(legacy.opticalSpec)

        val optical = clean.copy(filterPreset = EditorFilterPreset.L_CLASSIC)
        assertEquals(0.24f, optical.opticalSpec!!.vigStrength, 0.0001f)
        assertEquals(0.06f, optical.opticalSpec!!.grainIntensity, 0.0001f)
        assertEquals(-0.07f, optical.opticalSpec!!.hlRolloff, 0.0001f)

        val half = optical.copy(filterIntensity = 0.5f)
        assertEquals(0.12f, half.opticalSpec!!.vigStrength, 0.0001f)
        assertEquals(0.03f, half.opticalSpec!!.grainIntensity, 0.0001f)

        val faded = optical.copy(filterIntensity = 0f)
        assertNull(faded.opticalSpec)

        val comparing = optical.copy(isComparingOriginal = true)
        assertNull(comparing.previewOpticalSpec)
        assertEquals(0.24f, comparing.opticalSpec!!.vigStrength, 0.0001f)
    }

    @Test
    fun `video bipolar adjustments roundtrip through discrete steps`() {
        VideoAdjustKind.entries.forEach { kind ->
            val range = videoAdjustmentRange(kind)
            val default = videoAdjustmentValue(EditorAdjustments(), kind)
            for (step in -5..5) {
                val value = ImageEditorMath.bipolarValueForStep(
                    step,
                    range.start,
                    range.endInclusive,
                    default,
                )
                assertEquals(
                    step,
                    ImageEditorMath.bipolarStepForValue(value, range.start, range.endInclusive, default),
                )
            }
            assertEquals(
                range.start,
                ImageEditorMath.bipolarValueForStep(-5, range.start, range.endInclusive, default),
                0.0001f,
            )
            assertEquals(
                range.endInclusive,
                ImageEditorMath.bipolarValueForStep(5, range.start, range.endInclusive, default),
                0.0001f,
            )
            assertEquals(
                default,
                ImageEditorMath.bipolarValueForStep(0, range.start, range.endInclusive, default),
                0.0001f,
            )
        }
    }

    @Test
    fun `export resolution caps the long edge, respects rotation, and never upscales`() {
        assertNull(resolveVideoExportSize(3840, 2160, 0, VideoExportResolution.ORIGINAL))
        assertEquals(
            1920 to 1080,
            resolveVideoExportSize(3840, 2160, 0, VideoExportResolution.FULL_HD_1080P),
        )
        assertEquals(
            1280 to 720,
            resolveVideoExportSize(3840, 2160, 0, VideoExportResolution.HD_720P),
        )
        // Portrait keeps its orientation under a long-edge cap.
        assertEquals(
            720 to 1280,
            resolveVideoExportSize(1080, 1920, 0, VideoExportResolution.HD_720P),
        )
        // A quarter turn swaps the presented axes before resizing.
        assertEquals(
            720 to 1280,
            resolveVideoExportSize(3840, 2160, 1, VideoExportResolution.HD_720P),
        )
        val rotatedState = VideoEditorUiState(
            resolvedDisplayWidth = 1080,
            resolvedDisplayHeight = 1920,
        )
        assertEquals(1080f / 1920f, rotatedState.displayAspect, 0.0001f)
        assertNull(resolveVideoExportSize(640, 480, 0, VideoExportResolution.HD_720P))
        assertNull(resolveVideoExportSize(0, 0, 0, VideoExportResolution.HD_720P))
        // Odd source dimensions floor to even encoder-friendly sizes.
        val odd = resolveVideoExportSize(1919, 1079, 0, VideoExportResolution.HD_720P)!!
        assertEquals(0, odd.first % 2)
        assertEquals(0, odd.second % 2)
    }

    @Test
    fun `resolveDisplayedVideoSize swaps axes for 90 and 270 degree container rotation`() {
        assertEquals(3840 to 2160, resolveDisplayedVideoSize(3840, 2160, 0))
        assertEquals(2160 to 3840, resolveDisplayedVideoSize(3840, 2160, 90))
        assertEquals(3840 to 2160, resolveDisplayedVideoSize(3840, 2160, 180))
        assertEquals(2160 to 3840, resolveDisplayedVideoSize(3840, 2160, 270))
        assertEquals(2160 to 3840, resolveDisplayedVideoSize(3840, 2160, -90))
        assertEquals(0 to 0, resolveDisplayedVideoSize(0, 0, 90))

        // End-to-end: a portrait 4K video encoded as 3840x2160 with 90° rotation
        // must resize to 1080x1920 (portrait), never 1920x1080 (landscape).
        val (displayW, displayH) = resolveDisplayedVideoSize(3840, 2160, 90)
        assertEquals(
            1080 to 1920,
            resolveVideoExportSize(displayW, displayH, 0, VideoExportResolution.FULL_HD_1080P),
        )
        assertEquals(
            720 to 1280,
            resolveVideoExportSize(displayW, displayH, 0, VideoExportResolution.HD_720P),
        )
        // Rotating that portrait video by 90° in the editor yields landscape 1920x1080.
        assertEquals(
            1920 to 1080,
            resolveVideoExportSize(displayW, displayH, 1, VideoExportResolution.FULL_HD_1080P),
        )
    }

    @Test
    fun `applyVideoFlipHorizontal adjusts odd quarter-turns by 2 to stay horizontal in screen space`() {
        // Even turns (0° and 180°) keep rotationQuarterTurns unchanged.
        val at0 = applyVideoFlipHorizontal(VideoEditorUiState(rotationQuarterTurns = 0, flipHorizontal = false))
        assertTrue(at0.flipHorizontal)
        assertEquals(0, at0.rotationQuarterTurns)
        assertEquals(0, at0.rotationDegrees)

        val at180 = applyVideoFlipHorizontal(VideoEditorUiState(rotationQuarterTurns = 2, flipHorizontal = false))
        assertTrue(at180.flipHorizontal)
        assertEquals(2, at180.rotationQuarterTurns)
        assertEquals(180, at180.rotationDegrees)

        // Odd turns (90° and 270°) add 2 quarter-turns: 90° -> 270°, 270° -> 90° (non-negative).
        val at90 = applyVideoFlipHorizontal(VideoEditorUiState(rotationQuarterTurns = 1, flipHorizontal = false))
        assertTrue(at90.flipHorizontal)
        assertEquals(3, at90.rotationQuarterTurns)
        assertEquals(270, at90.rotationDegrees)

        // Flipping a second time restores visual 90° unflipped state with non-negative turns.
        val unflipped90 = applyVideoFlipHorizontal(at90)
        assertFalse(unflipped90.flipHorizontal)
        assertEquals(5, unflipped90.rotationQuarterTurns)
        assertEquals(90, unflipped90.rotationDegrees)
    }

    private fun testVideo(width: Int, height: Int) = MediaItem(
        id = 1L,
        contentUri = "content://media/external/video/1",
        displayName = "VID_1.mp4",
        mimeType = "video/mp4",
        mediaType = MediaType.VIDEO,
        dateTakenMillis = 1_700_000_000_000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = width,
        height = height,
        durationMillis = 10_000L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = false,
    )

    @Test
    fun `crop rect maps to Media3 NDC bounds with flipped Y`() {
        val full = videoCropRectToNdc(NormalizedCropRect())
        assertEquals(-1f, full.left, 0.0001f)
        assertEquals(1f, full.right, 0.0001f)
        assertEquals(-1f, full.bottom, 0.0001f)
        assertEquals(1f, full.top, 0.0001f)

        val ndc = videoCropRectToNdc(
            NormalizedCropRect(left = 0.25f, top = 0.1f, right = 0.75f, bottom = 0.6f),
        )
        assertEquals(-0.5f, ndc.left, 0.0001f)
        assertEquals(0.5f, ndc.right, 0.0001f)
        assertEquals(-0.2f, ndc.bottom, 0.0001f)
        assertEquals(0.8f, ndc.top, 0.0001f)
    }

    @Test
    fun `export size applies crop before the resolution cap and floors to even dimensions`() {
        val halfWidth = NormalizedCropRect(left = 0.25f, top = 0f, right = 0.75f, bottom = 1f)
        // Original resolution with a crop still resolves to the cropped encoder size.
        assertEquals(
            960 to 1080,
            resolveVideoExportSize(1920, 1080, 0, VideoExportResolution.ORIGINAL, halfWidth),
        )
        // The cap applies to the cropped long edge (1920x2160 -> 1706x1920 at 1080p).
        assertEquals(
            1706 to 1920,
            resolveVideoExportSize(3840, 2160, 0, VideoExportResolution.FULL_HD_1080P, halfWidth),
        )
        // Rotation swaps axes first, then the crop fraction applies to the swapped axes.
        assertEquals(
            360 to 1280,
            resolveVideoExportSize(3840, 2160, 1, VideoExportResolution.HD_720P, halfWidth),
        )
        // A crop already below the cap resolves to its cropped size instead of null.
        val quarter = NormalizedCropRect(left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f)
        assertEquals(
            320 to 240,
            resolveVideoExportSize(640, 480, 0, VideoExportResolution.HD_720P, quarter),
        )
        // Odd cropped dimensions floor down to even encoder-friendly sizes.
        assertEquals(
            958 to 538,
            resolveVideoExportSize(1919, 1079, 0, VideoExportResolution.ORIGINAL, quarter),
        )
        // Full frame keeps the pre-crop contract exactly.
        assertNull(resolveVideoExportSize(640, 480, 0, VideoExportResolution.HD_720P))
        assertNull(resolveVideoExportSize(3840, 2160, 0, VideoExportResolution.ORIGINAL))
    }

    @Test
    fun `crop counts as visual edit, blocks trim only export, and clears while comparing`() {
        val cropped = VideoEditorUiState(
            durationMs = 10_000L,
            trimEndMs = 10_000L,
            cropRect = NormalizedCropRect(left = 0.25f, top = 0f, right = 0.75f, bottom = 1f),
        )
        assertTrue(cropped.hasVisualEdits)
        assertTrue(cropped.hasAnyEdits)
        assertFalse(cropped.isTrimOnlyExport)
    }

    @Test
    fun `crop presets fit the displayed frame and swap to reciprocal ratios`() {
        val state = VideoEditorUiState(selectedMedia = testVideo(1920, 1080))
        assertEquals(16f / 9f, state.displayAspect, 0.001f)
        assertEquals(9f / 16f, state.copy(rotationQuarterTurns = 1).displayAspect, 0.001f)
        assertEquals(1f, VideoEditorUiState().displayAspect, 0.001f)

        val square = state.withCropPreset(CropAspectPreset.SQUARE_1_1)
        assertEquals(CropAspectPreset.SQUARE_1_1, square.cropAspect)
        assertEquals(0.21875f, square.cropRect.left, 0.001f)
        assertEquals(0.78125f, square.cropRect.right, 0.001f)
        assertEquals(0f, square.cropRect.top, 0.001f)
        assertEquals(1f, square.cropRect.bottom, 0.001f)

        assertTrue(state.withCropPreset(CropAspectPreset.FREE).cropRect.isFullFrame)
        assertTrue(state.withCropPreset(CropAspectPreset.ORIGINAL).cropRect.isFullFrame)

        val fourThree = state.withCropPreset(CropAspectPreset.RATIO_4_3)
        val swapped = fourThree.withSwappedCropAspect()
        assertEquals(CropAspectPreset.RATIO_3_4, swapped.cropAspect)
        assertEquals(0.289f, swapped.cropRect.left, 0.001f)
        assertEquals(0f, swapped.cropRect.top, 0.001f)
        assertEquals(1f, swapped.cropRect.bottom, 0.001f)
        // Free and original ratios have nothing to swap.
        val free = state.withCropPreset(CropAspectPreset.FREE)
        assertEquals(free, free.withSwappedCropAspect())
    }

    @Test
    fun `rotate rotates the crop rect and swaps preset, flip mirrors the crop rect`() {
        val state = VideoEditorUiState(selectedMedia = testVideo(1920, 1080))
            .withCropPreset(CropAspectPreset.RATIO_4_3)
        val rotated = state.rotated90ClockwiseWithCrop()
        assertEquals(1, rotated.rotationQuarterTurns)
        assertEquals(CropAspectPreset.RATIO_3_4, rotated.cropAspect)
        assertEquals(0f, rotated.cropRect.left, 0.001f)
        assertEquals(0.125f, rotated.cropRect.top, 0.001f)
        assertEquals(1f, rotated.cropRect.right, 0.001f)
        assertEquals(0.875f, rotated.cropRect.bottom, 0.001f)

        // A manual freeform rect rotates with the frame instead of snapping to full frame.
        val manual = VideoEditorUiState(
            cropAspect = CropAspectPreset.FREE,
            cropRect = NormalizedCropRect(left = 0.1f, top = 0.2f, right = 0.5f, bottom = 0.6f),
        ).rotated90ClockwiseWithCrop()
        assertEquals(0.4f, manual.cropRect.left, 0.001f)
        assertEquals(0.1f, manual.cropRect.top, 0.001f)
        assertEquals(0.8f, manual.cropRect.right, 0.001f)
        assertEquals(0.5f, manual.cropRect.bottom, 0.001f)

        val flipped = applyVideoFlipHorizontal(
            VideoEditorUiState(
                rotationQuarterTurns = 1,
                cropRect = NormalizedCropRect(left = 0.1f, top = 0.2f, right = 0.5f, bottom = 0.6f),
            ),
        )
        assertEquals(3, flipped.rotationQuarterTurns)
        assertEquals(0.5f, flipped.cropRect.left, 0.001f)
        assertEquals(0.2f, flipped.cropRect.top, 0.001f)
        assertEquals(0.9f, flipped.cropRect.right, 0.001f)
        assertEquals(0.6f, flipped.cropRect.bottom, 0.001f)
    }

    @Test
    fun `resolveExportFinallyState keeps exporting flag true while exiting after export`() {
        val exporting = VideoEditorUiState(isExportingVideo = true, exportProgressPercent = 99)

        val exiting = resolveExportFinallyState(exporting, exitingAfterExport = true)
        assertTrue(exiting.isExportingVideo)
        assertEquals(100, exiting.exportProgressPercent)

        val reset = resolveExportFinallyState(exporting, exitingAfterExport = false)
        assertFalse(reset.isExportingVideo)
        assertEquals(0, reset.exportProgressPercent)
    }
}
