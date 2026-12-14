package io.github.wg2038.qinggallery.ui.photos

import android.content.IntentSender
import android.net.Uri
import androidx.annotation.AnyRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.TimelineFeed
import java.util.Locale

enum class MediaActionType {
    FAVORITE,
    UNFAVORITE,
    TRASH,
    RESTORE,
}

/**
 * Immutable UI state for the distraction-free Photos timeline screen.
 */
data class PhotosUiState(
    val isInitialLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val densityMode: GridDensityMode = GridDensityMode.STANDARD_3,
    val timelineFeed: TimelineFeed = TimelineFeed(),
    val selectedIds: Set<Long> = emptySet(),
) : UiState {
    val isSelectionMode: Boolean
        get() = selectedIds.isNotEmpty()

    val selectedCount: Int
        get() = selectedIds.size
}

/**
 * User and system intents for the Photos timeline screen.
 */
sealed interface PhotosIntent : UiIntent {
    data object SyncRequested : PhotosIntent
    data object ForceSyncRequested : PhotosIntent
    data class RefreshDateFormatter(
        val todayLabel: String,
        val yesterdayLabel: String,
        val locale: Locale,
    ) : PhotosIntent
    data class DensityModeChanged(val mode: GridDensityMode) : PhotosIntent
    data class MediaTapped(val media: MediaItem) : PhotosIntent
    data class ToggleSelection(val mediaId: Long) : PhotosIntent
    data class ToggleGroupSelection(val groupIds: List<Long>) : PhotosIntent
    data class ApplyDragSelection(
        val rangeIds: List<Long>,
        val baselineSelectedIds: Set<Long>,
    ) : PhotosIntent
    data object SelectAllClicked : PhotosIntent
    data object ClearSelectionClicked : PhotosIntent
    data object ShareSelectedClicked : PhotosIntent
    data object FavoriteSelectedClicked : PhotosIntent
    data object TrashSelectedClicked : PhotosIntent
    data class UndoTrash(val items: List<MediaItem>) : PhotosIntent
    data class SystemWriteCompleted(
        val action: MediaActionType,
        val targetIds: List<Long>,
        val approved: Boolean,
    ) : PhotosIntent
}

/**
 * One-shot side effects emitted by [PhotosViewModel].
 */
sealed interface PhotosEffect : UiEffect {
    data class OpenMediaViewer(val mediaId: Long) : PhotosEffect
    data class LaunchShareChooser(
        val items: List<MediaItem>,
        val uris: List<Uri>,
    ) : PhotosEffect
    data class LaunchSystemIntentSender(
        val intentSender: IntentSender,
        val action: MediaActionType,
        val targetIds: List<Long>,
    ) : PhotosEffect
    data class ShowTrashUndoSnackbar(val items: List<MediaItem>) : PhotosEffect
    data class ShowMessage(
        @param:AnyRes val messageRes: Int,
        val arg: Int? = null,
        /** Set when [messageRes] points at a `<plurals>` resource and [arg] is its quantity. */
        val isPlural: Boolean = false,
    ) : PhotosEffect
}
