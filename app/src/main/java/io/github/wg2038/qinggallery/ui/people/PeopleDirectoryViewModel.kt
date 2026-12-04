package io.github.wg2038.qinggallery.ui.people

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class PeopleDirectoryViewModel(
    private val aiRepository: AiRepository,
) : MviViewModel<PeopleDirectoryUiState, PeopleDirectoryIntent, PeopleDirectoryEffect>(
    PeopleDirectoryUiState(),
) {
    init {
        combine(
            aiRepository.modelState,
            aiRepository.observeVisiblePeople(),
            aiRepository.observeIndexedOcrCount(),
            aiRepository.observeDetectedFaceMediaCount(),
        ) { model, people, ocrCount, faceMediaCount ->
            currentState.copy(
                modelState = model,
                people = people,
                indexedOcrCount = ocrCount,
                detectedFaceMediaCount = faceMediaCount,
            )
        }
            .onEach { next -> setState { next } }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: PeopleDirectoryIntent) {
        when (intent) {
            PeopleDirectoryIntent.DownloadModelClicked -> {
                viewModelScope.launch {
                    val ok = aiRepository.downloadFaceModel()
                    if (ok) {
                        sendEffect(PeopleDirectoryEffect.ShowMessage(R.string.people_model_ready_toast))
                        sendEffect(PeopleDirectoryEffect.EnqueueAiIndexing)
                    }
                }
            }
            PeopleDirectoryIntent.CancelModelDownloadClicked -> {
                aiRepository.cancelFaceModelDownload()
            }
            is PeopleDirectoryIntent.ImportModelUri -> {
                viewModelScope.launch {
                    val ok = aiRepository.importFaceModel(intent.uri)
                    if (ok) {
                        sendEffect(PeopleDirectoryEffect.ShowMessage(R.string.people_model_ready_toast))
                        sendEffect(PeopleDirectoryEffect.EnqueueAiIndexing)
                    }
                }
            }
            PeopleDirectoryIntent.DeleteModelClicked -> {
                viewModelScope.launch {
                    aiRepository.deleteFaceModel()
                    sendEffect(PeopleDirectoryEffect.ShowMessage(R.string.people_model_deleted_toast))
                }
            }
            PeopleDirectoryIntent.TriggerAiScanClicked -> {
                if (currentState.isScanningNow) return
                setState { copy(isScanningNow = true) }
                sendEffect(PeopleDirectoryEffect.EnqueueAiIndexing)
                viewModelScope.launch {
                    aiRepository.runIncrementalOcrBatch(limit = 15)
                    aiRepository.runIncrementalFaceBatch(limit = 15)
                    setState { copy(isScanningNow = false) }
                }
            }
            is PeopleDirectoryIntent.OpenRenameDialog -> setState { copy(renamingCluster = intent.cluster) }
            PeopleDirectoryIntent.DismissRenameDialog -> setState { copy(renamingCluster = null) }
            is PeopleDirectoryIntent.ConfirmRename -> {
                viewModelScope.launch {
                    aiRepository.renamePerson(intent.clusterId, intent.newName)
                    setState { copy(renamingCluster = null) }
                }
            }
            PeopleDirectoryIntent.ToggleMergeMode -> {
                setState {
                    copy(
                        isMergeMode = !isMergeMode,
                        mergeSelectedIds = emptySet(),
                    )
                }
            }
            is PeopleDirectoryIntent.ToggleMergeCandidate -> {
                val next = currentState.mergeSelectedIds.toMutableSet().apply {
                    if (!remove(intent.clusterId)) add(intent.clusterId)
                }
                setState { copy(mergeSelectedIds = next) }
            }
            PeopleDirectoryIntent.MergeSelectedClicked -> {
                val ids = currentState.mergeSelectedIds.toList()
                if (ids.size < 2) return
                val targetId = currentState.people
                    .filter { it.clusterId in ids }
                    .maxWithOrNull(compareBy<io.github.wg2038.qinggallery.domain.model.PersonCluster> { !it.name.isNullOrBlank() }.thenBy { it.faceCount })
                    ?.clusterId
                    ?: ids.first()
                viewModelScope.launch {
                    aiRepository.mergePersons(ids, targetClusterId = targetId)
                    setState { copy(isMergeMode = false, mergeSelectedIds = emptySet()) }
                    sendEffect(PeopleDirectoryEffect.ShowMessage(R.string.people_merged_toast))
                }
            }
            is PeopleDirectoryIntent.HidePersonClicked -> {
                viewModelScope.launch {
                    aiRepository.setPersonHidden(intent.clusterId, true)
                }
            }
        }
    }
}
