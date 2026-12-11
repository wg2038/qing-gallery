package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.exif.ExifStripper
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * MVI ViewModel driving the Photos timeline grid, pinch density persistence,
 * drag-to-select state, and Android native MediaStore write requests.
 */
class PhotosViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
) : MviViewModel<PhotosUiState, PhotosIntent, PhotosEffect>(
    initialState = PhotosUiState(),
) {

    private var cachedMediaItems: List<MediaItem> = emptyList()
    private val initialSnapshotHasMedia = CompletableDeferred<Boolean>()
    private var hasReceivedTimelineSnapshot = false
    private var hasCompletedInitialSync = false
    private val optimisticDensityMode = MutableStateFlow<GridDensityMode?>(null)
    private val dateFormatterSpec = MutableStateFlow(readLocaleFormatterSpec(appContext))
    private val densityWriteMutex = Mutex()
    private var lastPersistedDensityMode: GridDensityMode? = null
    private var pendingDensityTarget: GridDensityMode? = null
    private var latestDensityRequestId: Long = 0L
    private var shareJob: Job? = null
    private val pendingSystemWriteQueue = ArrayDeque<PendingSystemWriteBatch>()

    private data class PendingSystemWriteBatch(
        val action: MediaActionType,
        val uris: List<Uri>,
        val targetIds: List<Long>,
    )

    private data class LocaleFormatterSpec(
        val todayLabel: String,
        val yesterdayLabel: String,
        val locale: Locale,
    )

    private fun readLocaleFormatterSpec(context: Context): LocaleFormatterSpec {
        val locales = context.resources.configuration.locales
        val activeLocale = if (!locales.isEmpty) locales[0] else Locale.getDefault()
        return LocaleFormatterSpec(
            todayLabel = context.getString(R.string.timeline_today),
            yesterdayLabel = context.getString(R.string.timeline_yesterday),
            locale = activeLocale,
        )
    }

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
        try {
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        } finally {
            if (!hasCompletedInitialSync) {
                hasCompletedInitialSync = true
                if (hasReceivedTimelineSnapshot) {
                    setState { copy(isInitialLoading = false) }
                }
            }
        }
    }

    private fun observeTimelineAndPreferences() {
        viewModelScope.launch {
            preferencesRepository.gridDensityMode
                .distinctUntilChanged()
                .collect { persisted ->
                    lastPersistedDensityMode = persisted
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

        val formatterFlow = dateFormatterSpec
            .map { spec ->
                DefaultTimelineDateFormatter(
                    todayLabel = spec.todayLabel,
                    yesterdayLabel = spec.yesterdayLabel,
                    locale = spec.locale,
                )
            }

        viewModelScope.launch {
            combine(
                mediaRepository.observeTimelineMedia(),
                groupingGranularityFlow,
                formatterFlow,
            ) { items, useMonthly, dateFormatter ->
                val today = LocalDate.now()
                val zoneId = ZoneId.systemDefault()
                val groupingDensity = if (useMonthly) GridDensityMode.MONTHLY_5 else GridDensityMode.STANDARD_3
                val feed = groupingUseCase.buildTimeline(
                    items = items,
                    densityMode = groupingDensity,
                    today = today,
                    zoneId = zoneId,
                    formatter = dateFormatter,
                )
                val validIds = items.asSequence().map { it.id }.toHashSet()
                TimelineSnapshotBundle(
                    items = items,
                    feed = feed,
                    validIds = validIds,
                )
            }
                .flowOn(dispatchers.default)
                .collect { bundle ->
                    // Non-atomic snapshots stay on the main-thread collector; previously this field
                    // was written from the default dispatcher while selection read it on main.
                    cachedMediaItems = bundle.items
                    hasReceivedTimelineSnapshot = true
                    if (!initialSnapshotHasMedia.isCompleted) {
                        initialSnapshotHasMedia.complete(bundle.validIds.isNotEmpty())
                    }
                    setState {
                        copy(
                            isInitialLoading = bundle.feed.isEmpty && !hasCompletedInitialSync,
                            timelineFeed = bundle.feed,
                            selectedIds = selectedIds.intersect(bundle.validIds),
                        )
                    }
                }
        }

        viewModelScope.launch {
            var reportedError: String? = null
            mediaRepository.scanState.collect { scanState ->
                setState { copy(isSyncing = scanState.isScanning) }
                val error = scanState.lastError
                if (error != null && error != reportedError) {
                    reportedError = error
                    sendEffect(PhotosEffect.ShowMessage(R.string.timeline_sync_failed))
                } else if (error == null) {
                    reportedError = null
                }
            }
        }
    }

    private data class TimelineSnapshotBundle(
        val items: List<MediaItem>,
        val feed: io.github.wg2038.qinggallery.domain.usecase.TimelineFeed,
        val validIds: Set<Long>,
    )

    override fun onIntent(intent: PhotosIntent) {
        when (intent) {
            PhotosIntent.SyncRequested -> {
                viewModelScope.launch {
                    performSync()
                }
            }

            is PhotosIntent.RefreshDateFormatter -> {
                dateFormatterSpec.value = LocaleFormatterSpec(
                    todayLabel = intent.todayLabel,
                    yesterdayLabel = intent.yesterdayLabel,
                    locale = intent.locale,
                )
            }

            is PhotosIntent.DensityModeChanged -> {
                updateDensityMode(intent.mode)
            }

            is PhotosIntent.MediaTapped -> {
                if (currentState.isSelectionMode) {
                    toggleSingleId(intent.media.id)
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
                if (shareJob?.isActive == true) return
                val selectedItems = selectedMediaItems()
                if (selectedItems.isNotEmpty()) {
                    if (selectedItems.size > SystemMediaRequests.MAX_SHARE_BATCH_SIZE) {
                        sendEffect(PhotosEffect.ShowMessage(R.string.share_prepare_failed))
                        return
                    }
                    shareJob = viewModelScope.launch {
                        val stripExif = preferencesRepository.stripExifOnShare.first()
                        val prepared = ExifStripper.prepareShareSelection(
                            context = appContext,
                            items = selectedItems,
                            stripExifOnShare = stripExif,
                            dispatchers = dispatchers,
                        )
                        if (prepared.items.isNotEmpty()) {
                            sendEffect(
                                PhotosEffect.LaunchShareChooser(
                                    items = prepared.items,
                                    uris = prepared.uris,
                                ),
                            )
                        } else {
                            sendEffect(PhotosEffect.ShowMessage(R.string.share_prepare_failed))
                        }
                    }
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
                    val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                        withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavoriteFailedUris(appContext, uris, isFavorite = targetFavorite)
                        }
                    } else {
                        uris
                    }
                    if (failedUris.isEmpty()) {
                        mediaRepository.applyFavoriteState(ids, isFavorite = targetFavorite)
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val failedUriSet = failedUris.toHashSet()
                    val failedPairs = ids.indices
                        .filter { uris[it] in failedUriSet }
                        .map { uris[it] to ids[it] }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyFavoriteState(succeededIds, isFavorite = targetFavorite)
                    }
                    enqueueAndLaunchSystemWrite(
                        action = if (targetFavorite) MediaActionType.FAVORITE else MediaActionType.UNFAVORITE,
                        uris = failedPairs.map { it.first },
                        ids = failedPairs.map { it.second },
                    )
                }
            }

            PhotosIntent.TrashSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isNotEmpty()) {
                    executeTrash(selectedItems)
                }
            }

            is PhotosIntent.UndoTrash -> {
                val items = intent.items
                if (items.isEmpty()) return
                val uris = items.map { it.contentUri.toUri() }
                val ids = items.map { it.id }
                viewModelScope.launch {
                    val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                        withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrashFailedUris(appContext, uris, isTrashed = false)
                        }
                    } else {
                        uris
                    }
                    if (failedUris.isEmpty()) {
                        mediaRepository.applyTrashedState(ids, isTrashed = false)
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val failedUriSet = failedUris.toHashSet()
                    val failedPairs = ids.indices
                        .filter { uris[it] in failedUriSet }
                        .map { uris[it] to ids[it] }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyTrashedState(succeededIds, isTrashed = false)
                    }
                    enqueueAndLaunchSystemWrite(
                        action = MediaActionType.RESTORE,
                        uris = failedPairs.map { it.first },
                        ids = failedPairs.map { it.second },
                    )
                }
            }

            is PhotosIntent.SystemWriteCompleted -> {
                handleSystemWriteResult(intent)
            }
        }
    }

    private fun executeTrash(items: List<MediaItem>) {
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        viewModelScope.launch {
            val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrashFailedUris(appContext, uris, isTrashed = true)
                }
            } else {
                uris
            }
            if (failedUris.isEmpty()) {
                mediaRepository.applyTrashedState(ids, isTrashed = true)
                setState { copy(selectedIds = emptySet()) }
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                sendEffect(PhotosEffect.ShowTrashUndoSnackbar(items))
                return@launch
            }
            val failedUriSet = failedUris.toHashSet()
            val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
            if (succeededIds.isNotEmpty()) {
                mediaRepository.applyTrashedState(succeededIds, isTrashed = true)
            }
            launchSystemTrashRequest(items.filterIndexed { index, _ -> uris[index] in failedUriSet })
        }
    }

    private fun launchSystemTrashRequest(items: List<MediaItem>) {
        enqueueAndLaunchSystemWrite(
            action = MediaActionType.TRASH,
            uris = items.map { it.contentUri.toUri() },
            ids = items.map { it.id },
        )
    }

    private fun enqueueAndLaunchSystemWrite(
        action: MediaActionType,
        uris: List<Uri>,
        ids: List<Long>,
    ) {
        pendingSystemWriteQueue.clear()
        val pairCount = minOf(uris.size, ids.size)
        if (pairCount == 0) return
        val batchSize = SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE
        var offset = 0
        while (offset < pairCount) {
            val end = minOf(offset + batchSize, pairCount)
            pendingSystemWriteQueue.addLast(
                PendingSystemWriteBatch(
                    action = action,
                    uris = uris.subList(offset, end).toList(),
                    targetIds = ids.subList(offset, end).toList(),
                ),
            )
            offset = end
        }
        launchNextQueuedSystemWrite()
    }

    private fun launchNextQueuedSystemWrite(): Boolean {
        val next = pendingSystemWriteQueue.removeFirstOrNull() ?: return false
        val sender = when (next.action) {
            MediaActionType.FAVORITE -> SystemMediaRequests.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = true,
            )

            MediaActionType.UNFAVORITE -> SystemMediaRequests.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = false,
            )

            MediaActionType.TRASH -> SystemMediaRequests.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = true,
            )

            MediaActionType.RESTORE -> SystemMediaRequests.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = false,
            )
        }
        if (sender == null) {
            pendingSystemWriteQueue.clear()
            sendEffect(PhotosEffect.ShowMessage(R.string.viewer_action_failed))
            return false
        }
        sendEffect(
            PhotosEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = next.action,
                targetIds = next.targetIds,
            ),
        )
        return true
    }

    private fun updateDensityMode(mode: GridDensityMode) {
        if (currentState.densityMode == mode) return
        val requestId = ++latestDensityRequestId
        pendingDensityTarget = mode
        setState { copy(densityMode = mode) }
        optimisticDensityMode.value = mode
        viewModelScope.launch {
            densityWriteMutex.withLock {
                if (requestId != latestDensityRequestId) return@withLock
                try {
                    preferencesRepository.setGridDensityMode(mode)
                    if (latestDensityRequestId == requestId && lastPersistedDensityMode == mode) {
                        pendingDensityTarget = null
                    }
                } catch (t: Throwable) {
                    if (latestDensityRequestId == requestId) {
                        pendingDensityTarget = null
                    }
                    throw t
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
            pendingSystemWriteQueue.clear()
            return
        }

        viewModelScope.launch {
            val hasNextBatch = pendingSystemWriteQueue.firstOrNull()?.action == intent.action
            when (intent.action) {
                MediaActionType.FAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                }

                MediaActionType.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                }

                MediaActionType.TRASH -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                    setState {
                        copy(
                            selectedIds = if (hasNextBatch) {
                                selectedIds - intent.targetIds.toSet()
                            } else {
                                emptySet()
                            },
                        )
                    }
                }

                MediaActionType.RESTORE -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                }
            }
            if (hasNextBatch) {
                if (!launchNextQueuedSystemWrite()) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                }
            } else {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
            }
        }
    }

    internal companion object {
        internal const val INITIAL_SYNC_DELAY_MS = 400L
    }
}
