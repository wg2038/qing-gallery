package io.github.wg2038.qinggallery.ui.people

import android.net.Uri
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.FaceModelState
import io.github.wg2038.qinggallery.domain.model.PersonCluster

data class PeopleDirectoryUiState(
    val modelState: FaceModelState = FaceModelState.NotInstalled,
    val people: List<PersonCluster> = emptyList(),
    val indexedOcrCount: Int = 0,
    val detectedFaceMediaCount: Int = 0,
    val isMergeMode: Boolean = false,
    val mergeSelectedIds: Set<Long> = emptySet(),
    val renamingCluster: PersonCluster? = null,
    val isScanningNow: Boolean = false,
) : UiState

sealed interface PeopleDirectoryIntent : UiIntent {
    data object DownloadModelClicked : PeopleDirectoryIntent
    data object CancelModelDownloadClicked : PeopleDirectoryIntent
    data class ImportModelUri(val uri: Uri) : PeopleDirectoryIntent
    data object DeleteModelClicked : PeopleDirectoryIntent
    data object TriggerAiScanClicked : PeopleDirectoryIntent
    data class OpenRenameDialog(val cluster: PersonCluster) : PeopleDirectoryIntent
    data object DismissRenameDialog : PeopleDirectoryIntent
    data class ConfirmRename(val clusterId: Long, val newName: String) : PeopleDirectoryIntent
    data object ToggleMergeMode : PeopleDirectoryIntent
    data class ToggleMergeCandidate(val clusterId: Long) : PeopleDirectoryIntent
    data object MergeSelectedClicked : PeopleDirectoryIntent
    data class HidePersonClicked(val clusterId: Long) : PeopleDirectoryIntent
}

sealed interface PeopleDirectoryEffect : UiEffect {
    data class ShowMessage(val messageRes: Int) : PeopleDirectoryEffect
    data object EnqueueAiIndexing : PeopleDirectoryEffect
}
