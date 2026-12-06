package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.worker.MediaHashWorker
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.PhotoStackUseCase
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * MVI ViewModel driving the Photos timeline grid, Memories clusters, Photo Stacks,
 * pinch density persistence, drag-to-select state, and Android native MediaStore write requests.
 */
class PhotosViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val vaultMoveCoordinator: VaultMoveCoordinator,
    private val dispatchers: DispatcherProvider,
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    private val photoStackUseCase: PhotoStackUseCase = PhotoStackUseCase(),
) : MviViewModel<PhotosUiState, PhotosIntent, PhotosEffect>(
    initialState = PhotosUiState(),
) {

    private var cachedMediaItems: List<MediaItem> = emptyList()
    private var pendingTrashAfterPrompt: List<MediaItem> = emptyList()
    private val initialSnapshotHasMedia = CompletableDeferred<Boolean>()
    private val optimisticDensityMode = MutableStateFlow<GridDensityMode?>(null)
    private var pendingDensityTarget: GridDensityMode? = null
    private var latestDensityRequestId: Long = 0L

    init {
        observeTimelineAndPreferences()
        launchInitialSync()
    }

    private fun launchInitialSync() {
        viewModelScope.launch {
            if (initialSnapshotHasMedia.await()) {
                delay(INITIAL_SYNC_DELAY_MS)
            }
            performSync()
        }
    }

    private suspend fun performSync() {
        mediaRepository.syncWithMediaStore(forceFullScan = false)
        MediaHashWorker.enqueueIncremental(appContext)
    }

    private fun observeTimelineAndPreferences() {
        val dateFormatter = buildPhotosDateFormatter(appContext)

        viewModelScope.launch {
            preferencesRepository.gridDensityMode
                .distinctUntilChanged()
                .collect { persisted ->
                    val pending = pendingDensityTarget
                    if (pending != null) {
                        if (persisted == pending) {
                            pendingDensityTarget = null
                        }
                        return@collect
                    }
                    optimisticDensityMode.value = persisted
                    setState { copy(densityMode = persisted) }
                }
        }

        val groupingGranularityFlow = optimisticDensityMode
            .filterNotNull()
            .map { it.usesMonthlyGrouping() }
            .distinctUntilChanged()

        viewModelScope.launch {
            combine(
                mediaRepository.observeTimelineMedia(),
                groupingGranularityFlow,
                preferencesRepository.stackSimilarPhotos.distinctUntilChanged(),
            ) { items, useMonthly, stackEnabled ->
                cachedMediaItems = items
                val today = LocalDate.now()
                val zoneId = ZoneId.systemDefault()
                val groupingDensity = if (useMonthly) GridDensityMode.MONTHLY_5 else GridDensityMode.STANDARD_3
                val feed = groupingUseCase.buildTimeline(
                    items = items,
                    densityMode = groupingDensity,
                    today = today,
                    zoneId = zoneId,
                    formatter = dateFormatter,
                    collapseStacks = stackEnabled,
                    photoStackUseCase = photoStackUseCase,
                )
                val validIds = items.asSequence().map { it.id }.toHashSet()
                TimelineSnapshotBundle(
                    feed = feed,
                    stackEnabled = stackEnabled,
                    validIds = validIds,
                )
            }
                .flowOn(dispatchers.default)
                .collect { bundle ->
                    if (!initialSnapshotHasMedia.isCompleted) {
                        initialSnapshotHasMedia.complete(bundle.validIds.isNotEmpty())
                    }
                    setState {
                        copy(
                            isInitialLoading = false,
                            stackSimilarPhotos = bundle.stackEnabled,
                            timelineFeed = bundle.feed,
                            selectedIds = selectedIds.intersect(bundle.validIds),
                        )
                    }
                }
        }

        viewModelScope.launch {
            mediaRepository.scanState.collect { scanState ->
                setState { copy(isSyncing = scanState.isScanning) }
            }
        }
    }

    private data class TimelineSnapshotBundle(
        val feed: io.github.wg2038.qinggallery.domain.usecase.TimelineFeed,
        val stackEnabled: Boolean,
        val validIds: Set<Long>,
    )

    override fun onIntent(intent: PhotosIntent) {
        when (intent) {
            PhotosIntent.SyncRequested -> {
                viewModelScope.launch {
                    performSync()
                }
            }

            is PhotosIntent.DensityModeChanged -> {
                updateDensityMode(intent.mode)
            }

            is PhotosIntent.MediaTapped -> {
                if (currentState.isSelectionMode) {
                    toggleSingleId(intent.media.id)
                } else if (intent.stackItems.size > 1) {
                    setState {
                        copy(
                            activePhotoStack = ActivePhotoStack(
                                bestPickId = intent.media.id,
                                items = intent.stackItems,
                            ),
                        )
                    }
                } else {
                    sendEffect(PhotosEffect.OpenMediaViewer(intent.media.id))
                }
            }

            is PhotosIntent.ToggleSelection -> toggleSingleId(intent.mediaId)

            is PhotosIntent.ToggleGroupSelection -> {
                val groupSet = intent.groupIds.toSet()
                setState {
                    val allSelected = groupSet.isNotEmpty() && groupSet.all { it in selectedIds }
                    copy(selectedIds = if (allSelected) selectedIds - groupSet else selectedIds + groupSet)
                }
            }

            is PhotosIntent.ApplyDragSelection -> {
                setState { copy(selectedIds = intent.baselineSelectedIds + intent.rangeIds) }
            }

            PhotosIntent.SelectAllClicked -> {
                val allIds = currentState.timelineFeed.entries
                    .asSequence()
                    .filterIsInstance<TimelineEntry.MediaTile>()
                    .map { it.media.id }
                    .toSet()
                setState {
                    copy(selectedIds = if (selectedIds.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds)
                }
            }

            PhotosIntent.ClearSelectionClicked -> {
                setState { copy(selectedIds = emptySet()) }
            }

            PhotosIntent.ShareSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isNotEmpty()) {
                    sendEffect(PhotosEffect.LaunchShareChooser(selectedItems))
                }
            }

            PhotosIntent.FavoriteSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isEmpty()) return
                val allAlreadyFavorite = selectedItems.all { it.isFavorite }
                val targetFavorite = !allAlreadyFavorite
                val uris = selectedItems.map { it.contentUri.toUri() }
                val ids = selectedItems.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavorite(appContext, uris, isFavorite = targetFavorite)
                        }
                        if (ok) {
                            mediaRepository.applyFavoriteState(ids, isFavorite = targetFavorite)
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createFavoriteIntentSender(
                        context = appContext,
                        uris = uris,
                        isFavorite = targetFavorite,
                    ) ?: return@launch
                    sendEffect(
                        PhotosEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = if (targetFavorite) MediaActionType.FAVORITE else MediaActionType.UNFAVORITE,
                            targetIds = ids,
                        ),
                    )
                }
            }

            PhotosIntent.TrashSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isEmpty()) return
                performTrash(selectedItems)
            }

            is PhotosIntent.UndoTrash -> {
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
                        PhotosEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = MediaActionType.RESTORE,
                            targetIds = ids,
                        ),
                    )
                }
            }

            PhotosIntent.ManageMediaGuideEnableClicked -> {
                pendingTrashAfterPrompt = emptyList()
                setState { copy(showManageMediaGuideDialog = false) }
                viewModelScope.launch {
                    preferencesRepository.setHasPromptedManageMedia(true)
                }
                sendEffect(PhotosEffect.LaunchManageMediaSettings)
            }

            PhotosIntent.ManageMediaGuideContinueSystemClicked -> {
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

            PhotosIntent.DismissManageMediaGuideDialog -> {
                pendingTrashAfterPrompt = emptyList()
                setState { copy(showManageMediaGuideDialog = false) }
                viewModelScope.launch {
                    preferencesRepository.setHasPromptedManageMedia(true)
                }
            }

            PhotosIntent.ClosePhotoStack -> setState { copy(activePhotoStack = null) }

            is PhotosIntent.OpenStackItemInViewer -> {
                setState { copy(activePhotoStack = null) }
                sendEffect(PhotosEffect.OpenMediaViewer(intent.media.id))
            }

            is PhotosIntent.TrashStackItems -> {
                if (intent.items.isEmpty()) return
                setState { copy(activePhotoStack = null) }
                performTrash(intent.items)
            }

            PhotosIntent.MoveSelectedToVaultClicked -> startMoveSelectedToVault()

            is PhotosIntent.PinConfiguredForVault -> {
                setState { copy(showPinSetupForVault = false) }
                viewModelScope.launch {
                    if (vaultMoveCoordinator.saveNewPin(intent.pin)) {
                        startMoveSelectedToVault()
                    }
                }
            }

            PhotosIntent.DismissVaultPinSetup -> setState { copy(showPinSetupForVault = false) }

            is PhotosIntent.VaultMoveCompleted -> {
                viewModelScope.launch {
                    val moved = vaultMoveCoordinator.finishMove(intent.pending, intent.approved)
                    if (moved > 0) {
                        setState { copy(selectedIds = emptySet()) }
                        sendEffect(PhotosEffect.ShowMessage(R.string.vault_moved_in_msg, moved))
                    } else {
                        sendEffect(PhotosEffect.ShowMessage(R.string.msg_system_action_cancelled))
                    }
                }
            }

            is PhotosIntent.SystemWriteCompleted -> {
                handleSystemWriteResult(intent)
            }
        }
    }

    private fun performTrash(items: List<MediaItem>) {
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        viewModelScope.launch {
            if (SystemMediaRequests.canManageMedia(appContext)) {
                val ok = withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = true)
                }
                if (ok) {
                    mediaRepository.applyTrashedState(ids, isTrashed = true)
                    setState { copy(selectedIds = emptySet()) }
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    sendEffect(PhotosEffect.ShowTrashUndoSnackbar(items))
                    return@launch
                }
            }
            if (!preferencesRepository.hasPromptedManageMedia.first()) {
                pendingTrashAfterPrompt = items
                setState { copy(showManageMediaGuideDialog = true) }
                return@launch
            }
            launchSystemTrashRequest(items)
        }
    }

    private fun launchSystemTrashRequest(items: List<MediaItem>) {
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        val sender = SystemMediaRequests.createTrashIntentSender(
            context = appContext,
            uris = uris,
            isTrashed = true,
        ) ?: return
        sendEffect(
            PhotosEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = MediaActionType.TRASH,
                targetIds = ids,
            ),
        )
    }

    private fun startMoveSelectedToVault() {
        val selectedItems = selectedMediaItems()
        if (selectedItems.isEmpty()) return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(selectedItems)) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(PhotosEffect.ShowMessage(R.string.viewer_action_failed))
                is VaultMovePrepResult.CompletedDirectly -> {
                    setState { copy(selectedIds = emptySet()) }
                    sendEffect(PhotosEffect.ShowMessage(R.string.vault_moved_in_msg, res.movedCount))
                }
                is VaultMovePrepResult.Ready -> sendEffect(
                    PhotosEffect.LaunchVaultDeleteIntentSender(res.intentSender, res.pending),
                )
            }
        }
    }

    private fun updateDensityMode(mode: GridDensityMode) {
        if (currentState.densityMode == mode) return
        val requestId = ++latestDensityRequestId
        pendingDensityTarget = mode
        setState { copy(densityMode = mode) }
        optimisticDensityMode.value = mode
        viewModelScope.launch {
            try {
                preferencesRepository.setGridDensityMode(mode)
            } finally {
                if (latestDensityRequestId == requestId) {
                    pendingDensityTarget = null
                }
            }
        }
    }

    private fun GridDensityMode.usesMonthlyGrouping(): Boolean = this == GridDensityMode.MONTHLY_5

    private fun toggleSingleId(mediaId: Long) {
        setState {
            val next = if (mediaId in selectedIds) selectedIds - mediaId else selectedIds + mediaId
            copy(selectedIds = next)
        }
    }

    private fun selectedMediaItems(): List<MediaItem> {
        val selected = currentState.selectedIds
        if (selected.isEmpty()) return emptyList()
        return cachedMediaItems.filter { it.id in selected }
    }

    private fun handleSystemWriteResult(intent: PhotosIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            sendEffect(PhotosEffect.ShowMessage(R.string.msg_system_action_cancelled))
            return
        }

        viewModelScope.launch {
            when (intent.action) {
                MediaActionType.FAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                    sendEffect(PhotosEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                MediaActionType.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                    sendEffect(PhotosEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                MediaActionType.TRASH -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                    setState { copy(selectedIds = emptySet()) }
                    sendEffect(
                        PhotosEffect.ShowMessage(
                            messageRes = R.string.msg_trash_confirmed,
                            arg = intent.targetIds.size,
                        ),
                    )
                }

                MediaActionType.RESTORE -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                    sendEffect(
                        PhotosEffect.ShowMessage(
                            messageRes = R.string.msg_restored_confirmed,
                            arg = intent.targetIds.size,
                        ),
                    )
                }
            }
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        }
    }

    internal companion object {
        internal const val INITIAL_SYNC_DELAY_MS = 400L
    }
}
