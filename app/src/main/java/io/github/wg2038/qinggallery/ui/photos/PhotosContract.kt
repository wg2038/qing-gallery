package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
import android.content.IntentSender
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MemoryCluster
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.MemoryStrings
import io.github.wg2038.qinggallery.domain.usecase.TimelineFeed
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove

internal fun buildPhotosDateFormatter(context: Context): DefaultTimelineDateFormatter =
    DefaultTimelineDateFormatter(
        todayLabel = context.getString(R.string.timeline_today),
        yesterdayLabel = context.getString(R.string.timeline_yesterday),
    )

internal fun buildPhotosMemoryStrings(context: Context): MemoryStrings = MemoryStrings(
    onThisDayTitle = context.getString(R.string.memory_on_this_day),
    yearsAgoSubtitle = { years -> context.getString(R.string.memory_years_ago, years) },
    lastWeekendTitle = context.getString(R.string.memory_last_weekend),
    lastWeekendSubtitle = { count -> context.getString(R.string.memory_moments_count, count) },
    recentHighlightsTitle = context.getString(R.string.memory_recent_highlights),
    recentHighlightsSubtitle = { count -> context.getString(R.string.memory_moments_count, count) },
    flashbackTitle = context.getString(R.string.memory_flashback),
    flashbackSubtitle = { year, month -> "$year-${month.toString().padStart(2, '0')}" },
)

enum class MediaActionType {
    FAVORITE,
    UNFAVORITE,
    TRASH,
}

data class ActivePhotoStack(
    val bestPickId: Long,
    val items: List<MediaItem>,
)

/**
 * Immutable UI state for the Photos timeline screen.
 */
data class PhotosUiState(
    val isInitialLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val densityMode: GridDensityMode = GridDensityMode.STANDARD_3,
    val stackSimilarPhotos: Boolean = true,
    val memories: List<MemoryCluster> = emptyList(),
    val timelineFeed: TimelineFeed = TimelineFeed(),
    val selectedIds: Set<Long> = emptySet(),
    val activeMemoryStory: MemoryCluster? = null,
    val activePhotoStack: ActivePhotoStack? = null,
    val customAlbums: List<CustomAlbum> = emptyList(),
    val showAddToAlbumSheet: Boolean = false,
    val showPinSetupForVault: Boolean = false,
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
    data class DensityModeChanged(val mode: GridDensityMode) : PhotosIntent
    data object CycleDensityClicked : PhotosIntent
    data class MediaTapped(val media: MediaItem, val stackItems: List<MediaItem> = emptyList()) : PhotosIntent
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
    data object MoveSelectedToVaultClicked : PhotosIntent
    data class PinConfiguredForVault(val pin: String) : PhotosIntent
    data object DismissVaultPinSetup : PhotosIntent
    data class VaultMoveCompleted(
        val pending: PendingVaultMove,
        val approved: Boolean,
    ) : PhotosIntent
    data object OpenAddToAlbumSheet : PhotosIntent
    data object CloseAddToAlbumSheet : PhotosIntent
    data class AddSelectedToAlbum(val albumId: Long) : PhotosIntent
    data class CreateAlbumAndAddSelected(val name: String) : PhotosIntent
    data object ClosePhotoStack : PhotosIntent
    data class OpenStackItemInViewer(val media: MediaItem) : PhotosIntent
    data class TrashStackItems(val items: List<MediaItem>) : PhotosIntent
    data class SystemWriteCompleted(
        val action: MediaActionType,
        val targetIds: List<Long>,
        val approved: Boolean,
    ) : PhotosIntent
    data class MemoryCardClicked(val cluster: MemoryCluster) : PhotosIntent
    data object CloseMemoryStory : PhotosIntent
}

/**
 * One-shot side effects emitted by [PhotosViewModel].
 */
sealed interface PhotosEffect : UiEffect {
    data class OpenMediaViewer(val mediaId: Long) : PhotosEffect
    data class LaunchShareChooser(val items: List<MediaItem>) : PhotosEffect
    data class LaunchSystemIntentSender(
        val intentSender: IntentSender,
        val action: MediaActionType,
        val targetIds: List<Long>,
    ) : PhotosEffect
    data class LaunchVaultDeleteIntentSender(
        val intentSender: IntentSender,
        val pending: PendingVaultMove,
    ) : PhotosEffect
    data class ShowMessage(
        @param:StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : PhotosEffect
}
