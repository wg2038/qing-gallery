package io.github.wg2038.qinggallery.ui.collections

import android.content.IntentSender
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove

data class CollectionsUiState(
    val isLoading: Boolean = true,
    val sortOrder: AlbumSortOrder = AlbumSortOrder.RECENT,
    val quickCards: List<QuickCollectionSummary> = emptyList(),
    val customAlbums: List<CustomAlbum> = emptyList(),
    val visibleAlbums: List<AlbumBucket> = emptyList(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
    val showHiddenSheet: Boolean = false,
    val showCreateAlbumDialog: Boolean = false,
    val renamingAlbum: CustomAlbum? = null,
    val customizingAlbum: CustomAlbum? = null,
    val customizingAlbumMedia: List<MediaItem> = emptyList(),
) : UiState

sealed interface CollectionsIntent : UiIntent {
    data class SortOrderChanged(val order: AlbumSortOrder) : CollectionsIntent
    data class TogglePinBucket(val bucketId: Long, val currentlyPinned: Boolean) : CollectionsIntent
    data class ToggleHideBucket(val bucketId: Long, val currentlyHidden: Boolean) : CollectionsIntent
    data object OpenHiddenSheet : CollectionsIntent
    data object CloseHiddenSheet : CollectionsIntent
    data object OpenCreateAlbumDialog : CollectionsIntent
    data object CloseCreateAlbumDialog : CollectionsIntent
    data class CreateCustomAlbum(val name: String) : CollectionsIntent
    data class OpenRenameAlbumDialog(val album: CustomAlbum) : CollectionsIntent
    data object CloseRenameAlbumDialog : CollectionsIntent
    data class RenameCustomAlbum(val albumId: Long, val newName: String) : CollectionsIntent
    data class OpenCustomizeAlbumSheet(val album: CustomAlbum) : CollectionsIntent
    data object CloseCustomizeAlbumSheet : CollectionsIntent
    data class UpdateAlbumShape(val albumId: Long, val shape: AlbumCoverShape) : CollectionsIntent
    data class UpdateAlbumCoverMedia(val albumId: Long, val mediaId: Long?) : CollectionsIntent
    data class TogglePinCustomAlbum(val albumId: Long, val currentlyPinned: Boolean) : CollectionsIntent
    data class MoveCustomAlbum(val albumId: Long, val delta: Int) : CollectionsIntent
    data class DeleteCustomAlbum(val albumId: Long) : CollectionsIntent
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
    CUSTOM_ALBUM,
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
    val isCustomAlbum: Boolean = false,
    val customAlbum: CustomAlbum? = null,
    val customAlbums: List<CustomAlbum> = emptyList(),
    val trashRetentionDays: Int = 30,
    val expiredTrashIds: List<Long> = emptyList(),
    val items: List<MediaItem> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val showAddToAlbumSheet: Boolean = false,
    val showCustomizeSheet: Boolean = false,
    val showRenameDialog: Boolean = false,
    val showPinSetupForVault: Boolean = false,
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
    data object CleanExpiredTrashClicked : AlbumDetailIntent
    data object OpenAddToAlbumSheet : AlbumDetailIntent
    data object CloseAddToAlbumSheet : AlbumDetailIntent
    data class AddSelectedToAlbum(val albumId: Long) : AlbumDetailIntent
    data class CreateAlbumAndAddSelected(val name: String) : AlbumDetailIntent
    data object RemoveSelectedFromAlbumClicked : AlbumDetailIntent
    data object OpenCustomizeSheet : AlbumDetailIntent
    data object CloseCustomizeSheet : AlbumDetailIntent
    data class UpdateCustomAlbumShape(val shape: AlbumCoverShape) : AlbumDetailIntent
    data class UpdateCustomAlbumCover(val mediaId: Long?) : AlbumDetailIntent
    data object OpenRenameDialog : AlbumDetailIntent
    data object CloseRenameDialog : AlbumDetailIntent
    data class RenameCustomAlbum(val newName: String) : AlbumDetailIntent
    data object MoveSelectedToVaultClicked : AlbumDetailIntent
    data class PinConfiguredForVault(val pin: String) : AlbumDetailIntent
    data object DismissVaultPinSetup : AlbumDetailIntent
    data class VaultMoveCompleted(
        val pending: PendingVaultMove,
        val approved: Boolean,
    ) : AlbumDetailIntent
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
    data class LaunchVaultDeleteIntentSender(
        val intentSender: IntentSender,
        val pending: PendingVaultMove,
    ) : AlbumDetailEffect
    data class ShowMessage(
        @param:StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : AlbumDetailEffect
}
