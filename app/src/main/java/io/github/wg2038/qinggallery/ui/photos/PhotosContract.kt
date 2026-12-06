package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
import android.content.IntentSender
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.TimelineFeed
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove
import java.util.Locale

internal fun buildPhotosDateFormatter(context: Context): DefaultTimelineDateFormatter {
    val activeLocale = context.resources.configuration.locales[0] ?: Locale.getDefault()
    return DefaultTimelineDateFormatter(
        todayLabel = context.getString(R.string.timeline_today),
        yesterdayLabel = context.getString(R.string.timeline_yesterday),
        locale = activeLocale,
    )
}

enum class MediaActionType {
    FAVORITE,
    UNFAVORITE,
    TRASH,
    RESTORE,
}

data class ActivePhotoStack(
    val bestPickId: Long,
    val items: List<MediaItem>,
)

/**
 * Immutable UI state for the distraction-free Photos timeline screen.
 */
data class PhotosUiState(
    val isInitialLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val densityMode: GridDensityMode = GridDensityMode.STANDARD_3,
    val stackSimilarPhotos: Boolean = true,
    val timelineFeed: TimelineFeed = TimelineFeed(),
    val selectedIds: Set<Long> = emptySet(),
    val activePhotoStack: ActivePhotoStack? = null,
    val showPinSetupForVault: Boolean = false,
    val showManageMediaGuideDialog: Boolean = false,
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
    data class UndoTrash(val items: List<MediaItem>) : PhotosIntent
    data object ManageMediaGuideEnableClicked : PhotosIntent
    data object ManageMediaGuideContinueSystemClicked : PhotosIntent
    data object DismissManageMediaGuideDialog : PhotosIntent
    data object MoveSelectedToVaultClicked : PhotosIntent
    data class PinConfiguredForVault(val pin: String) : PhotosIntent
    data object DismissVaultPinSetup : PhotosIntent
    data class VaultMoveCompleted(
        val pending: PendingVaultMove,
        val approved: Boolean,
    ) : PhotosIntent
    data object ClosePhotoStack : PhotosIntent
    data class OpenStackItemInViewer(val media: MediaItem) : PhotosIntent
    data class TrashStackItems(val items: List<MediaItem>) : PhotosIntent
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
    data class ShowTrashUndoSnackbar(val items: List<MediaItem>) : PhotosEffect
    data object LaunchManageMediaSettings : PhotosEffect
    data class ShowMessage(
        @param:StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : PhotosEffect
}
