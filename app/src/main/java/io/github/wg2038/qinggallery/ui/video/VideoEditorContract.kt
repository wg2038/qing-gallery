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
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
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
 * Resolves the post-rotation output size for [resolution], or null when no
 * `Presentation` resize is needed (original size, unknown source, or already
 * at/below the cap — never upscale). Dimensions are floored to even numbers
 * for the encoder. Mirroring does not change the size, rotation does.
 */
fun resolveVideoExportSize(
    sourceWidth: Int,
    sourceHeight: Int,
    rotationQuarterTurns: Int,
    resolution: VideoExportResolution,
): Pair<Int, Int>? {
    val cap = resolution.targetLongEdgePx ?: return null
    if (sourceWidth <= 0 || sourceHeight <= 0) return null
    val swapped = ((rotationQuarterTurns % 4) + 4) % 4 % 2 != 0
    val effectiveWidth = if (swapped) sourceHeight else sourceWidth
    val effectiveHeight = if (swapped) sourceWidth else sourceHeight
    val longEdge = maxOf(effectiveWidth, effectiveHeight)
    if (longEdge <= cap) return null
    val scale = cap.toFloat() / longEdge.toFloat()
    val outWidth = (effectiveWidth * scale).toInt().coerceAtLeast(2) / 2 * 2
    val outHeight = (effectiveHeight * scale).toInt().coerceAtLeast(2) / 2 * 2
    return outWidth.coerceAtLeast(2) to outHeight.coerceAtLeast(2)
}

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
    // True only while the initial media row is resolving, so the stage can stay empty (the viewer
    // underneath shows through the entry fade) instead of flashing the pick-a-video prompt.
    val isLoading: Boolean = false,
) : UiState {
    val rotationDegrees: Int
        get() = ((rotationQuarterTurns % 4) + 4) % 4 * 90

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
        get() = hasColorEdits || flipHorizontal || rotationDegrees != 0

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
    data class SetMuteAudio(val mute: Boolean) : VideoEditorIntent
    data class SetPlaybackSpeed(val speed: Float) : VideoEditorIntent
    data object CyclePlaybackSpeed : VideoEditorIntent
    data object Rotate90Clockwise : VideoEditorIntent
    data object ToggleFlipHorizontal : VideoEditorIntent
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
