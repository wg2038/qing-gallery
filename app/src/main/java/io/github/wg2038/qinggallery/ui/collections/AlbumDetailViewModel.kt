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
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.TrashCleanupUseCase
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel backing [AlbumDetailScreen] for device folders, smart collections,
 * and Android system Trash.
 */
class AlbumDetailViewModel(
    private val target: CollectionTarget,
    private val bucketId: Long,
    private val initialTitle: String,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val vaultMoveCoordinator: VaultMoveCoordinator,
    private val dispatchers: DispatcherProvider,
    private val placeKey: String = "",
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<AlbumDetailUiState, AlbumDetailIntent, AlbumDetailEffect>(
    initialState = AlbumDetailUiState(
        title = initialTitle,
        isTrash = target == CollectionTarget.QUICK_TRASH,
    ),
) {

    private var pendingTrashAfterPrompt: List<MediaItem> = emptyList()

    init {
        observeCollectionItems()
    }

    private fun observeCollectionItems() {
        viewModelScope.launch {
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
        CollectionTarget.PLACE ->
            LocationClusterUseCase.filterByPlaceKey(allItems, placeKey)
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
                val uris = selected.map { it.contentUri.toUri() }
                val ids = selected.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavorite(appContext, uris, isFavorite = targetFav)
                        }
                        if (ok) {
                            mediaRepository.applyFavoriteState(ids, isFavorite = targetFav)
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createFavoriteIntentSender(
                        context = appContext,
                        uris = uris,
                        isFavorite = targetFav,
                    ) ?: return@launch
                    sendEffect(
                        AlbumDetailEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = if (targetFav) DetailWriteAction.FAVORITE else DetailWriteAction.UNFAVORITE,
                            targetIds = ids,
                        ),
                    )
                }
            }

            AlbumDetailIntent.TrashSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val uris = selected.map { it.contentUri.toUri() }
                        val ids = selected.map { it.id }
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = true)
                        }
                        if (ok) {
                            mediaRepository.applyTrashedState(ids, isTrashed = true)
                            setState { copy(selectedIds = emptySet()) }
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(selected))
                            return@launch
                        }
                    }
                    if (!preferencesRepository.hasPromptedManageMedia.first()) {
                        pendingTrashAfterPrompt = selected
                        setState { copy(showManageMediaGuideDialog = true) }
                        return@launch
                    }
                    launchSystemTrashRequest(selected)
                }
            }

            is AlbumDetailIntent.UndoTrash -> {
                val items = intent.items
                if (items.isEmpty()) return
                val uris = items.map { it.contentUri.toUri() }
                val ids = items.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = false)
                        }
                        if (ok) {
                            mediaRepository.applyTrashedState(ids, isTrashed = false)
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createTrashIntentSender(
                        context = appContext,
                        uris = uris,
                        isTrashed = false,
                    ) ?: return@launch
                    sendEffect(
                        AlbumDetailEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = DetailWriteAction.RESTORE,
                            targetIds = ids,
                        ),
                    )
                }
            }

            AlbumDetailIntent.RestoreSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val uris = selected.map { it.contentUri.toUri() }
                val ids = selected.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = false)
                        }
                        if (ok) {
                            mediaRepository.applyTrashedState(ids, isTrashed = false)
                            setState { copy(selectedIds = emptySet()) }
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_restored_confirmed, ids.size))
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createTrashIntentSender(
                        context = appContext,
                        uris = uris,
                        isTrashed = false,
                    ) ?: return@launch
                    sendEffect(
                        AlbumDetailEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = DetailWriteAction.RESTORE,
                            targetIds = ids,
                        ),
                    )
                }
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

            AlbumDetailIntent.ConfirmPermanentDelete -> {
                val items = currentState.pendingPermanentDeleteItems
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
                if (items.isEmpty()) return
                val uris = items.map { it.contentUri.toUri() }
                val ids = items.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectDelete(appContext, uris)
                        }
                        if (ok) {
                            mediaRepository.removeDeletedIds(ids)
                            setState { copy(selectedIds = emptySet()) }
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_deleted_forever_confirmed, ids.size))
                            return@launch
                        }
                    }
                    launchSystemDeleteRequest(items)
                }
            }

            AlbumDetailIntent.DismissPermanentDeleteDialog -> {
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
            }

            AlbumDetailIntent.ManageMediaGuideEnableClicked -> {
                pendingTrashAfterPrompt = emptyList()
                setState { copy(showManageMediaGuideDialog = false) }
                viewModelScope.launch {
                    preferencesRepository.setHasPromptedManageMedia(true)
                }
                sendEffect(AlbumDetailEffect.LaunchManageMediaSettings)
            }

            AlbumDetailIntent.ManageMediaGuideContinueSystemClicked -> {
                val pending = pendingTrashAfterPrompt
                pendingTrashAfterPrompt = emptyList()
                setState { copy(showManageMediaGuideDialog = false) }
                viewModelScope.launch {
                    preferencesRepository.setHasPromptedManageMedia(true)
                }
                if (pending.isNotEmpty()) {
                    launchSystemTrashRequest(pending)
                }
            }

            AlbumDetailIntent.DismissManageMediaGuideDialog -> {
                pendingTrashAfterPrompt = emptyList()
                setState { copy(showManageMediaGuideDialog = false) }
                viewModelScope.launch {
                    preferencesRepository.setHasPromptedManageMedia(true)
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

    private fun launchSystemTrashRequest(items: List<MediaItem>) {
        val sender = SystemMediaRequests.createTrashIntentSender(
            context = appContext,
            uris = items.map { it.contentUri.toUri() },
            isTrashed = true,
        ) ?: return
        sendEffect(
            AlbumDetailEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = DetailWriteAction.TRASH,
                targetIds = items.map { it.id },
            ),
        )
    }

    private fun startMoveSelectedToVault() {
        val selected = selectedItems()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(selected)) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(AlbumDetailEffect.ShowMessage(R.string.viewer_action_failed))
                is VaultMovePrepResult.CompletedDirectly -> {
                    setState { copy(selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.vault_moved_in_msg, res.movedCount))
                }
                is VaultMovePrepResult.Ready -> sendEffect(
                    AlbumDetailEffect.LaunchVaultDeleteIntentSender(res.intentSender, res.pending),
                )
            }
        }
    }

    private fun launchPermanentDelete(items: List<MediaItem>) {
        if (items.isEmpty()) return
        if (SystemMediaRequests.canManageMedia(appContext)) {
            setState { copy(pendingPermanentDeleteItems = items) }
            return
        }
        launchSystemDeleteRequest(items)
    }

    private fun launchSystemDeleteRequest(items: List<MediaItem>) {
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
