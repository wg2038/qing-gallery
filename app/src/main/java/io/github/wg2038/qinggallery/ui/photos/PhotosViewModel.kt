package io.github.wg2038.qinggallery.ui.photos

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.MemoriesClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.MemoryStrings
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * MVI ViewModel driving the Photos timeline grid, Memories clusters, pinch density persistence,
 * drag-to-select state, and Android native MediaStore write requests.
 */
class PhotosViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
    private val memoriesUseCase: MemoriesClusterUseCase = MemoriesClusterUseCase(),
) : MviViewModel<PhotosUiState, PhotosIntent, PhotosEffect>(
    initialState = PhotosUiState(),
) {

    private var cachedMediaItems: List<MediaItem> = emptyList()

    init {
        observeTimelineAndPreferences()
        onIntent(PhotosIntent.SyncRequested)
    }

    private fun observeTimelineAndPreferences() {
        val dateFormatter = DefaultTimelineDateFormatter(
            todayLabel = appContext.getString(R.string.timeline_today),
            yesterdayLabel = appContext.getString(R.string.timeline_yesterday),
        )
        val memoryStrings = MemoryStrings(
            onThisDayTitle = appContext.getString(R.string.memory_on_this_day),
            yearsAgoSubtitle = { years -> appContext.getString(R.string.memory_years_ago, years) },
            lastWeekendTitle = appContext.getString(R.string.memory_last_weekend),
            lastWeekendSubtitle = { count -> appContext.getString(R.string.memory_moments_count, count) },
            recentHighlightsTitle = appContext.getString(R.string.memory_recent_highlights),
            recentHighlightsSubtitle = { count -> appContext.getString(R.string.memory_moments_count, count) },
            flashbackTitle = appContext.getString(R.string.memory_flashback),
            flashbackSubtitle = { year, month -> "$year-${month.toString().padStart(2, '0')}" },
        )

        viewModelScope.launch {
            combine(
                mediaRepository.observeTimelineMedia(),
                preferencesRepository.gridDensityMode,
                mediaRepository.scanState,
            ) { items, density, scanState ->
                cachedMediaItems = items
                val today = LocalDate.now()
                val zoneId = ZoneId.systemDefault()
                val feed = groupingUseCase.buildTimeline(
                    items = items,
                    densityMode = density,
                    today = today,
                    zoneId = zoneId,
                    formatter = dateFormatter,
                )
                val memories = memoriesUseCase.computeMemories(
                    items = items,
                    today = today,
                    zoneId = zoneId,
                    strings = memoryStrings,
                )
                val validIds = items.asSequence().map { it.id }.toHashSet()
                Triple(
                    feed to memories,
                    density,
                    scanState.isScanning to validIds,
                )
            }
                .flowOn(dispatchers.default)
                .collect { (feedAndMemories, density, scanningAndValidIds) ->
                    val (feed, memories) = feedAndMemories
                    val (isScanning, validIds) = scanningAndValidIds
                    setState {
                        copy(
                            isInitialLoading = false,
                            isSyncing = isScanning,
                            densityMode = density,
                            memories = memories,
                            timelineFeed = feed,
                            selectedIds = selectedIds.intersect(validIds),
                        )
                    }
                }
        }
    }

    override fun onIntent(intent: PhotosIntent) {
        when (intent) {
            PhotosIntent.SyncRequested -> {
                viewModelScope.launch {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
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
                } else {
                    sendEffect(PhotosEffect.OpenMediaViewer(intent.media.id))
                }
            }

            is PhotosIntent.ToggleSelection -> toggleSingleId(intent.mediaId)

            is PhotosIntent.ToggleGroupSelection -> {
                val groupSet = intent.groupIds.toSet()
                setState {
                    val allSelected = groupSet.isNotEmpty() && groupSet.all { it in selectedIds }
                    val updated = if (allSelected) {
                        selectedIds - groupSet
                    } else {
                        selectedIds + groupSet
                    }
                    copy(selectedIds = updated)
                }
            }

            is PhotosIntent.ApplyDragSelection -> {
                setState {
                    copy(selectedIds = intent.baselineSelectedIds + intent.rangeIds)
                }
            }

            PhotosIntent.SelectAllClicked -> {
                val allIds = currentState.timelineFeed.entries
                    .asSequence()
                    .filterIsInstance<TimelineEntry.MediaTile>()
                    .map { it.media.id }
                    .toSet()
                setState {
                    val next = if (selectedIds.size == allIds.size && allIds.isNotEmpty()) {
                        emptySet()
                    } else {
                        allIds
                    }
                    copy(selectedIds = next)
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
