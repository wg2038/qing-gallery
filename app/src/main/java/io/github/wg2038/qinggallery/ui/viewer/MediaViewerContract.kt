package io.github.wg2038.qinggallery.ui.viewer

import android.content.IntentSender
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaItem

enum class ViewerWriteAction {
    FAVORITE,
    UNFAVORITE,
    TRASH,
}

/**
 * Immutable UI state for the immersive fullscreen media viewer.
 */
data class MediaViewerUiState(
    val items: List<MediaItem> = emptyList(),
    val initialMediaId: Long = -1L,
    val currentIndex: Int = 0,
    val showChrome: Boolean = true,
    val isMuted: Boolean = true,
    val autoPlayVideo: Boolean = true,
    val showExifSheet: Boolean = false,
    val isLoadingExif: Boolean = false,
    val currentExif: ExifMetadata? = null,
    val hasLoadedLibrary: Boolean = false,
) : UiState {
    val currentMedia: MediaItem?
        get() = items.getOrNull(currentIndex)
}

/**
 * User and system intents for [MediaViewerViewModel].
 */
sealed interface MediaViewerIntent : UiIntent {
    data class PageChanged(val pageIndex: Int) : MediaViewerIntent
    data object ToggleChrome : MediaViewerIntent
    data object ToggleMute : MediaViewerIntent
    data object OpenExifSheet : MediaViewerIntent
    data object CloseExifSheet : MediaViewerIntent
    data object ShareCurrentClicked : MediaViewerIntent
    data object ToggleFavoriteCurrentClicked : MediaViewerIntent
    data object TrashCurrentClicked : MediaViewerIntent
    data object SetWallpaperClicked : MediaViewerIntent
    data class CopyTextClicked(val text: String) : MediaViewerIntent
    data class CopyExifSummaryClicked(val metadata: ExifMetadata) : MediaViewerIntent
    data class SystemWriteCompleted(
        val action: ViewerWriteAction,
        val targetId: Long,
        val approved: Boolean,
    ) : MediaViewerIntent
}

/**
 * One-shot side effects emitted by [MediaViewerViewModel].
 */
sealed interface MediaViewerEffect : UiEffect {
    data object CloseViewer : MediaViewerEffect
    data class LaunchShareChooser(val item: MediaItem) : MediaViewerEffect
    data class LaunchWallpaperChooser(val item: MediaItem) : MediaViewerEffect
    data class LaunchSystemIntentSender(
        val intentSender: IntentSender,
        val action: ViewerWriteAction,
        val targetId: Long,
    ) : MediaViewerEffect
    data class CopyToClipboard(val label: String, val text: String) : MediaViewerEffect
    data class ShowMessage(@param:StringRes val messageRes: Int) : MediaViewerEffect
}
