package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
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
    private var pendingDensityTarget: GridDensityMode? = null
    private var latestDensityRequestId: Long = 0L
    private var shareJob: Job? = null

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
                    val failedIds = ids.filterIndexed { index, _ -> uris[index] in failedUris }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUris }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyFavoriteState(succeededIds, isFavorite = targetFavorite)
                    }
                    val sender = SystemMediaRequests.createFavoriteIntentSender(
                        context = appContext,
                        uris = failedUris,
                        isFavorite = targetFavorite,
                    ) ?: return@launch
                    sendEffect(
                        PhotosEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = if (targetFavorite) MediaActionType.FAVORITE else MediaActionType.UNFAVORITE,
                            targetIds = failedIds,
                        ),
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
                    val failedIds = ids.filterIndexed { index, _ -> uris[index] in failedUris }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUris }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyTrashedState(succeededIds, isTrashed = false)
                    }
                    val sender = SystemMediaRequests.createTrashIntentSender(
                        context = appContext,
                        uris = failedUris,
                        isTrashed = false,
                    ) ?: return@launch
                    sendEffect(
                        PhotosEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = MediaActionType.RESTORE,
                            targetIds = failedIds,
                        ),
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
            val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUris }
            if (succeededIds.isNotEmpty()) {
                mediaRepository.applyTrashedState(succeededIds, isTrashed = true)
            }
            launchSystemTrashRequest(items.filter { it.contentUri.toUri() in failedUris })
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
            return
        }

        viewModelScope.launch {
            when (intent.action) {
                MediaActionType.FAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                }

                MediaActionType.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                }

                MediaActionType.TRASH -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                    setState { copy(selectedIds = emptySet()) }
                }

                MediaActionType.RESTORE -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                }
            }
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        }
    }

    internal companion object {
        internal const val INITIAL_SYNC_DELAY_MS = 400L
    }
}
