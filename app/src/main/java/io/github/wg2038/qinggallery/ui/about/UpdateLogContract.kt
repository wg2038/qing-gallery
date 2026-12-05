package io.github.wg2038.qinggallery.ui.about

import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.update.GitHubCommitEntry
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo

enum class UpdateLogTab {
    MILESTONES,
    COMMITS,
}

data class UpdateLogUiState(
    val selectedTab: UpdateLogTab = UpdateLogTab.MILESTONES,
    val isLoadingCommits: Boolean = false,
    val isLoadingReleases: Boolean = false,
    val commits: List<GitHubCommitEntry> = emptyList(),
    val releases: List<GitHubReleaseInfo> = emptyList(),
    val isUsingCache: Boolean = false,
    val errorMessage: String? = null,
) : UiState

sealed interface UpdateLogIntent : UiIntent {
    data class TabSelected(val tab: UpdateLogTab) : UpdateLogIntent
    data object RefreshClicked : UpdateLogIntent
}

sealed interface UpdateLogEffect : UiEffect
