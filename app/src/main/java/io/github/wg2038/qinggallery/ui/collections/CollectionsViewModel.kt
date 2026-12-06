package io.github.wg2038.qinggallery.ui.collections

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * MVI ViewModel aggregating smart collections, device folders, and album grid column state.
 */
class CollectionsViewModel(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<CollectionsUiState, CollectionsIntent, CollectionsEffect>(
    initialState = CollectionsUiState(),
) {

    private var pendingColumnsTarget: AlbumGridColumns? = null
    private var latestColumnsRequestId: Long = 0L

    init {
        observeCollections()
        observeAlbumGridColumns()
    }

    private fun observeCollections() {
        viewModelScope.launch {
            combine(
                mediaRepository.observeAllIndexedMedia(),
                preferencesRepository.pinnedBucketIds.distinctUntilChanged(),
                preferencesRepository.hiddenBucketIds.distinctUntilChanged(),
            ) { allItems, pinnedBucketIds, hiddenBucketIds ->
                aggregationUseCase.aggregate(
                    allItems = allItems,
                    pinnedBucketIds = pinnedBucketIds,
                    hiddenBucketIds = hiddenBucketIds,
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

            CollectionsIntent.OpenHiddenSheet -> setState { copy(showHiddenSheet = true) }
            CollectionsIntent.CloseHiddenSheet -> setState { copy(showHiddenSheet = false) }
        }
    }

    private fun updateAlbumGridColumns(columns: AlbumGridColumns) {
        if (currentState.albumGridColumns == columns) return
        val requestId = ++latestColumnsRequestId
        pendingColumnsTarget = columns
        setState { copy(albumGridColumns = columns) }
        viewModelScope.launch {
            try {
                preferencesRepository.setAlbumGridColumns(columns)
            } finally {
                if (latestColumnsRequestId == requestId) {
                    pendingColumnsTarget = null
                }
            }
        }
    }
}
