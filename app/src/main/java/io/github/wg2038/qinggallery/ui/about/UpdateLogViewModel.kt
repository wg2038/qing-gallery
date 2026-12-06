package io.github.wg2038.qinggallery.ui.about

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.update.AuthorAvatarStore
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import kotlinx.coroutines.launch

class UpdateLogViewModel(
    private val updateChecker: UpdateChecker,
    private val authorAvatarStore: AuthorAvatarStore,
) : MviViewModel<UpdateLogUiState, UpdateLogIntent, UpdateLogEffect>(
    initialState = UpdateLogUiState(),
) {

    init {
        refreshAll()
    }

    override fun onIntent(intent: UpdateLogIntent) {
        when (intent) {
            is UpdateLogIntent.TabSelected -> setState { copy(selectedTab = intent.tab) }
            UpdateLogIntent.RefreshClicked -> refreshAll()
        }
    }

    private fun refreshAll() {
        setState { copy(isLoadingCommits = true, isLoadingReleases = true, errorMessage = null) }
        viewModelScope.launch {
            authorAvatarStore.forceRefresh()
        }
        viewModelScope.launch {
            val commitsRes = updateChecker.fetchCommits(forceNetwork = true)
            setState {
                copy(
                    isLoadingCommits = false,
                    commits = commitsRes.commits,
                    isUsingCache = commitsRes.fromCache,
                    errorMessage = commitsRes.errorMessage,
                )
            }
        }
        viewModelScope.launch {
            val releasesRes = updateChecker.fetchReleases()
            setState {
                copy(
                    isLoadingReleases = false,
                    releases = releasesRes.releases,
                    isUsingCache = isUsingCache || releasesRes.fromCache,
                )
            }
        }
    }
}
