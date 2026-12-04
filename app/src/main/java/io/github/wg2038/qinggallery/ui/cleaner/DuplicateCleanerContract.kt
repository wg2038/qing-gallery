package io.github.wg2038.qinggallery.ui.cleaner

import android.content.IntentSender
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.usecase.DuplicateGroup

enum class CleanerFilterMode {
    ALL,
    EXACT_ONLY,
}

data class DuplicateCleanerUiState(
    val isScanning: Boolean = true,
    val scanProcessed: Int = 0,
    val scanTotal: Int = 0,
    val filterMode: CleanerFilterMode = CleanerFilterMode.ALL,
    val allGroups: List<DuplicateGroup> = emptyList(),
    val selectedDeleteIds: Set<Long> = emptySet(),
    val estimatedReclaimBytes: Long = 0L,
    val isTrashing: Boolean = false,
) : UiState {
    val visibleGroups: List<DuplicateGroup>
        get() = when (filterMode) {
            CleanerFilterMode.ALL -> allGroups
            CleanerFilterMode.EXACT_ONLY -> allGroups.filter {
                it.kind == io.github.wg2038.qinggallery.domain.usecase.DuplicateGroupKind.EXACT_OR_NEAR
            }
        }
}

sealed interface DuplicateCleanerIntent : UiIntent {
    data object RescanClicked : DuplicateCleanerIntent
    data class SelectFilterMode(val mode: CleanerFilterMode) : DuplicateCleanerIntent
    data class ToggleItemSelection(val mediaId: Long) : DuplicateCleanerIntent
    data object SelectRecommendedAll : DuplicateCleanerIntent
    data object ClearAllSelections : DuplicateCleanerIntent
    data object MoveSelectedToTrashClicked : DuplicateCleanerIntent
    data class OnTrashRequestResult(val approved: Boolean) : DuplicateCleanerIntent
}

sealed interface DuplicateCleanerEffect : UiEffect {
    data class LaunchSystemTrashRequest(val intentSender: IntentSender) : DuplicateCleanerEffect
    data class ShowMessage(val message: String) : DuplicateCleanerEffect
}
