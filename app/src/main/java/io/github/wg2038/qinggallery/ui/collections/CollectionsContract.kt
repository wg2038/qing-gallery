package io.github.wg2038.qinggallery.ui.collections

import android.content.IntentSender
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

data class CollectionsUiState(
    val isLoading: Boolean = true,
    val sortOrder: AlbumSortOrder = AlbumSortOrder.RECENT,
    val quickCards: List<QuickCollectionSummary> = emptyList(),
    val visibleAlbums: List<AlbumBucket> = emptyList(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
    val showHiddenSheet: Boolean = false,
) : UiState

sealed interface CollectionsIntent : UiIntent {
    data class SortOrderChanged(val order: AlbumSortOrder) : CollectionsIntent
    data class TogglePinBucket(val bucketId: Long, val currentlyPinned: Boolean) : CollectionsIntent
    data class ToggleHideBucket(val bucketId: Long, val currentlyHidden: Boolean) : CollectionsIntent
    data object OpenHiddenSheet : CollectionsIntent
    data object CloseHiddenSheet : CollectionsIntent
}

sealed interface CollectionsEffect : UiEffect

enum class CollectionTarget {
    QUICK_FAVORITES,
    QUICK_TRASH,
    QUICK_VIDEOS,
    QUICK_SCREENSHOTS,
    QUICK_GIFS,
    QUICK_DOCUMENTS,
    BUCKET,
    ;

    companion object {
        fun fromQuickType(type: QuickCollectionType): CollectionTarget = when (type) {
            QuickCollectionType.FAVORITES -> QUICK_FAVORITES
            QuickCollectionType.TRASH -> QUICK_TRASH
            QuickCollectionType.VIDEOS -> QUICK_VIDEOS
            QuickCollectionType.SCREENSHOTS -> QUICK_SCREENSHOTS
            QuickCollectionType.GIFS -> QUICK_GIFS
            QuickCollectionType.DOCUMENTS -> QUICK_DOCUMENTS
        }
    }
}

enum class DetailWriteAction {
    FAVORITE,
    UNFAVORITE,
    TRASH,
    RESTORE,
    DELETE_FOREVER,
}

data class AlbumDetailUiState(
    val title: String = "",
    val isTrash: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
) : UiState {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

sealed interface AlbumDetailIntent : UiIntent {
    data class ItemTapped(val media: MediaItem) : AlbumDetailIntent
    data class ToggleSelection(val mediaId: Long) : AlbumDetailIntent
    data object SelectAllClicked : AlbumDetailIntent
    data object ClearSelectionClicked : AlbumDetailIntent
    data object ShareSelectedClicked : AlbumDetailIntent
    data object FavoriteSelectedClicked : AlbumDetailIntent
    data object TrashSelectedClicked : AlbumDetailIntent
    data object RestoreSelectedClicked : AlbumDetailIntent
    data object DeleteSelectedForeverClicked : AlbumDetailIntent
    data object EmptyTrashClicked : AlbumDetailIntent
    data class SystemWriteCompleted(
        val action: DetailWriteAction,
        val targetIds: List<Long>,
        val approved: Boolean,
    ) : AlbumDetailIntent
}

sealed interface AlbumDetailEffect : UiEffect {
    data class OpenViewer(val mediaId: Long) : AlbumDetailEffect
    data class LaunchShareChooser(val items: List<MediaItem>) : AlbumDetailEffect
    data class LaunchSystemIntentSender(
        val intentSender: IntentSender,
        val action: DetailWriteAction,
        val targetIds: List<Long>,
    ) : AlbumDetailEffect
    data class ShowMessage(
        @param:StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : AlbumDetailEffect
}
