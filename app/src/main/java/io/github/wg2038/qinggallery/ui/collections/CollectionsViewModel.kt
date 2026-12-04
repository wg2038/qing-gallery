package io.github.wg2038.qinggallery.ui.collections

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * MVI ViewModel aggregating the 2x2 shortcut collections and device folders.
 */
class CollectionsViewModel(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<CollectionsUiState, CollectionsIntent, CollectionsEffect>(
    initialState = CollectionsUiState(),
) {

    init {
        observeCollections()
    }

    private fun observeCollections() {
        viewModelScope.launch {
            combine(
                mediaRepository.observeAllIndexedMedia(),
                preferencesRepository.settings,
            ) { allItems, settings ->
                val snapshot = aggregationUseCase.aggregate(
                    allItems = allItems,
                    sortOrder = settings.albumSortOrder,
                    pinnedBucketIds = settings.pinnedBucketIds,
                    hiddenBucketIds = settings.hiddenBucketIds,
                )
                settings.albumSortOrder to snapshot
            }
                .flowOn(dispatchers.default)
                .collect { (sortOrder, snapshot) ->
                    setState {
                        copy(
                            isLoading = false,
                            sortOrder = sortOrder,
                            quickCards = snapshot.quickCards,
                            visibleAlbums = snapshot.visibleAlbums,
                            hiddenAlbums = snapshot.hiddenAlbums,
                        )
                    }
                }
        }
    }

    override fun onIntent(intent: CollectionsIntent) {
        when (intent) {
            is CollectionsIntent.SortOrderChanged -> {
                viewModelScope.launch {
                    preferencesRepository.setAlbumSortOrder(intent.order)
                }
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
}
