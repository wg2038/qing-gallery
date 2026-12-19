package io.github.wg2038.qinggallery.ui.collections

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.exif.ExifStripper
import io.github.wg2038.qinggallery.data.mediastore.DefaultSystemMediaWriteGateway
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaWriteGateway
import io.github.wg2038.qinggallery.data.mediastore.resolveConfirmedWriteItems
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.SearchMediaMatcher
import io.github.wg2038.qinggallery.domain.usecase.SearchQueryParser
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * ViewModel backing [AlbumDetailScreen] for device folders, smart collections,
 * and Android system Trash.
 */
class AlbumDetailViewModel internal constructor(
    private val target: CollectionTarget,
    private val bucketId: Long,
    private val initialTitle: String,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val placeKey: String = "",
    private val searchQuery: String = "",
    private val memoryIds: List<Long> = emptyList(),
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    private val writeGateway: SystemMediaWriteGateway = DefaultSystemMediaWriteGateway,
) : MviViewModel<AlbumDetailUiState, AlbumDetailIntent, AlbumDetailEffect>(
    initialState = AlbumDetailUiState(
        title = initialTitle,
        isTrash = target == CollectionTarget.QUICK_TRASH,
    ),
) {

    constructor(
        target: CollectionTarget,
        bucketId: Long,
        initialTitle: String,
        appContext: Context,
        mediaRepository: MediaRepository,
        preferencesRepository: PreferencesRepository,
        dispatchers: DispatcherProvider,
        placeKey: String = "",
        searchQuery: String = "",
        memoryIds: List<Long> = emptyList(),
        groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    ) : this(
        target = target,
        bucketId = bucketId,
        initialTitle = initialTitle,
        appContext = appContext,
        mediaRepository = mediaRepository,
        preferencesRepository = preferencesRepository,
        dispatchers = dispatchers,
        placeKey = placeKey,
        searchQuery = searchQuery,
        memoryIds = memoryIds,
        groupingUseCase = groupingUseCase,
        writeGateway = DefaultSystemMediaWriteGateway,
    )

    private data class LocaleFormatterSpec(
        val todayLabel: String,
        val yesterdayLabel: String,
        val locale: Locale,
    )

    private val localeFormatterSpec = MutableStateFlow(readLocaleFormatterSpec())
    private var shareJob: Job? = null
    private var isSystemWriteActive: Boolean = false
    private var activeSystemWriteJob: Job? = null
    private var activeSystemWriteBatch: PendingSystemWriteBatch? = null
    private val pendingSystemWriteQueue = ArrayDeque<PendingSystemWriteBatch>()
    private val confirmedTrashedItems = mutableListOf<MediaItem>()
    private val densityWriteMutex = Mutex()
    private var lastPersistedDensity: GridDensityMode? = null
    private var pendingDensityTarget: GridDensityMode? = null
    private var latestDensityRequestId: Long = 0L

    private data class PendingSystemWriteBatch(
        val action: DetailWriteAction,
        val uris: List<Uri>,
        val targetIds: List<Long>,
        val items: List<MediaItem> = emptyList(),
    )

    init {
        observeCollectionItems()
        observeGridDensity()
    }

    private fun observeGridDensity() {
        viewModelScope.launch {
            preferencesRepository.albumDetailGridDensity
                .distinctUntilChanged()
                .collect { persisted ->
                    lastPersistedDensity = persisted
                    val pending = pendingDensityTarget
                    if (pending != null) {
                        if (persisted == pending) {
                            pendingDensityTarget = null
                        }
                        return@collect
                    }
                    setState { copy(densityMode = persisted) }
                }
        }
    }

    private fun updateDensityMode(mode: GridDensityMode) {
        if (currentState.densityMode == mode) return
        val requestId = ++latestDensityRequestId
        pendingDensityTarget = mode
        setState { copy(densityMode = mode) }
        viewModelScope.launch {
            densityWriteMutex.withLock {
                if (requestId != latestDensityRequestId) return@withLock
                try {
                    preferencesRepository.setAlbumDetailGridDensity(mode)
                    if (latestDensityRequestId == requestId && lastPersistedDensity == mode) {
                        pendingDensityTarget = null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (latestDensityRequestId == requestId) {
                        pendingDensityTarget = null
                        lastPersistedDensity?.let { persisted ->
                            setState { copy(densityMode = persisted) }
                        }
                    }
                }
            }
        }
    }

    private fun readLocaleFormatterSpec(): LocaleFormatterSpec {
        val locales = appContext.resources.configuration.locales
        return LocaleFormatterSpec(
            todayLabel = appContext.getString(R.string.timeline_today),
            yesterdayLabel = appContext.getString(R.string.timeline_yesterday),
            locale = if (locales.isEmpty) Locale.getDefault() else locales[0],
        )
    }

    private data class TargetEmission(
        val items: List<MediaItem>,
        val isPartialPreview: Boolean,
    )

    private data class DetailSnapshot(
        val items: List<MediaItem>,
        val sections: List<io.github.wg2038.qinggallery.domain.usecase.FastScrollSection>,
        val isPartialPreview: Boolean,
    )

    private fun observeCollectionItems() {
        viewModelScope.launch {
            val targetStream = flow {
                if (target == CollectionTarget.BUCKET) {
                    val head = mediaRepository.getMediaByBucketHead(bucketId, INITIAL_BUCKET_HEAD_LIMIT)
                    if (head.isNotEmpty()) {
                        emit(
                            TargetEmission(
                                items = head,
                                isPartialPreview = head.size >= INITIAL_BUCKET_HEAD_LIMIT,
                            ),
                        )
                    }
                }
                emitAll(
                    observeTargetFlow().map { items ->
                        TargetEmission(items = items, isPartialPreview = false)
                    },
                )
            }.distinctUntilChanged()

            // Locale changes and item updates are combined into one pipeline so the formatter and
            // fast-scroll sections are produced from a single immutable snapshot on one worker.
            combine(
                targetStream,
                localeFormatterSpec,
            ) { emission, formatterSpec ->
                val sections = if (emission.isPartialPreview) {
                    emptyList()
                } else {
                    val formatter = DefaultTimelineDateFormatter(
                        todayLabel = formatterSpec.todayLabel,
                        yesterdayLabel = formatterSpec.yesterdayLabel,
                        locale = formatterSpec.locale,
                    )
                    groupingUseCase.buildFastScrollSections(
                        items = emission.items,
                        formatter = formatter,
                    )
                }
                DetailSnapshot(
                    items = emission.items,
                    sections = sections,
                    isPartialPreview = emission.isPartialPreview,
                )
            }
                // Room already emits `effectiveDateMillis DESC, id DESC`; only derive
                // the fast-scroll anchors so the grid never re-sorts on the main thread.
                .flowOn(dispatchers.default)
                .collect { snapshot ->
                    val items = snapshot.items
                    val validIds = if (currentState.selectedIds.isEmpty()) {
                        null
                    } else {
                        items.asSequence().map { it.id }.toHashSet()
                    }
                    setState {
                        val resolvedTitle = if (target == CollectionTarget.BUCKET && items.isNotEmpty()) {
                            items.first().bucketName
                        } else {
                            title
                        }
                        copy(
                            title = resolvedTitle,
                            hasLoaded = true,
                            isPartialPreview = snapshot.isPartialPreview,
                            items = items,
                            fastScrollSections = snapshot.sections,
                            selectedIds = if (validIds == null || selectedIds.isEmpty()) {
                                emptySet()
                            } else {
                                selectedIds.intersect(validIds)
                            },
                            isSelectionActive = if (items.isEmpty()) false else isSelectionActive,
                        )
                    }
                }
        }
    }

    private fun observeTargetFlow(): Flow<List<MediaItem>> {
        val visibleStream = when (target) {
            CollectionTarget.QUICK_FAVORITES -> mediaRepository.observeFavoritesMedia()
            CollectionTarget.QUICK_TRASH -> return mediaRepository.observeTrashedMedia()
            CollectionTarget.QUICK_VIDEOS -> mediaRepository.observeMediaByType(MediaType.VIDEO)
            CollectionTarget.QUICK_SCREENSHOTS -> mediaRepository.observeScreenshotsMedia()
            CollectionTarget.QUICK_GIFS -> mediaRepository.observeGifsMedia()
            CollectionTarget.QUICK_DOWNLOADS -> mediaRepository.observeDownloadsMedia()
            CollectionTarget.PLACE -> mediaRepository.observeGeotaggedMedia().map { items ->
                LocationClusterUseCase.filterByPlaceKey(items, placeKey)
            }
            CollectionTarget.BUCKET -> return mediaRepository.observeMediaByBucket(bucketId)
            CollectionTarget.SEARCH_QUERY -> mediaRepository.observeActiveMedia().map { items ->
                val parsed = SearchQueryParser.parse(searchQuery)
                if (parsed.isEmpty) {
                    emptyList()
                } else {
                    SearchMediaMatcher.filter(items, parsed)
                        .sortedByDescending { it.effectiveDateMillis }
                }
            }
            CollectionTarget.MEMORY_IDS -> mediaRepository.observeActiveMedia().map { items ->
                if (memoryIds.isEmpty()) {
                    emptyList()
                } else {
                    val byId = items.associateBy { it.id }
                    memoryIds.mapNotNull { byId[it] }
                }
            }
        }
        return combine(
            visibleStream,
            preferencesRepository.hiddenBucketIds.distinctUntilChanged(),
        ) { items, hiddenIds ->
            if (hiddenIds.isEmpty()) items else items.filter { it.bucketId !in hiddenIds }
        }
    }

    override fun onIntent(intent: AlbumDetailIntent) {
        when (intent) {
            is AlbumDetailIntent.RefreshDateFormatter -> {
                val next = LocaleFormatterSpec(
                    todayLabel = intent.todayLabel,
                    yesterdayLabel = intent.yesterdayLabel,
                    locale = intent.locale,
                )
                if (next == localeFormatterSpec.value) return
                // The combine pipeline rebuilds fast-scroll sections with the new formatter.
                localeFormatterSpec.value = next
            }

            is AlbumDetailIntent.DensityModeChanged -> updateDensityMode(intent.mode)

            is AlbumDetailIntent.ItemTapped -> {
                if (currentState.isSelectionMode) {
                    toggleId(intent.media.id)
                } else {
                    sendEffect(AlbumDetailEffect.OpenViewer(intent.media.id))
                }
            }

            is AlbumDetailIntent.ToggleSelection -> toggleId(intent.mediaId)

            is AlbumDetailIntent.ApplyDragSelection -> {
                setState { copy(selectedIds = intent.baselineSelectedIds + intent.rangeIds) }
            }

            AlbumDetailIntent.EnterSelectionModeClicked -> {
                if (currentState.items.isNotEmpty()) {
                    setState { copy(isSelectionActive = true) }
                }
            }

            AlbumDetailIntent.SelectAllClicked -> {
                val allIds = currentState.items.map { it.id }.toSet()
                setState {
                    val next = if (selectedIds.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
                    copy(selectedIds = next)
                }
            }

            AlbumDetailIntent.ClearSelectionClicked -> {
                setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
            }

            AlbumDetailIntent.ShareSelectedClicked -> {
                if (shareJob?.isActive == true) return
                val selected = selectedItems()
                if (selected.isNotEmpty()) {
                    if (selected.size > SystemMediaRequests.MAX_SHARE_BATCH_SIZE) {
                        sendEffect(AlbumDetailEffect.ShowMessage(R.string.share_prepare_failed))
                        return
                    }
                    shareJob = viewModelScope.launch {
                        val stripExif = preferencesRepository.stripExifOnShare.first()
                        val prepared = ExifStripper.prepareShareSelection(
                            context = appContext,
                            items = selected,
                            stripExifOnShare = stripExif,
                            dispatchers = dispatchers,
                        )
                        if (prepared.items.isNotEmpty()) {
                            sendEffect(
                                AlbumDetailEffect.LaunchShareChooser(
                                    items = prepared.items,
                                    uris = prepared.uris,
                                ),
                            )
                        } else {
                            sendEffect(AlbumDetailEffect.ShowMessage(R.string.share_prepare_failed))
                        }
                    }
                }
            }

            AlbumDetailIntent.FavoriteSelectedClicked -> {
                if (isBulkWriteInFlight()) return
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val targetFav = !selected.all { it.isFavorite }
                launchBulkWrite(
                    items = selected,
                    action = if (targetFav) DetailWriteAction.FAVORITE else DetailWriteAction.UNFAVORITE,
                    runDirectFailedUris = { uris ->
                        writeGateway.tryDirectFavoriteFailedUris(appContext, uris, isFavorite = targetFav)
                    },
                    applyDirectSuccess = { ids ->
                        mediaRepository.applyFavoriteState(ids, isFavorite = targetFav)
                    },
                )
            }

            AlbumDetailIntent.TrashSelectedClicked -> {
                if (isBulkWriteInFlight()) return
                val selected = selectedItems()
                if (selected.isNotEmpty()) {
                    executeTrash(selected)
                }
            }

            is AlbumDetailIntent.UndoTrash -> {
                if (isBulkWriteInFlight()) return
                val items = intent.items
                if (items.isEmpty()) return
                launchBulkWrite(
                    items = items,
                    action = DetailWriteAction.RESTORE,
                    runDirectFailedUris = { uris ->
                        writeGateway.tryDirectTrashFailedUris(appContext, uris, isTrashed = false)
                    },
                    applyDirectSuccess = { ids ->
                        mediaRepository.applyTrashedState(ids, isTrashed = false)
                    },
                )
            }

            AlbumDetailIntent.RestoreSelectedClicked -> {
                if (isBulkWriteInFlight()) return
                val selected = selectedItems()
                if (selected.isEmpty()) return
                launchBulkWrite(
                    items = selected,
                    action = DetailWriteAction.RESTORE,
                    runDirectFailedUris = { uris ->
                        writeGateway.tryDirectTrashFailedUris(appContext, uris, isTrashed = false)
                    },
                    applyDirectSuccess = { ids ->
                        mediaRepository.applyTrashedState(ids, isTrashed = false)
                    },
                    onAllDirectSucceeded = {
                        setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                    },
                )
            }

            AlbumDetailIntent.DeleteSelectedForeverClicked -> {
                launchPermanentDelete(selectedItems())
            }

            AlbumDetailIntent.EmptyTrashClicked -> {
                launchPermanentDelete(currentState.items)
            }

            AlbumDetailIntent.ConfirmPermanentDelete -> {
                val items = currentState.pendingPermanentDeleteItems
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
                executePermanentDelete(items)
            }

            AlbumDetailIntent.DismissPermanentDeleteDialog -> {
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
            }

            is AlbumDetailIntent.SystemWriteCompleted -> handleWriteCompleted(intent)
        }
    }

    private fun isBulkWriteInFlight(): Boolean =
        isSystemWriteActive ||
            activeSystemWriteJob?.isActive == true ||
            pendingSystemWriteQueue.isNotEmpty()

    private fun finishSystemWrite() {
        isSystemWriteActive = false
        activeSystemWriteBatch = null
        pendingSystemWriteQueue.clear()
        confirmedTrashedItems.clear()
    }

    private fun executeTrash(items: List<MediaItem>) {
        launchBulkWrite(
            items = items,
            action = DetailWriteAction.TRASH,
            runDirectFailedUris = { uris ->
                writeGateway.tryDirectTrashFailedUris(appContext, uris, isTrashed = true)
            },
            applyDirectSuccess = { ids ->
                mediaRepository.applyTrashedState(ids, isTrashed = true)
            },
            onAllDirectSucceeded = {
                setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(items))
            },
        )
    }

    private fun launchBulkWrite(
        items: List<MediaItem>,
        action: DetailWriteAction,
        runDirectFailedUris: (List<Uri>) -> List<Uri>,
        applyDirectSuccess: suspend (List<Long>) -> Unit,
        onAllDirectSucceeded: () -> Unit = {},
    ) {
        if (items.isEmpty() || isBulkWriteInFlight()) return
        isSystemWriteActive = true
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        activeSystemWriteJob = viewModelScope.launch {
            var handedOffToSystemQueue = false
            try {
                val failedUris = if (writeGateway.canManageMedia(appContext)) {
                    withContext(dispatchers.io) { runDirectFailedUris(uris) }
                } else {
                    uris
                }
                if (failedUris.isEmpty()) {
                    applyDirectSuccess(ids)
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    onAllDirectSucceeded()
                    return@launch
                }
                val failedUriSet = failedUris.toHashSet()
                val succeededItems = items.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                val failedItems = items.filterIndexed { index, _ -> uris[index] in failedUriSet }
                if (succeededItems.isNotEmpty()) {
                    applyDirectSuccess(succeededItems.map { it.id })
                    if (action == DetailWriteAction.TRASH) {
                        confirmedTrashedItems += succeededItems
                    }
                }
                handedOffToSystemQueue = enqueueAndLaunchSystemWrite(
                    action = action,
                    uris = failedItems.map { it.contentUri.toUri() },
                    ids = failedItems.map { it.id },
                    items = failedItems,
                )
                if (!handedOffToSystemQueue && confirmedTrashedItems.isNotEmpty()) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(confirmedTrashedItems.toList()))
                }
            } finally {
                if (!handedOffToSystemQueue) {
                    finishSystemWrite()
                }
            }
        }
    }

    private fun launchPermanentDelete(items: List<MediaItem>) {
        if (items.isEmpty() || isBulkWriteInFlight()) return
        // Only show the in-app confirmation when MANAGE_MEDIA allows silent deletion;
        // otherwise MediaStore.createDeleteRequest already presents the OS prompt.
        if (writeGateway.canManageMedia(appContext)) {
            setState { copy(pendingPermanentDeleteItems = items) }
        } else {
            executePermanentDelete(items)
        }
    }

    private fun executePermanentDelete(items: List<MediaItem>) {
        if (items.isEmpty() || isBulkWriteInFlight()) return
        launchBulkWrite(
            items = items,
            action = DetailWriteAction.DELETE_FOREVER,
            runDirectFailedUris = { uris ->
                writeGateway.tryDirectDeleteFailedUris(appContext, uris)
            },
            applyDirectSuccess = { ids ->
                mediaRepository.removeDeletedIds(ids)
            },
            onAllDirectSucceeded = {
                setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
            },
        )
    }

    private fun enqueueAndLaunchSystemWrite(
        action: DetailWriteAction,
        uris: List<Uri>,
        ids: List<Long>,
        items: List<MediaItem> = emptyList(),
    ): Boolean {
        pendingSystemWriteQueue.clear()
        activeSystemWriteBatch = null
        val pairCount = minOf(uris.size, ids.size)
        if (pairCount == 0) return false
        val batchSize = SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE
        var offset = 0
        while (offset < pairCount) {
            val end = minOf(offset + batchSize, pairCount)
            pendingSystemWriteQueue.addLast(
                PendingSystemWriteBatch(
                    action = action,
                    uris = uris.subList(offset, end).toList(),
                    targetIds = ids.subList(offset, end).toList(),
                    items = if (items.size >= end) items.subList(offset, end).toList() else emptyList(),
                ),
            )
            offset = end
        }
        return launchNextQueuedSystemWrite()
    }

    private fun launchNextQueuedSystemWrite(): Boolean {
        val next = pendingSystemWriteQueue.removeFirstOrNull() ?: return false
        val sender = when (next.action) {
            DetailWriteAction.FAVORITE -> writeGateway.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = true,
            )

            DetailWriteAction.UNFAVORITE -> writeGateway.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = false,
            )

            DetailWriteAction.TRASH -> writeGateway.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = true,
            )

            DetailWriteAction.RESTORE -> writeGateway.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = false,
            )

            DetailWriteAction.DELETE_FOREVER -> writeGateway.createDeleteIntentSender(
                context = appContext,
                uris = next.uris,
            )
        }
        if (sender == null) {
            pendingSystemWriteQueue.clear()
            activeSystemWriteBatch = null
            sendEffect(AlbumDetailEffect.ShowMessage(R.string.viewer_action_failed))
            return false
        }
        activeSystemWriteBatch = next
        sendEffect(
            AlbumDetailEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = next.action,
                targetIds = next.targetIds,
            ),
        )
        return true
    }

    private fun handleWriteCompleted(intent: AlbumDetailIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            val trashedSoFar = if (intent.action == DetailWriteAction.TRASH) {
                confirmedTrashedItems.toList()
            } else {
                emptyList()
            }
            finishSystemWrite()
            if (trashedSoFar.isNotEmpty()) {
                viewModelScope.launch {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(trashedSoFar))
                }
            }
            return
        }
        val completedBatch = activeSystemWriteBatch
        activeSystemWriteBatch = null
        isSystemWriteActive = true
        activeSystemWriteJob = viewModelScope.launch {
            var handedOffToNextBatch = false
            try {
                val hasNextBatch = pendingSystemWriteQueue.firstOrNull()?.action == intent.action
                when (intent.action) {
                    DetailWriteAction.FAVORITE -> {
                        mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                    }

                    DetailWriteAction.UNFAVORITE -> {
                        mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                    }

                    DetailWriteAction.TRASH -> {
                        mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                        confirmedTrashedItems += resolveConfirmedWriteItems(
                            batchItems = completedBatch?.items.orEmpty(),
                            targetIds = intent.targetIds,
                            fallbackPool = currentState.items,
                            fetchByIds = mediaRepository::getMediaByIds,
                        )
                        setState {
                            if (hasNextBatch) {
                                copy(selectedIds = selectedIds - intent.targetIds.toSet())
                            } else {
                                copy(isSelectionActive = false, selectedIds = emptySet())
                            }
                        }
                    }

                    DetailWriteAction.RESTORE -> {
                        mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                        setState {
                            if (hasNextBatch) {
                                copy(selectedIds = selectedIds - intent.targetIds.toSet())
                            } else {
                                copy(isSelectionActive = false, selectedIds = emptySet())
                            }
                        }
                    }

                    DetailWriteAction.DELETE_FOREVER -> {
                        mediaRepository.removeDeletedIds(intent.targetIds)
                        setState {
                            if (hasNextBatch) {
                                copy(selectedIds = selectedIds - intent.targetIds.toSet())
                            } else {
                                copy(isSelectionActive = false, selectedIds = emptySet())
                            }
                        }
                    }
                }
                if (hasNextBatch) {
                    handedOffToNextBatch = launchNextQueuedSystemWrite()
                }
                if (!handedOffToNextBatch) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    if (intent.action == DetailWriteAction.TRASH && confirmedTrashedItems.isNotEmpty()) {
                        sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(confirmedTrashedItems.toList()))
                    }
                }
            } finally {
                if (!handedOffToNextBatch) {
                    finishSystemWrite()
                }
            }
        }
    }

    private fun toggleId(mediaId: Long) = setState {
        copy(selectedIds = if (mediaId in selectedIds) selectedIds - mediaId else selectedIds + mediaId)
    }

    private fun selectedItems(): List<MediaItem> =
        if (currentState.selectedIds.isEmpty()) emptyList() else currentState.items.filter { it.id in currentState.selectedIds }

    private companion object {
        const val INITIAL_BUCKET_HEAD_LIMIT = 90
    }
}
