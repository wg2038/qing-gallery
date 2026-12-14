package io.github.wg2038.qinggallery.ui.collections

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.CollectionsSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * MVI ViewModel aggregating smart collections, device folders, and album grid column state.
 */
class CollectionsViewModel(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
    observeLazily: Boolean = false,
) : MviViewModel<CollectionsUiState, CollectionsIntent, CollectionsEffect>(
    initialState = CollectionsUiState(),
) {

    private val albumColumnsWriteMutex = Mutex()
    private var lastPersistedColumns: AlbumGridColumns? = null
    private var pendingColumnsTarget: AlbumGridColumns? = null
    private var latestColumnsRequestId: Long = 0L
    private var hasStartedObservingCollections: Boolean = false

    init {
        observeAlbumGridColumns()
        if (!observeLazily) {
            activateIfNeeded()
        }
    }

    fun activateIfNeeded() {
        if (hasStartedObservingCollections) return
        hasStartedObservingCollections = true
        observeCollections()
    }

    private fun observeCollections() {
        viewModelScope.launch {
            combine(
                mediaRepository.observeQuickCollectionSummaries(),
                mediaRepository.observeAlbumBucketSummaries(),
                mediaRepository.observePlacesCount(),
                preferencesRepository.pinnedBucketIds.distinctUntilChanged(),
                preferencesRepository.hiddenBucketIds.distinctUntilChanged(),
            ) { quickCards, rawBuckets, placesCount, pinnedBucketIds, hiddenBucketIds ->
                val (visibleAlbums, hiddenAlbums) = aggregationUseCase.sortAndSplitBuckets(
                    buckets = rawBuckets,
                    pinnedBucketIds = pinnedBucketIds,
                    hiddenBucketIds = hiddenBucketIds,
                )
                CollectionsSnapshot(
                    quickCards = quickCards,
                    visibleAlbums = visibleAlbums,
                    hiddenAlbums = hiddenAlbums,
                    placesCount = placesCount,
                )
            }
                .flowOn(dispatchers.default)
                .collect { snapshot ->
                    setState {
                        copy(
                            isLoading = false,
                            quickCards = snapshot.quickCards,
                            visibleAlbums = snapshot.visibleAlbums,
                            hiddenAlbums = snapshot.hiddenAlbums,
                            placesCount = snapshot.placesCount,
                        )
                    }
                }
        }
    }

    private fun observeAlbumGridColumns() {
        viewModelScope.launch {
            preferencesRepository.albumGridColumns
                .distinctUntilChanged()
                .collect { persisted ->
                    lastPersistedColumns = persisted
                    val pending = pendingColumnsTarget
                    if (pending != null) {
                        if (persisted == pending) {
                            pendingColumnsTarget = null
                        }
                        return@collect
                    }
                    setState { copy(albumGridColumns = persisted) }
                }
        }
    }

    override fun onIntent(intent: CollectionsIntent) {
        when (intent) {
            is CollectionsIntent.AlbumGridColumnsChanged -> updateAlbumGridColumns(intent.columns)

            CollectionsIntent.CycleAlbumGridColumns -> {
                updateAlbumGridColumns(currentState.albumGridColumns.nextCycle())
            }

            is CollectionsIntent.TogglePinBucket -> {
                viewModelScope.launch {
                    preferencesRepository.setBucketPinned(intent.bucketId, !intent.currentlyPinned)
                }
            }

            is CollectionsIntent.ToggleHideBucket -> {
                viewModelScope.launch {
                    preferencesRepository.setBucketHidden(intent.bucketId, !intent.currentlyHidden)
                }
            }
        }
    }

    private fun updateAlbumGridColumns(columns: AlbumGridColumns) {
        if (currentState.albumGridColumns == columns) return
        val requestId = ++latestColumnsRequestId
        pendingColumnsTarget = columns
        setState { copy(albumGridColumns = columns) }
        viewModelScope.launch {
            albumColumnsWriteMutex.withLock {
                if (requestId != latestColumnsRequestId) return@withLock
                try {
                    preferencesRepository.setAlbumGridColumns(columns)
                    if (latestColumnsRequestId == requestId && lastPersistedColumns == columns) {
                        pendingColumnsTarget = null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (latestColumnsRequestId == requestId) {
                        pendingColumnsTarget = null
                        lastPersistedColumns?.let { persisted ->
                            setState { copy(albumGridColumns = persisted) }
                        }
                    }
                }
            }
        }
    }
}
