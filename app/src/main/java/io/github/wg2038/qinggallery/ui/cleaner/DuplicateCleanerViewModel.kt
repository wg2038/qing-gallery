package io.github.wg2038.qinggallery.ui.cleaner

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.media.BitmapHashExtractor
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.DuplicateFinderUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DuplicateCleanerViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<DuplicateCleanerUiState, DuplicateCleanerIntent, DuplicateCleanerEffect>(
    DuplicateCleanerUiState(),
) {
    private var mediaById: Map<Long, MediaItem> = emptyMap()
    private var pendingTrashIds: List<Long> = emptyList()

    init {
        runDuplicateScan()
    }

    override fun onIntent(intent: DuplicateCleanerIntent) {
        when (intent) {
            DuplicateCleanerIntent.RescanClicked -> runDuplicateScan()
            is DuplicateCleanerIntent.SelectFilterMode -> setState { copy(filterMode = intent.mode) }
            is DuplicateCleanerIntent.ToggleItemSelection -> {
                val updated = currentState.selectedDeleteIds.toMutableSet().apply {
                    if (!remove(intent.mediaId)) add(intent.mediaId)
                }
                setState {
                    copy(
                        selectedDeleteIds = updated,
                        estimatedReclaimBytes = DuplicateFinderUseCase.calculateReclaimableBytes(mediaById, updated),
                    )
                }
            }
            DuplicateCleanerIntent.SelectRecommendedAll -> {
                val rec = DuplicateFinderUseCase.defaultDeleteSelection(currentState.visibleGroups)
                setState {
                    copy(
                        selectedDeleteIds = rec,
                        estimatedReclaimBytes = DuplicateFinderUseCase.calculateReclaimableBytes(mediaById, rec),
                    )
                }
            }
            DuplicateCleanerIntent.ClearAllSelections -> {
                setState { copy(selectedDeleteIds = emptySet(), estimatedReclaimBytes = 0L) }
            }
            DuplicateCleanerIntent.MoveSelectedToTrashClicked -> requestSystemTrash()
            is DuplicateCleanerIntent.OnTrashRequestResult -> handleTrashResult(intent.approved)
        }
    }

    private fun runDuplicateScan() {
        viewModelScope.launch {
            setState { copy(isScanning = true, scanProcessed = 0, scanTotal = 0) }
            val result = withContext(dispatchers.io) {
                val allImages = mediaRepository.observeAllIndexedMedia().first()
                    .filter { !it.isTrashed && it.mediaType == MediaType.IMAGE }

                val missing = allImages.filter { it.dHash == null }
                val computedHashes = HashMap<Long, Long>()
                if (missing.isNotEmpty()) {
                    setState { copy(scanTotal = missing.size) }
                    missing.forEachIndexed { idx, item ->
                        val h = BitmapHashExtractor.computeDHash(appContext, item)
                        if (h != null) {
                            computedHashes[item.id] = h
                            mediaRepository.updateDHash(item.id, h)
                        }
                        if (idx % 12 == 0 || idx == missing.lastIndex) {
                            setState { copy(scanProcessed = idx + 1) }
                        }
                    }
                }

                val enriched = allImages.map { item ->
                    val h = item.dHash ?: computedHashes[item.id]
                    if (h != null && item.dHash == null) item.copy(dHash = h) else item
                }
                mediaById = enriched.associateBy { it.id }

                val initialGroups = DuplicateFinderUseCase.findDuplicateGroups(enriched)
                val sharpnessMap = HashMap<Long, Float>()
                for (group in initialGroups) {
                    for (item in group.items) {
                        sharpnessMap[item.id] = BitmapHashExtractor.computeSharpnessScore(appContext, item)
                    }
                }
                DuplicateFinderUseCase.findDuplicateGroups(enriched, sharpnessMap)
            }

            val defaults = DuplicateFinderUseCase.defaultDeleteSelection(result)
            val bytes = DuplicateFinderUseCase.calculateReclaimableBytes(mediaById, defaults)
            setState {
                copy(
                    isScanning = false,
                    allGroups = result,
                    selectedDeleteIds = defaults,
                    estimatedReclaimBytes = bytes,
                )
            }
        }
    }

    private fun requestSystemTrash() {
        val ids = currentState.selectedDeleteIds.toList()
        if (ids.isEmpty() || currentState.isTrashing) return
        val uris = ids.mapNotNull { mediaById[it]?.contentUri?.toUri() }
        if (uris.isEmpty()) return

        pendingTrashIds = ids
        setState { copy(isTrashing = true) }
        val sender = SystemMediaRequests.createTrashIntentSender(appContext, uris, isTrashed = true)
        if (sender != null) {
            sendEffect(DuplicateCleanerEffect.LaunchSystemTrashRequest(sender))
        } else {
            pendingTrashIds = emptyList()
            setState { copy(isTrashing = false) }
        }
    }

    private fun handleTrashResult(approved: Boolean) {
        val trashed = pendingTrashIds
        pendingTrashIds = emptyList()
        if (!approved || trashed.isEmpty()) {
            setState { copy(isTrashing = false) }
            return
        }
        viewModelScope.launch {
            mediaRepository.applyTrashedState(trashed, isTrashed = true)
            setState { copy(isTrashing = false) }
            sendEffect(
                DuplicateCleanerEffect.ShowMessage(
                    appContext.resources.getQuantityString(R.plurals.cleaner_trashed_toast, trashed.size, trashed.size),
                ),
            )
            runDuplicateScan()
        }
    }
}
