package io.github.wg2038.qinggallery.ui.collections

import android.content.IntentSender
import androidx.annotation.AnyRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.usecase.FastScrollSection
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove
import java.util.Locale

data class CollectionsUiState(
    val isLoading: Boolean = true,
    val albumGridColumns: AlbumGridColumns = AlbumGridColumns.TWO,
    val quickCards: List<QuickCollectionSummary> = emptyList(),
    val visibleAlbums: List<AlbumBucket> = emptyList(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
    val placesCount: Int = 0,
    val showHiddenSheet: Boolean = false,
) : UiState

sealed interface CollectionsIntent : UiIntent {
    data class AlbumGridColumnsChanged(val columns: AlbumGridColumns) : CollectionsIntent
    data object CycleAlbumGridColumns : CollectionsIntent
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
    PLACE,
    BUCKET,
    ;

    companion object {
        fun fromQuickType(type: QuickCollectionType): CollectionTarget = when (type) {
            QuickCollectionType.FAVORITES -> QUICK_FAVORITES
            QuickCollectionType.TRASH -> QUICK_TRASH
            QuickCollectionType.VIDEOS -> QUICK_VIDEOS
            QuickCollectionType.SCREENSHOTS -> QUICK_SCREENSHOTS
            QuickCollectionType.GIFS -> QUICK_GIFS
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
    val fastScrollSections: List<FastScrollSection> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val isSelectionActive: Boolean = false,
    val showPinSetupForVault: Boolean = false,
    val pendingPermanentDeleteItems: List<MediaItem> = emptyList(),
) : UiState {
    val isSelectionMode: Boolean get() = isSelectionActive || selectedIds.isNotEmpty()
}

sealed interface AlbumDetailIntent : UiIntent {
    data class RefreshDateFormatter(
        val todayLabel: String,
        val yesterdayLabel: String,
        val locale: Locale,
    ) : AlbumDetailIntent
    data class ItemTapped(val media: MediaItem) : AlbumDetailIntent
    data class ToggleSelection(val mediaId: Long) : AlbumDetailIntent
    data object EnterSelectionModeClicked : AlbumDetailIntent
    data object SelectAllClicked : AlbumDetailIntent
    data object ClearSelectionClicked : AlbumDetailIntent
    data object ShareSelectedClicked : AlbumDetailIntent
    data object FavoriteSelectedClicked : AlbumDetailIntent
    data object TrashSelectedClicked : AlbumDetailIntent
    data class UndoTrash(val items: List<MediaItem>) : AlbumDetailIntent
    data object RestoreSelectedClicked : AlbumDetailIntent
    data object DeleteSelectedForeverClicked : AlbumDetailIntent
    data object EmptyTrashClicked : AlbumDetailIntent
    data object ConfirmPermanentDelete : AlbumDetailIntent
    data object DismissPermanentDeleteDialog : AlbumDetailIntent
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
    data class ShowTrashUndoSnackbar(val items: List<MediaItem>) : AlbumDetailEffect
    data class ShowMessage(
        @param:AnyRes val messageRes: Int,
        val arg: Int? = null,
        /** Set when [messageRes] points at a `<plurals>` resource and [arg] is its quantity. */
        val isPlural: Boolean = false,
    ) : AlbumDetailEffect
}
