package io.github.wg2038.qinggallery.ui.collections

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.repository.CustomAlbumRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * MVI ViewModel aggregating the 2x2 shortcut collections, user virtual albums, and device folders.
 */
class CollectionsViewModel(
    private val mediaRepository: MediaRepository,
    private val customAlbumRepository: CustomAlbumRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<CollectionsUiState, CollectionsIntent, CollectionsEffect>(
    initialState = CollectionsUiState(),
) {

    private var customizeMediaJob: Job? = null

    init {
        observeCollections()
    }

    private fun observeCollections() {
        viewModelScope.launch {
            combine(
                mediaRepository.observeAllIndexedMedia(),
                customAlbumRepository.observeCustomAlbums(),
                preferencesRepository.settings,
            ) { allItems, customAlbums, settings ->
                val snapshot = aggregationUseCase.aggregate(
                    allItems = allItems,
                    sortOrder = settings.albumSortOrder,
                    pinnedBucketIds = settings.pinnedBucketIds,
                    hiddenBucketIds = settings.hiddenBucketIds,
                )
                Triple(settings.albumSortOrder, snapshot, customAlbums)
            }
                .flowOn(dispatchers.default)
                .collect { (sortOrder, snapshot, customAlbums) ->
                    val updatedCustomizing = currentState.customizingAlbum?.let { active ->
                        customAlbums.firstOrNull { it.id == active.id }
                    }
                    setState {
                        copy(
                            isLoading = false,
                            sortOrder = sortOrder,
                            quickCards = snapshot.quickCards,
                            customAlbums = customAlbums,
                            visibleAlbums = snapshot.visibleAlbums,
                            hiddenAlbums = snapshot.hiddenAlbums,
                            customizingAlbum = updatedCustomizing ?: customizingAlbum,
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
            CollectionsIntent.OpenCreateAlbumDialog -> setState { copy(showCreateAlbumDialog = true) }
            CollectionsIntent.CloseCreateAlbumDialog -> setState { copy(showCreateAlbumDialog = false) }

            is CollectionsIntent.CreateCustomAlbum -> {
                setState { copy(showCreateAlbumDialog = false) }
                viewModelScope.launch {
                    customAlbumRepository.createAlbum(name = intent.name)
                }
            }

            is CollectionsIntent.OpenRenameAlbumDialog -> {
                setState { copy(renamingAlbum = intent.album) }
            }

            CollectionsIntent.CloseRenameAlbumDialog -> {
                setState { copy(renamingAlbum = null) }
            }

            is CollectionsIntent.RenameCustomAlbum -> {
                setState { copy(renamingAlbum = null) }
                viewModelScope.launch {
                    customAlbumRepository.renameAlbum(intent.albumId, intent.newName)
                }
            }

            is CollectionsIntent.OpenCustomizeAlbumSheet -> {
                setState { copy(customizingAlbum = intent.album, customizingAlbumMedia = emptyList()) }
                customizeMediaJob?.cancel()
                customizeMediaJob = viewModelScope.launch {
                    customAlbumRepository.observeAlbumMedia(intent.album.id).collect { items ->
                        setState { copy(customizingAlbumMedia = items) }
                    }
                }
            }

            CollectionsIntent.CloseCustomizeAlbumSheet -> {
                customizeMediaJob?.cancel()
                setState { copy(customizingAlbum = null, customizingAlbumMedia = emptyList()) }
            }

            is CollectionsIntent.UpdateAlbumShape -> {
                viewModelScope.launch {
                    customAlbumRepository.updateCoverShape(intent.albumId, intent.shape)
                }
            }

            is CollectionsIntent.UpdateAlbumCoverMedia -> {
                viewModelScope.launch {
                    customAlbumRepository.updateCoverMedia(intent.albumId, intent.mediaId)
                }
            }

            is CollectionsIntent.TogglePinCustomAlbum -> {
                viewModelScope.launch {
                    customAlbumRepository.setAlbumPinned(intent.albumId, !intent.currentlyPinned)
                }
            }

            is CollectionsIntent.MoveCustomAlbum -> {
                val list = currentState.customAlbums.toMutableList()
                val idx = list.indexOfFirst { it.id == intent.albumId }
                val targetIdx = idx + intent.delta
                if (idx >= 0 && targetIdx in list.indices) {
                    val item = list.removeAt(idx)
                    list.add(targetIdx, item)
                    viewModelScope.launch {
                        customAlbumRepository.reorderAlbums(list.map { it.id })
                    }
                }
            }

            is CollectionsIntent.DeleteCustomAlbum -> {
                viewModelScope.launch {
                    customAlbumRepository.deleteAlbum(intent.albumId)
                }
            }
        }
    }
}
