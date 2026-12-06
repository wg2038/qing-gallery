package io.github.wg2038.qinggallery.ui.viewer

import android.content.IntentSender
import android.net.Uri
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.data.media.MotionPhotoInfo
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove
import java.io.File

enum class ViewerWriteAction {
    FAVORITE,
    UNFAVORITE,
    TRASH,
    RESTORE,
    DELETE_FOREVER,
}

/**
 * Immutable UI state for the immersive fullscreen media viewer.
 */
data class MediaViewerUiState(
    val items: List<MediaItem> = emptyList(),
    val initialMediaId: Long = -1L,
    val isTrashScope: Boolean = false,
    val trashRetentionDays: Int = 30,
    val currentIndex: Int = 0,
    val showChrome: Boolean = true,
    val isMuted: Boolean = true,
    val autoPlayVideo: Boolean = true,
    val showExifSheet: Boolean = false,
    val isLoadingExif: Boolean = false,
    val currentExif: ExifMetadata? = null,
    val hasLoadedLibrary: Boolean = false,
    val currentMotionMediaId: Long? = null,
    val currentMotionInfo: MotionPhotoInfo? = null,
    val motionPreviewFile: File? = null,
    val isMotionPlaying: Boolean = false,
    val isMotionLoop: Boolean = false,
    val stripExifOnShare: Boolean = false,
    val showShareSheet: Boolean = false,
    val showPinSetupForVault: Boolean = false,
    val wallpaperPreviewItem: MediaItem? = null,
    val pendingTrashItem: MediaItem? = null,
    val pendingPermanentDeleteItem: MediaItem? = null,
) : UiState {
    val currentMedia: MediaItem?
        get() = items.getOrNull(currentIndex)

    val isCurrentMotionPhoto: Boolean
        get() = currentMotionInfo != null && currentMotionMediaId == currentMedia?.id

    val isTrashViewer: Boolean
        get() = isTrashScope || currentMedia?.isTrashed == true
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
    data class StripExifShareChanged(val strip: Boolean) : MediaViewerIntent
    data object ConfirmShareClicked : MediaViewerIntent
    data object CloseShareSheet : MediaViewerIntent
    data object ToggleFavoriteCurrentClicked : MediaViewerIntent
    data object TrashCurrentClicked : MediaViewerIntent
    data object ConfirmTrashCurrentClicked : MediaViewerIntent
    data object DismissTrashConfirmDialog : MediaViewerIntent
    data object RestoreCurrentClicked : MediaViewerIntent
    data object DeleteForeverCurrentClicked : MediaViewerIntent
    data object ConfirmPermanentDeleteCurrentClicked : MediaViewerIntent
    data object DismissPermanentDeleteDialog : MediaViewerIntent
    data class UndoTrashClicked(val items: List<MediaItem>) : MediaViewerIntent
    data object SetWallpaperClicked : MediaViewerIntent
    data object CloseWallpaperPreview : MediaViewerIntent
    data object ToggleMotionPlayback : MediaViewerIntent
    data object StartMotionHoldPlayback : MediaViewerIntent
    data object StopMotionPlayback : MediaViewerIntent
    data object ExportMotionVideoClicked : MediaViewerIntent
    data object ExtractStillFrameClicked : MediaViewerIntent
    data object MoveCurrentToVaultClicked : MediaViewerIntent
    data class PinConfiguredForVault(val pin: String) : MediaViewerIntent
    data object DismissVaultPinSetup : MediaViewerIntent
    data class VaultMoveCompleted(
        val pending: PendingVaultMove,
        val approved: Boolean,
    ) : MediaViewerIntent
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
    data class LaunchShareChooser(val item: MediaItem, val shareUri: Uri) : MediaViewerEffect
    data class LaunchSystemIntentSender(
        val intentSender: IntentSender,
        val action: ViewerWriteAction,
        val targetId: Long,
    ) : MediaViewerEffect
    data class LaunchVaultDeleteIntentSender(
        val intentSender: IntentSender,
        val pending: PendingVaultMove,
    ) : MediaViewerEffect
    data class CopyToClipboard(val label: String, val text: String) : MediaViewerEffect
    data class ShowTrashUndoSnackbar(val items: List<MediaItem>) : MediaViewerEffect
    data class ShowMessage(
        @param:StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : MediaViewerEffect
}
