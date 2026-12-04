package io.github.wg2038.qinggallery.ui.video

import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem

data class VideoEditorUiState(
    val selectedMedia: MediaItem? = null,
    val availableVideos: List<MediaItem> = emptyList(),
    val showMediaPicker: Boolean = false,
    val durationMs: Long = 0L,
    val currentPositionMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val muteAudio: Boolean = false,
    val isPlaying: Boolean = false,
    val isExportingVideo: Boolean = false,
    val exportProgressPercent: Int = 0,
    val isExtractingFrame: Boolean = false,
) : UiState {
    val trimmedDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)
}

sealed interface VideoEditorIntent : UiIntent {
    data class PickVideo(val media: MediaItem) : VideoEditorIntent
    data object OpenMediaPicker : VideoEditorIntent
    data object DismissMediaPicker : VideoEditorIntent
    data class UpdateTrimRange(val startMs: Long, val endMs: Long) : VideoEditorIntent
    data class UpdatePlaybackPosition(val positionMs: Long, val playing: Boolean) : VideoEditorIntent
    data class UpdateDurationIfUnknown(val durationMs: Long) : VideoEditorIntent
    data class SetMuteAudio(val mute: Boolean) : VideoEditorIntent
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
