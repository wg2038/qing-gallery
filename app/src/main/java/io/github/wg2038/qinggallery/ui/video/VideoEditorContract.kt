package io.github.wg2038.qinggallery.ui.video

import android.graphics.Bitmap
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterCategory
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.CropHandle
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import kotlin.math.abs
import kotlin.math.roundToLong

val VIDEO_EDITOR_SPEED_OPTIONS: List<Float> = listOf(0.5f, 1f, 1.5f, 2f)

fun nextVideoPlaybackSpeed(currentSpeed: Float): Float {
    val idx = VIDEO_EDITOR_SPEED_OPTIONS.indexOfFirst { abs(it - currentSpeed) < 0.05f }
    val nextIdx = if (idx < 0) 1 else (idx + 1) % VIDEO_EDITOR_SPEED_OPTIONS.size
    return VIDEO_EDITOR_SPEED_OPTIONS[nextIdx]
}

fun formatVideoSpeedLabel(speed: Float): String = when {
    abs(speed - 0.5f) < 0.05f -> "0.5x"
    abs(speed - 1.5f) < 0.05f -> "1.5x"
    abs(speed - 2f) < 0.05f -> "2x"
    else -> "1x"
}

enum class VideoEditorTab {
    TRIM,
    CROP,
    FILTER,
    ADJUST,
}

/** High-frequency colour sliders offered in the video adjust tab. */
enum class VideoAdjustKind {
    BRIGHTNESS,
    CONTRAST,
    SATURATION,
    WARMTH,
}

fun videoAdjustmentValue(adjustments: EditorAdjustments, kind: VideoAdjustKind): Float =
    when (kind) {
        VideoAdjustKind.BRIGHTNESS -> adjustments.brightness
        VideoAdjustKind.CONTRAST -> adjustments.contrast
        VideoAdjustKind.SATURATION -> adjustments.saturation
        VideoAdjustKind.WARMTH -> adjustments.warmth
    }

fun videoAdjustmentRange(kind: VideoAdjustKind): ClosedFloatingPointRange<Float> = when (kind) {
    VideoAdjustKind.BRIGHTNESS -> -0.45f..0.45f
    VideoAdjustKind.CONTRAST -> 0.55f..1.75f
    VideoAdjustKind.SATURATION -> 0f..1.9f
    VideoAdjustKind.WARMTH -> -0.8f..0.8f
}

fun withVideoAdjustmentValue(
    base: EditorAdjustments,
    kind: VideoAdjustKind,
    value: Float,
): EditorAdjustments {
    val clamped = value.coerceIn(videoAdjustmentRange(kind))
    return when (kind) {
        VideoAdjustKind.BRIGHTNESS -> base.copy(brightness = clamped)
        VideoAdjustKind.CONTRAST -> base.copy(contrast = clamped)
        VideoAdjustKind.SATURATION -> base.copy(saturation = clamped)
        VideoAdjustKind.WARMTH -> base.copy(warmth = clamped)
    }
}

/**
 * Export size presets expressed as a long-edge cap so portrait clips keep
 * their orientation instead of collapsing to a short-edge height.
 */
enum class VideoExportResolution(val targetLongEdgePx: Int?) {
    ORIGINAL(null),
    FULL_HD_1080P(1920),
    HD_720P(1280),
}

/**
 * Converts encoded video pixel dimensions ([rawWidth] x [rawHeight]) and container
 * rotation metadata ([rotationDegrees]) into display-oriented dimensions.
 * Media3 Transformer applies container rotation before running `videoEffects`,
 * so resize targets must be computed from display-oriented axes.
 */
fun resolveDisplayedVideoSize(
    rawWidth: Int,
    rawHeight: Int,
    rotationDegrees: Int,
): Pair<Int, Int> {
    if (rawWidth <= 0 || rawHeight <= 0) return rawWidth to rawHeight
    val swapAxes = ((rotationDegrees % 180) + 180) % 180 != 0
    return if (swapAxes) rawHeight to rawWidth else rawWidth to rawHeight
}

/**
 * Display-oriented aspect (width / height) of a video after [rotationQuarterTurns].
 * Falls back to square for unknown dimensions so crop fitting stays well-defined.
 */
fun videoDisplayAspect(sourceWidth: Int, sourceHeight: Int, rotationQuarterTurns: Int): Float {
    if (sourceWidth <= 0 || sourceHeight <= 0) return 1f
    val base = sourceWidth.toFloat() / sourceHeight.toFloat()
    val swapped = ((rotationQuarterTurns % 4) + 4) % 4 % 2 != 0
    return if (swapped) 1f / base else base
}

/** Media3 `Crop` bounds in OpenGL NDC space: X right, Y up, both in [-1, 1]. */
data class VideoCropNdc(
    val left: Float,
    val right: Float,
    val bottom: Float,
    val top: Float,
)

/** Maps a top-left-origin normalized crop rect onto Media3 `Crop(left, right, bottom, top)`. */
fun videoCropRectToNdc(cropRect: NormalizedCropRect): VideoCropNdc = VideoCropNdc(
    left = cropRect.left * 2f - 1f,
    right = cropRect.right * 2f - 1f,
    bottom = 1f - cropRect.bottom * 2f,
    top = 1f - cropRect.top * 2f,
)

/**
 * Resolves the post-rotation, post-crop output size for [resolution], or null when no
 * `Presentation` resize is needed (accurate size already, unknown source, or already
 * at/below the cap — never upscale). A non-full crop always resolves to the even-floored
 * cropped dimensions so the encoder receives the cropped frame at its real size.
 * Mirroring does not change the size, rotation and crop do.
 */
fun resolveVideoExportSize(
    sourceWidth: Int,
    sourceHeight: Int,
    rotationQuarterTurns: Int,
    resolution: VideoExportResolution,
    cropRect: NormalizedCropRect = NormalizedCropRect(),
): Pair<Int, Int>? {
    if (sourceWidth <= 0 || sourceHeight <= 0) return null
    val swapped = ((rotationQuarterTurns % 4) + 4) % 4 % 2 != 0
    val effectiveWidth = if (swapped) sourceHeight else sourceWidth
    val effectiveHeight = if (swapped) sourceWidth else sourceHeight
    val croppedWidth = effectiveWidth * cropRect.width
    val croppedHeight = effectiveHeight * cropRect.height
    fun floorEven(value: Float): Int = (value.toInt() / 2 * 2).coerceAtLeast(2)
    val cap = resolution.targetLongEdgePx
        ?: return if (cropRect.isFullFrame) {
            null
        } else {
            floorEven(croppedWidth) to floorEven(croppedHeight)
        }
    val longEdge = maxOf(croppedWidth, croppedHeight)
    if (longEdge <= cap) {
        return if (cropRect.isFullFrame) {
            null
        } else {
            floorEven(croppedWidth) to floorEven(croppedHeight)
        }
    }
    val scale = cap.toFloat() / longEdge
    return floorEven(croppedWidth * scale) to floorEven(croppedHeight * scale)
}

/** Rotates a normalized crop rect 90 degrees clockwise, as a quarter-turned frame presents it. */
fun rotateCropRect90Clockwise(rect: NormalizedCropRect): NormalizedCropRect =
    NormalizedCropRect(
        left = (1f - rect.bottom).coerceIn(0f, 1f),
        top = rect.left.coerceIn(0f, 1f),
        right = (1f - rect.top).coerceIn(0f, 1f),
        bottom = rect.right.coerceIn(0f, 1f),
    )

/** Selecting a preset refits a centered crop rect at that ratio in the displayed frame. */
fun VideoEditorUiState.withCropPreset(preset: CropAspectPreset): VideoEditorUiState {
    val ratio = preset.resolveRatio(displayAspect)
    return copy(
        cropAspect = preset,
        cropRect = NormalizedCropRect.fitAspect(ratio, displayAspect),
    )
}

/** Swaps a fixed-ratio preset to its reciprocal (4:3 <-> 3:4) and refits the centered rect. */
fun VideoEditorUiState.withSwappedCropAspect(): VideoEditorUiState {
    if (cropAspect.ratio == null) return this
    val nextPreset = cropAspect.swapped()
    return copy(
        cropAspect = nextPreset,
        cropRect = NormalizedCropRect.fitAspect(nextPreset.ratio, displayAspect),
    )
}

/**
 * Rotates 90 degrees clockwise: the crop rect itself rotates with the frame and a fixed
 * ratio preset swaps to its reciprocal, matching the image editor transform semantics.
 */
fun VideoEditorUiState.rotated90ClockwiseWithCrop(): VideoEditorUiState =
    copy(
        rotationQuarterTurns = rotationQuarterTurns + 1,
        cropAspect = cropAspect.swapped(),
        cropRect = rotateCropRect90Clockwise(cropRect),
    )

data class VideoEditorUiState(
    val selectedMedia: MediaItem? = null,
    val availableVideos: List<MediaItem> = emptyList(),
    val showMediaPicker: Boolean = false,
    val durationMs: Long = 0L,
    val currentPositionMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val muteAudio: Boolean = false,
    val playbackSpeed: Float = 1f,
    val rotationQuarterTurns: Int = 0,
    val cropRect: NormalizedCropRect = NormalizedCropRect(),
    val cropAspect: CropAspectPreset = CropAspectPreset.FREE,
    val timelineThumbnails: List<Bitmap> = emptyList(),
    val isLoadingThumbnails: Boolean = false,
    val isPlaying: Boolean = false,
    val isExportingVideo: Boolean = false,
    val exportProgressPercent: Int = 0,
    val isExtractingFrame: Boolean = false,
    val activeTab: VideoEditorTab = VideoEditorTab.TRIM,
    val isComparingOriginal: Boolean = false,
    val flipHorizontal: Boolean = false,
    val filterPreset: EditorFilterPreset = EditorFilterPreset.ORIGINAL,
    val filterIntensity: Float = 1f,
    val filterCategory: EditorFilterCategory = EditorFilterCategory.ALL,
    val adjustments: EditorAdjustments = EditorAdjustments(),
    val activeAdjustKind: VideoAdjustKind = VideoAdjustKind.BRIGHTNESS,
    val exportResolution: VideoExportResolution = VideoExportResolution.ORIGINAL,
    val resolvedDisplayWidth: Int = 0,
    val resolvedDisplayHeight: Int = 0,
    // True only while the initial media row is resolving, so the stage can stay empty (the viewer
    // underneath shows through the entry fade) instead of flashing the pick-a-video prompt.
    val isLoading: Boolean = false,
) : UiState {
    val rotationDegrees: Int
        get() = ((rotationQuarterTurns % 4) + 4) % 4 * 90

    /** Display-oriented source aspect after the user rotation, for crop preset fitting. */
    val displayAspect: Float
        get() = videoDisplayAspect(
            sourceWidth = resolvedDisplayWidth.takeIf { it > 0 } ?: (selectedMedia?.width ?: 0),
            sourceHeight = resolvedDisplayHeight.takeIf { it > 0 } ?: (selectedMedia?.height ?: 0),
            rotationQuarterTurns = rotationQuarterTurns,
        )

    /**
     * Crop actually applied to the preview: cleared to the full frame while the long-press
     * compare pill is held, so comparing always shows the uncropped original orientation.
     */
    val previewCropRect: NormalizedCropRect?
        get() = if (isComparingOriginal || cropRect.isFullFrame) null else cropRect

    val trimmedDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)

    val effectiveDurationMs: Long
        get() = (trimmedDurationMs.toDouble() / playbackSpeed.coerceAtLeast(0.25f))
            .roundToLong()
            .coerceAtLeast(0L)

    /** Combined filter + adjust matrix, derived so it can never go stale. */
    val colorMatrix4x5: FloatArray
        get() = ImageEditorMath.buildCombinedColorMatrix4x5(
            adjustments,
            filterPreset,
            filterIntensity,
        )

    /** Preview matrix: cleared while the long-press compare pill is held. */
    val previewColorMatrix4x5: FloatArray?
        get() = if (isComparingOriginal) null else colorMatrix4x5

    /** Intensity-scaled nonlinear optical terms for the active preset. */
    val opticalSpec: EditorFilterSpec?
        get() = ImageEditorMath.effectiveOpticalSpec(filterPreset, filterIntensity)

    /** Preview optical terms: cleared while comparing against the original. */
    val previewOpticalSpec: EditorFilterSpec?
        get() = if (isComparingOriginal) null else opticalSpec

    val hasColorEdits: Boolean
        get() = (filterPreset != EditorFilterPreset.ORIGINAL && filterIntensity > 0.005f) ||
            !adjustments.isDefault

    val hasVisualEdits: Boolean
        get() = hasColorEdits || flipHorizontal || rotationDegrees != 0 || !cropRect.isFullFrame

    val hasAnyEdits: Boolean
        get() = hasVisualEdits ||
            muteAudio ||
            abs(playbackSpeed - 1f) > 0.01f ||
            exportResolution != VideoExportResolution.ORIGINAL ||
            trimStartMs > 0L ||
            (durationMs > 0L && trimEndMs in 0 until durationMs)

    /**
     * True only when the export is a pure trim: no visual effect, geometry,
     * speed, mute or resize change, so Media3 can take its lossless trim path.
     */
    val isTrimOnlyExport: Boolean
        get() = !hasVisualEdits &&
            !muteAudio &&
            abs(playbackSpeed - 1f) <= 0.01f &&
            exportResolution == VideoExportResolution.ORIGINAL
}

sealed interface VideoEditorIntent : UiIntent {
    data class PickVideo(val media: MediaItem) : VideoEditorIntent
    data object OpenMediaPicker : VideoEditorIntent
    data object DismissMediaPicker : VideoEditorIntent
    data class UpdateTrimRange(val startMs: Long, val endMs: Long) : VideoEditorIntent
    data class UpdatePlaybackPosition(val positionMs: Long, val playing: Boolean) : VideoEditorIntent
    data class UpdateDurationIfUnknown(val durationMs: Long) : VideoEditorIntent
    data class UpdateVideoDimensions(val width: Int, val height: Int) : VideoEditorIntent
    data class SetMuteAudio(val mute: Boolean) : VideoEditorIntent
    data class SetPlaybackSpeed(val speed: Float) : VideoEditorIntent
    data object CyclePlaybackSpeed : VideoEditorIntent
    data object Rotate90Clockwise : VideoEditorIntent
    data object ToggleFlipHorizontal : VideoEditorIntent
    data class SelectCropPreset(val preset: CropAspectPreset) : VideoEditorIntent
    data object SwapCropAspect : VideoEditorIntent
    data class UpdateCropDrag(
        val handle: CropHandle,
        val dxFraction: Float,
        val dyFraction: Float,
    ) : VideoEditorIntent
    data class SeekTo(val positionMs: Long) : VideoEditorIntent
    data object TogglePlayPause : VideoEditorIntent
    data object ExtractCurrentFrame : VideoEditorIntent
    data object ExportTrimmedVideo : VideoEditorIntent
    data object CancelExport : VideoEditorIntent
    data class SelectTab(val tab: VideoEditorTab) : VideoEditorIntent
    data class SetComparingOriginal(val active: Boolean) : VideoEditorIntent
    data class SelectFilterPreset(val preset: EditorFilterPreset) : VideoEditorIntent
    data class SetFilterIntensity(val intensity: Float) : VideoEditorIntent
    data class SelectFilterCategory(val category: EditorFilterCategory) : VideoEditorIntent
    data class SelectAdjustKind(val kind: VideoAdjustKind) : VideoEditorIntent
    data class UpdateAdjustmentValue(val kind: VideoAdjustKind, val value: Float) : VideoEditorIntent
    data class SelectExportResolution(val resolution: VideoExportResolution) : VideoEditorIntent
    data object ResetAllEdits : VideoEditorIntent
}

sealed interface VideoEditorEffect : UiEffect {
    data class SeekPlayerTo(val positionMs: Long) : VideoEditorEffect
    data class SetPlayerPlaying(val play: Boolean) : VideoEditorEffect
    data class ShowMessage(val messageRes: Int) : VideoEditorEffect
    data object VideoExportedExit : VideoEditorEffect
}
