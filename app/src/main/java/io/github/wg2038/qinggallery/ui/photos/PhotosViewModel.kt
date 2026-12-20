package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.mediastore.DefaultSystemMediaWriteGateway
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaWriteGateway
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import io.github.wg2038.qinggallery.ui.components.BulkMediaWriteCoordinator
import io.github.wg2038.qinggallery.ui.components.BulkMediaWriteKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * MVI ViewModel driving the Photos timeline grid, pinch density persistence,
 * drag-to-select state, and Android native MediaStore write requests.
 */
class PhotosViewModel internal constructor(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    private val writeGateway: SystemMediaWriteGateway = DefaultSystemMediaWriteGateway,
) : MviViewModel<PhotosUiState, PhotosIntent, PhotosEffect>(
    initialState = PhotosUiState(),
) {

    constructor(
        appContext: Context,
        mediaRepository: MediaRepository,
        preferencesRepository: PreferencesRepository,
        dispatchers: DispatcherProvider,
        groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    ) : this(
        appContext = appContext,
        mediaRepository = mediaRepository,
        preferencesRepository = preferencesRepository,
        dispatchers = dispatchers,
        groupingUseCase = groupingUseCase,
        writeGateway = DefaultSystemMediaWriteGateway,
    )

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

    @Volatile
    internal var timelineBuildCount: Int = 0
        private set

    private val writeCoordinator = BulkMediaWriteCoordinator<MediaActionType>(
        appContext = appContext,
        scope = viewModelScope,
        mediaRepository = mediaRepository,
        preferencesRepository = preferencesRepository,
        dispatchers = dispatchers,
        writeGateway = writeGateway,
        kindOf = { action ->
            when (action) {
                MediaActionType.FAVORITE -> BulkMediaWriteKind.FAVORITE
                MediaActionType.UNFAVORITE -> BulkMediaWriteKind.UNFAVORITE
                MediaActionType.TRASH -> BulkMediaWriteKind.TRASH
                MediaActionType.RESTORE -> BulkMediaWriteKind.RESTORE
            }
        },
        fallbackPoolProvider = { cachedMediaItems },
        onLaunchSystemIntentSender = { sender, action, targetIds ->
            sendEffect(
                PhotosEffect.LaunchSystemIntentSender(
                    intentSender = sender,
                    action = action,
                    targetIds = targetIds,
                ),
            )
        },
        onShowMessage = { messageRes -> sendEffect(PhotosEffect.ShowMessage(messageRes)) },
        onShowTrashUndoSnackbar = { items -> sendEffect(PhotosEffect.ShowTrashUndoSnackbar(items)) },
        onLaunchShareChooser = { items, uris ->
            sendEffect(PhotosEffect.LaunchShareChooser(items = items, uris = uris))
        },
        onBatchCommitted = { action, targetIds, hasNextBatch ->
            if (action == MediaActionType.TRASH) {
                setState {
                    copy(
                        selectedIds = if (hasNextBatch) {
                            selectedIds - targetIds.toSet()
                        } else {
                            emptySet()
                        },
                    )
                }
            }
        },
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
            ReverseGeocodeWorker.enqueueIncremental(appContext)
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

        val timelineItemsFlow = mediaRepository.observeTimelineMedia()
            .conflate()
            .distinctUntilChanged(::hasSameTimelineProjection)

        viewModelScope.launch {
            combine(
                timelineItemsFlow,
                groupingGranularityFlow,
                formatterFlow,
            ) { items, useMonthly, dateFormatter ->
                timelineBuildCount++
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

            PhotosIntent.ForceSyncRequested -> {
                viewModelScope.launch {
                    mediaRepository.invalidateSyncGenerationCache()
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
                writeCoordinator.shareSelection(selectedMediaItems())
            }

            PhotosIntent.FavoriteSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isEmpty()) return
                val targetFavorite = !selectedItems.all { it.isFavorite }
                writeCoordinator.launch(
                    items = selectedItems,
                    action = if (targetFavorite) MediaActionType.FAVORITE else MediaActionType.UNFAVORITE,
                )
            }

            PhotosIntent.TrashSelectedClicked -> {
                val selectedItems = selectedMediaItems()
                if (selectedItems.isNotEmpty()) {
                    writeCoordinator.launch(
                        items = selectedItems,
                        action = MediaActionType.TRASH,
                        onAllDirectSucceeded = {
                            setState { copy(selectedIds = emptySet()) }
                            sendEffect(PhotosEffect.ShowTrashUndoSnackbar(selectedItems))
                        },
                    )
                }
            }

            is PhotosIntent.UndoTrash -> {
                writeCoordinator.launch(
                    items = intent.items,
                    action = MediaActionType.RESTORE,
                )
            }

            is PhotosIntent.SystemWriteCompleted -> {
                writeCoordinator.handleSystemWriteResult(
                    action = intent.action,
                    targetIds = intent.targetIds,
                    approved = intent.approved,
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
            densityWriteMutex.withLock {
                if (requestId != latestDensityRequestId) return@withLock
                try {
                    preferencesRepository.setGridDensityMode(mode)
                    if (latestDensityRequestId == requestId && lastPersistedDensityMode == mode) {
                        pendingDensityTarget = null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (latestDensityRequestId == requestId) {
                        pendingDensityTarget = null
                        lastPersistedDensityMode?.let { persisted ->
                            optimisticDensityMode.value = persisted
                            setState { copy(densityMode = persisted) }
                        }
                    }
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

    internal companion object {
        internal const val INITIAL_SYNC_DELAY_MS = 400L
    }
}

internal fun hasSameTimelineProjection(old: List<MediaItem>, new: List<MediaItem>): Boolean {
    if (old === new) return true
    if (old.size != new.size) return false
    for (i in old.indices) {
        val a = old[i]
        val b = new[i]
        if (a.id != b.id ||
            a.contentUri != b.contentUri ||
            a.displayName != b.displayName ||
            a.mimeType != b.mimeType ||
            a.mediaType != b.mediaType ||
            a.dateTakenMillis != b.dateTakenMillis ||
            a.dateAddedSeconds != b.dateAddedSeconds ||
            a.dateModifiedSeconds != b.dateModifiedSeconds ||
            a.width != b.width ||
            a.height != b.height ||
            a.durationMillis != b.durationMillis ||
            a.bucketId != b.bucketId ||
            a.isFavorite != b.isFavorite ||
            a.isTrashed != b.isTrashed
        ) {
            return false
        }
    }
    return true
}
