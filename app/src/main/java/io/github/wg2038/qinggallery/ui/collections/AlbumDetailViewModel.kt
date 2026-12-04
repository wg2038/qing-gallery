package io.github.wg2038.qinggallery.ui.collections

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * ViewModel backing [AlbumDetailScreen] for both standard device folders / smart collections
 * and Android system Trash (supporting Restore and Permanent Delete).
 */
class AlbumDetailViewModel(
    private val target: CollectionTarget,
    private val bucketId: Long,
    private val initialTitle: String,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<AlbumDetailUiState, AlbumDetailIntent, AlbumDetailEffect>(
    initialState = AlbumDetailUiState(
        title = initialTitle,
        isTrash = target == CollectionTarget.QUICK_TRASH,
    ),
) {

    init {
        observeCollectionItems()
    }

    private fun observeCollectionItems() {
        viewModelScope.launch {
            mediaRepository.observeAllIndexedMedia()
                .map { allItems ->
                    filterItems(allItems).sortedByDescending { it.effectiveDateMillis }
                }
                .flowOn(dispatchers.default)
                .collect { items ->
                    val validIds = items.asSequence().map { it.id }.toHashSet()
                    setState {
                        val resolvedTitle = if (target == CollectionTarget.BUCKET && items.isNotEmpty()) {
                            items.first().bucketName
                        } else {
                            title
                        }
                        copy(
                            title = resolvedTitle,
                            items = items,
                            selectedIds = selectedIds.intersect(validIds),
                        )
                    }
                }
        }
    }

    private fun filterItems(allItems: List<MediaItem>): List<MediaItem> = when (target) {
        CollectionTarget.QUICK_FAVORITES ->
            aggregationUseCase.filterForQuickCollection(allItems, QuickCollectionType.FAVORITES)
        CollectionTarget.QUICK_TRASH ->
            aggregationUseCase.filterForQuickCollection(allItems, QuickCollectionType.TRASH)
        CollectionTarget.QUICK_VIDEOS ->
            aggregationUseCase.filterForQuickCollection(allItems, QuickCollectionType.VIDEOS)
        CollectionTarget.QUICK_SCREENSHOTS ->
            aggregationUseCase.filterForQuickCollection(allItems, QuickCollectionType.SCREENSHOTS)
        CollectionTarget.QUICK_GIFS ->
            aggregationUseCase.filterForQuickCollection(allItems, QuickCollectionType.GIFS)
        CollectionTarget.QUICK_DOCUMENTS ->
            aggregationUseCase.filterForQuickCollection(allItems, QuickCollectionType.DOCUMENTS)
        CollectionTarget.BUCKET ->
            allItems.filter { !it.isTrashed && it.bucketId == bucketId }
    }

    override fun onIntent(intent: AlbumDetailIntent) {
        when (intent) {
            is AlbumDetailIntent.ItemTapped -> {
                if (currentState.isSelectionMode) {
                    toggleId(intent.media.id)
                } else {
                    sendEffect(AlbumDetailEffect.OpenViewer(intent.media.id))
                }
            }

            is AlbumDetailIntent.ToggleSelection -> toggleId(intent.mediaId)

            AlbumDetailIntent.SelectAllClicked -> {
                val allIds = currentState.items.map { it.id }.toSet()
                setState {
                    val next = if (selectedIds.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
                    copy(selectedIds = next)
                }
            }

            AlbumDetailIntent.ClearSelectionClicked -> setState { copy(selectedIds = emptySet()) }

            AlbumDetailIntent.ShareSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isNotEmpty()) {
                    sendEffect(AlbumDetailEffect.LaunchShareChooser(selected))
                }
            }

            AlbumDetailIntent.FavoriteSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val targetFav = !selected.all { it.isFavorite }
                val sender = SystemMediaRequests.createFavoriteIntentSender(
                    context = appContext,
                    uris = selected.map { it.contentUri.toUri() },
                    isFavorite = targetFav,
                ) ?: return
                sendEffect(
                    AlbumDetailEffect.LaunchSystemIntentSender(
                        intentSender = sender,
                        action = if (targetFav) DetailWriteAction.FAVORITE else DetailWriteAction.UNFAVORITE,
                        targetIds = selected.map { it.id },
                    ),
                )
            }

            AlbumDetailIntent.TrashSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val sender = SystemMediaRequests.createTrashIntentSender(
                    context = appContext,
                    uris = selected.map { it.contentUri.toUri() },
                    isTrashed = true,
                ) ?: return
                sendEffect(
                    AlbumDetailEffect.LaunchSystemIntentSender(
                        intentSender = sender,
                        action = DetailWriteAction.TRASH,
                        targetIds = selected.map { it.id },
                    ),
                )
            }

            AlbumDetailIntent.RestoreSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val sender = SystemMediaRequests.createTrashIntentSender(
                    context = appContext,
                    uris = selected.map { it.contentUri.toUri() },
                    isTrashed = false,
                ) ?: return
                sendEffect(
                    AlbumDetailEffect.LaunchSystemIntentSender(
                        intentSender = sender,
                        action = DetailWriteAction.RESTORE,
                        targetIds = selected.map { it.id },
                    ),
                )
            }

            AlbumDetailIntent.DeleteSelectedForeverClicked -> {
                launchPermanentDelete(selectedItems())
            }

            AlbumDetailIntent.EmptyTrashClicked -> {
                launchPermanentDelete(currentState.items)
            }

            is AlbumDetailIntent.SystemWriteCompleted -> handleWriteCompleted(intent)
        }
    }

    private fun launchPermanentDelete(items: List<MediaItem>) {
        if (items.isEmpty()) return
        val sender = SystemMediaRequests.createDeleteIntentSender(
            context = appContext,
            uris = items.map { it.contentUri.toUri() },
        ) ?: return
        sendEffect(
            AlbumDetailEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = DetailWriteAction.DELETE_FOREVER,
                targetIds = items.map { it.id },
            ),
        )
    }

    private fun handleWriteCompleted(intent: AlbumDetailIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_system_action_cancelled))
            return
        }
        viewModelScope.launch {
            when (intent.action) {
                DetailWriteAction.FAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                DetailWriteAction.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                DetailWriteAction.TRASH -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                    setState { copy(selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_trash_confirmed, intent.targetIds.size))
                }

                DetailWriteAction.RESTORE -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                    setState { copy(selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_restored_confirmed, intent.targetIds.size))
                }

                DetailWriteAction.DELETE_FOREVER -> {
                    mediaRepository.removeDeletedIds(intent.targetIds)
                    setState { copy(selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_deleted_forever_confirmed, intent.targetIds.size))
                }
            }
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        }
    }

    private fun toggleId(mediaId: Long) {
        setState {
            val next = if (mediaId in selectedIds) selectedIds - mediaId else selectedIds + mediaId
            copy(selectedIds = next)
        }
    }

    private fun selectedItems(): List<MediaItem> {
        val selected = currentState.selectedIds
        return if (selected.isEmpty()) emptyList() else currentState.items.filter { it.id in selected }
    }
}
