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
import io.github.wg2038.qinggallery.domain.repository.CustomAlbumRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.MemoriesClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.MemoryStrings
import io.github.wg2038.qinggallery.domain.usecase.PhotoStackUseCase
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * MVI ViewModel driving the Photos timeline grid, Memories clusters, Photo Stacks,
 * pinch density persistence, drag-to-select state, and Android native MediaStore write requests.
 */
class PhotosViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val customAlbumRepository: CustomAlbumRepository,
    private val preferencesRepository: PreferencesRepository,
    private val vaultMoveCoordinator: VaultMoveCoordinator,
    private val dispatchers: DispatcherProvider,
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    private val memoriesUseCase: MemoriesClusterUseCase = MemoriesClusterUseCase(),
    private val photoStackUseCase: PhotoStackUseCase = PhotoStackUseCase(),
) : MviViewModel<PhotosUiState, PhotosIntent, PhotosEffect>(
    initialState = PhotosUiState(),
) {

    private var cachedMediaItems: List<MediaItem> = emptyList()

    init {
        observeTimelineAndPreferences()
        observeCustomAlbums()
        onIntent(PhotosIntent.SyncRequested)
    }

    private fun observeCustomAlbums() {
        viewModelScope.launch {
            customAlbumRepository.observeCustomAlbums().collect { albums ->
                setState { copy(customAlbums = albums) }
            }
        }
    }

    private fun observeTimelineAndPreferences() {
        val dateFormatter = buildPhotosDateFormatter(appContext)
        val memoryStrings = buildPhotosMemoryStrings(appContext)

        viewModelScope.launch {
            combine(
                mediaRepository.observeTimelineMedia(),
                preferencesRepository.gridDensityMode,
                preferencesRepository.stackSimilarPhotos,
                mediaRepository.scanState,
            ) { items, density, stackEnabled, scanState ->
                cachedMediaItems = items
                val today = LocalDate.now()
                val zoneId = ZoneId.systemDefault()
                val feed = groupingUseCase.buildTimeline(
                    items = items,
                    densityMode = density,
                    today = today,
                    zoneId = zoneId,
                    formatter = dateFormatter,
                    collapseStacks = stackEnabled,
                    photoStackUseCase = photoStackUseCase,
                )
                val memories = memoriesUseCase.computeMemories(
                    items = items,
                    today = today,
                    zoneId = zoneId,
                    strings = memoryStrings,
                )
                val validIds = items.asSequence().map { it.id }.toHashSet()
                TimelineSnapshotBundle(
                    feed = feed,
                    memories = memories,
                    density = density,
                    stackEnabled = stackEnabled,
                    isScanning = scanState.isScanning,
                    validIds = validIds,
                )
            }
                .flowOn(dispatchers.default)
                .collect { bundle ->
                    setState {
                        copy(
                            isInitialLoading = false,
                            isSyncing = bundle.isScanning,
                            densityMode = bundle.density,
                            stackSimilarPhotos = bundle.stackEnabled,
                            memories = bundle.memories,
                            timelineFeed = bundle.feed,
                            selectedIds = selectedIds.intersect(bundle.validIds),
                        )
                    }
                }
        }
    }

    private data class TimelineSnapshotBundle(
        val feed: io.github.wg2038.qinggallery.domain.usecase.TimelineFeed,
        val memories: List<io.github.wg2038.qinggallery.domain.model.MemoryCluster>,
        val density: GridDensityMode,
        val stackEnabled: Boolean,
        val isScanning: Boolean,
        val validIds: Set<Long>,
    )

    override fun onIntent(intent: PhotosIntent) {
        when (intent) {
            PhotosIntent.SyncRequested -> {
                viewModelScope.launch {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    MediaHashWorker.enqueueIncremental(appContext)
                }
            }

            is PhotosIntent.DensityModeChanged -> {
                updateDensityMode(intent.mode)
            }

            PhotosIntent.CycleDensityClicked -> {
                val next = when (currentState.densityMode) {
                    GridDensityMode.STANDARD_3 -> GridDensityMode.COMPACT_4
                    GridDensityMode.COMPACT_4 -> GridDensityMode.MONTHLY_5
                    GridDensityMode.MONTHLY_5 -> GridDensityMode.STANDARD_3
                }
                updateDensityMode(next)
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
                val sender = SystemMediaRequests.createFavoriteIntentSender(
                    context = appContext,
                    uris = uris,
                    isFavorite = targetFavorite,
                ) ?: return
                sendEffect(
                    PhotosEffect.LaunchSystemIntentSender(
                        intentSender = sender,
                        action = if (targetFavorite) MediaActionType.FAVORITE else MediaActionType.UNFAVORITE,
                        targetIds = ids,
                    ),
                )
            }

            PhotosIntent.TrashSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isEmpty()) return
                val uris = selectedItems.map { it.contentUri.toUri() }
                val ids = selectedItems.map { it.id }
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

            PhotosIntent.OpenAddToAlbumSheet -> setState { copy(showAddToAlbumSheet = true) }
            PhotosIntent.CloseAddToAlbumSheet -> setState { copy(showAddToAlbumSheet = false) }

            is PhotosIntent.AddSelectedToAlbum -> {
                val ids = currentState.selectedIds.toList()
                setState { copy(showAddToAlbumSheet = false, selectedIds = emptySet()) }
                if (ids.isNotEmpty()) {
                    viewModelScope.launch {
                        customAlbumRepository.addMediaToAlbum(intent.albumId, ids)
                        sendEffect(PhotosEffect.ShowMessage(R.string.msg_added_to_album, ids.size))
                    }
                }
            }

            is PhotosIntent.CreateAlbumAndAddSelected -> {
                val ids = currentState.selectedIds.toList()
                setState { copy(showAddToAlbumSheet = false, selectedIds = emptySet()) }
                if (ids.isNotEmpty()) {
                    viewModelScope.launch {
                        customAlbumRepository.createAlbum(name = intent.name, initialMediaIds = ids)
                        sendEffect(PhotosEffect.ShowMessage(R.string.msg_added_to_album, ids.size))
                    }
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
                val uris = intent.items.map { it.contentUri.toUri() }
                val ids = intent.items.map { it.id }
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

            is PhotosIntent.MemoryCardClicked -> {
                setState { copy(activeMemoryStory = intent.cluster) }
            }

            PhotosIntent.CloseMemoryStory -> {
                setState { copy(activeMemoryStory = null) }
            }
        }
    }

    private fun startMoveSelectedToVault() {
        val selectedItems = selectedMediaItems()
        if (selectedItems.isEmpty()) return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(selectedItems)) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(PhotosEffect.ShowMessage(R.string.viewer_action_failed))
                is VaultMovePrepResult.Ready -> sendEffect(
                    PhotosEffect.LaunchVaultDeleteIntentSender(res.intentSender, res.pending),
                )
            }
        }
    }

    private fun updateDensityMode(mode: GridDensityMode) {
        if (currentState.densityMode == mode) return
        setState { copy(densityMode = mode) }
        viewModelScope.launch {
            preferencesRepository.setGridDensityMode(mode)
        }
    }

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
            }
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        }
    }
}
