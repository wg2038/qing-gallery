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
import io.github.wg2038.qinggallery.domain.repository.CustomAlbumRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.TrashCleanupUseCase
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * ViewModel backing [AlbumDetailScreen] for device folders, smart collections,
 * user custom virtual albums, and Android system Trash.
 */
class AlbumDetailViewModel(
    private val target: CollectionTarget,
    private val bucketId: Long,
    private val initialTitle: String,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val customAlbumRepository: CustomAlbumRepository,
    private val preferencesRepository: PreferencesRepository,
    private val vaultMoveCoordinator: VaultMoveCoordinator,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<AlbumDetailUiState, AlbumDetailIntent, AlbumDetailEffect>(
    initialState = AlbumDetailUiState(
        title = initialTitle,
        isTrash = target == CollectionTarget.QUICK_TRASH,
        isCustomAlbum = target == CollectionTarget.CUSTOM_ALBUM,
    ),
) {

    init {
        observeCollectionItems()
        observeCustomAlbumsList()
    }

    private fun observeCustomAlbumsList() {
        viewModelScope.launch {
            customAlbumRepository.observeCustomAlbums().collect { albums ->
                val currentAlbum = if (target == CollectionTarget.CUSTOM_ALBUM) {
                    albums.firstOrNull { it.id == bucketId }
                } else {
                    null
                }
                setState {
                    copy(
                        customAlbums = albums,
                        customAlbum = currentAlbum ?: customAlbum,
                        title = currentAlbum?.name ?: title,
                    )
                }
            }
        }
    }

    private fun observeCollectionItems() {
        viewModelScope.launch {
            if (target == CollectionTarget.CUSTOM_ALBUM) {
                customAlbumRepository.observeAlbumMedia(bucketId)
                    .flowOn(dispatchers.default)
                    .collect { items ->
                        val validIds = items.asSequence().map { it.id }.toHashSet()
                        setState {
                            copy(
                                items = items,
                                selectedIds = selectedIds.intersect(validIds),
                            )
                        }
                    }
            } else {
                combine(
                    mediaRepository.observeAllIndexedMedia(),
                    preferencesRepository.trashRetentionDays,
                ) { allItems, retentionDays ->
                    val filtered = filterItems(allItems).sortedByDescending { it.effectiveDateMillis }
                    val expiredIds = if (target == CollectionTarget.QUICK_TRASH) {
                        TrashCleanupUseCase.findExpiredTrashedItems(
                            items = filtered,
                            retentionDays = retentionDays,
                            nowMillis = System.currentTimeMillis(),
                        ).map { it.id }
                    } else {
                        emptyList()
                    }
                    Triple(filtered, retentionDays, expiredIds)
                }
                    .flowOn(dispatchers.default)
                    .collect { (items, retentionDays, expiredIds) ->
                        val validIds = items.asSequence().map { it.id }.toHashSet()
                        setState {
                            val resolvedTitle = if (target == CollectionTarget.BUCKET && items.isNotEmpty()) {
                                items.first().bucketName
                            } else {
                                title
                            }
                            copy(
                                title = resolvedTitle,
                                trashRetentionDays = retentionDays,
                                expiredTrashIds = expiredIds,
                                items = items,
                                selectedIds = selectedIds.intersect(validIds),
                            )
                        }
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
        CollectionTarget.CUSTOM_ALBUM ->
            emptyList()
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

            AlbumDetailIntent.CleanExpiredTrashClicked -> {
                val expiredSet = currentState.expiredTrashIds.toSet()
                val expiredItems = currentState.items.filter { it.id in expiredSet }
                launchPermanentDelete(expiredItems)
            }

            AlbumDetailIntent.OpenAddToAlbumSheet -> setState { copy(showAddToAlbumSheet = true) }
            AlbumDetailIntent.CloseAddToAlbumSheet -> setState { copy(showAddToAlbumSheet = false) }

            is AlbumDetailIntent.AddSelectedToAlbum -> {
                val ids = currentState.selectedIds.toList()
                setState { copy(showAddToAlbumSheet = false, selectedIds = emptySet()) }
                viewModelScope.launch {
                    customAlbumRepository.addMediaToAlbum(intent.albumId, ids)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_added_to_album, ids.size))
                }
            }

            is AlbumDetailIntent.CreateAlbumAndAddSelected -> {
                val ids = currentState.selectedIds.toList()
                setState { copy(showAddToAlbumSheet = false, selectedIds = emptySet()) }
                viewModelScope.launch {
                    customAlbumRepository.createAlbum(name = intent.name, initialMediaIds = ids)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_added_to_album, ids.size))
                }
            }

            AlbumDetailIntent.RemoveSelectedFromAlbumClicked -> {
                if (target != CollectionTarget.CUSTOM_ALBUM) return
                val ids = currentState.selectedIds.toList()
                if (ids.isEmpty()) return
                setState { copy(selectedIds = emptySet()) }
                viewModelScope.launch {
                    customAlbumRepository.removeMediaFromAlbum(bucketId, ids)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_removed_from_album, ids.size))
                }
            }

            AlbumDetailIntent.OpenCustomizeSheet -> setState { copy(showCustomizeSheet = true) }
            AlbumDetailIntent.CloseCustomizeSheet -> setState { copy(showCustomizeSheet = false) }

            is AlbumDetailIntent.UpdateCustomAlbumShape -> {
                if (target != CollectionTarget.CUSTOM_ALBUM) return
                viewModelScope.launch {
                    customAlbumRepository.updateCoverShape(bucketId, intent.shape)
                }
            }

            is AlbumDetailIntent.UpdateCustomAlbumCover -> {
                if (target != CollectionTarget.CUSTOM_ALBUM) return
                viewModelScope.launch {
                    customAlbumRepository.updateCoverMedia(bucketId, intent.mediaId)
                }
            }

            AlbumDetailIntent.OpenRenameDialog -> setState { copy(showRenameDialog = true) }
            AlbumDetailIntent.CloseRenameDialog -> setState { copy(showRenameDialog = false) }

            is AlbumDetailIntent.RenameCustomAlbum -> {
                setState { copy(showRenameDialog = false) }
                if (target != CollectionTarget.CUSTOM_ALBUM) return
                viewModelScope.launch {
                    customAlbumRepository.renameAlbum(bucketId, intent.newName)
                }
            }

            AlbumDetailIntent.MoveSelectedToVaultClicked -> startMoveSelectedToVault()

            is AlbumDetailIntent.PinConfiguredForVault -> {
                setState { copy(showPinSetupForVault = false) }
                viewModelScope.launch {
                    if (vaultMoveCoordinator.saveNewPin(intent.pin)) {
                        startMoveSelectedToVault()
                    }
                }
            }

            AlbumDetailIntent.DismissVaultPinSetup -> setState { copy(showPinSetupForVault = false) }

            is AlbumDetailIntent.VaultMoveCompleted -> {
                viewModelScope.launch {
                    val moved = vaultMoveCoordinator.finishMove(intent.pending, intent.approved)
                    if (moved > 0) {
                        setState { copy(selectedIds = emptySet()) }
                        sendEffect(AlbumDetailEffect.ShowMessage(R.string.vault_moved_in_msg, moved))
                    } else {
                        sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_system_action_cancelled))
                    }
                }
            }

            is AlbumDetailIntent.SystemWriteCompleted -> handleWriteCompleted(intent)
        }
    }

    private fun startMoveSelectedToVault() {
        val selected = selectedItems()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(selected)) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(AlbumDetailEffect.ShowMessage(R.string.viewer_action_failed))
                is VaultMovePrepResult.Ready -> sendEffect(
                    AlbumDetailEffect.LaunchVaultDeleteIntentSender(res.intentSender, res.pending),
                )
            }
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

    private fun toggleId(mediaId: Long) = setState {
        copy(selectedIds = if (mediaId in selectedIds) selectedIds - mediaId else selectedIds + mediaId)
    }

    private fun selectedItems(): List<MediaItem> =
        if (currentState.selectedIds.isEmpty()) emptyList() else currentState.items.filter { it.id in currentState.selectedIds }
}
