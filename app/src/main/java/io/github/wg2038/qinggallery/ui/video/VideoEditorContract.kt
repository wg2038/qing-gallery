package io.github.wg2038.qinggallery.ui.video

import android.graphics.Bitmap
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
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
) : UiState {
    val rotationDegrees: Int
        get() = ((rotationQuarterTurns % 4) + 4) % 4 * 90

    val trimmedDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)

    val effectiveDurationMs: Long
        get() = (trimmedDurationMs.toDouble() / playbackSpeed.coerceAtLeast(0.25f))
            .roundToLong()
            .coerceAtLeast(0L)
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
    data class SeekTo(val positionMs: Long) : VideoEditorIntent
    data object TogglePlayPause : VideoEditorIntent
    data object ExtractCurrentFrame : VideoEditorIntent
    data object ExportTrimmedVideo : VideoEditorIntent
    data object CancelExport : VideoEditorIntent
}

sealed interface VideoEditorEffect : UiEffect {
    data class SeekPlayerTo(val positionMs: Long) : VideoEditorEffect
    data class SetPlayerPlaying(val play: Boolean) : VideoEditorEffect
    data class ShowMessage(val messageRes: Int) : VideoEditorEffect
    data object VideoExportedExit : VideoEditorEffect
}
