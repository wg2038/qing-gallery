package io.github.wg2038.qinggallery.ui.about

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.update.AuthorAvatarStore
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class UpdateLogViewModel(
    private val updateChecker: UpdateChecker,
    private val authorAvatarStore: AuthorAvatarStore,
) : MviViewModel<UpdateLogUiState, UpdateLogIntent, UpdateLogEffect>(
    initialState = UpdateLogUiState(),
) {

    private var refreshJob: Job? = null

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
        refreshJob?.cancel()
        setState { copy(isLoadingCommits = true, isLoadingReleases = true) }
        refreshJob = viewModelScope.launch {
            launch {
                authorAvatarStore.forceRefresh()
            }
            launch {
                val commitsRes = updateChecker.fetchCommits(forceNetwork = true)
                setState {
                    copy(
                        isLoadingCommits = false,
                        commits = commitsRes.commits,
                    )
                }
            }
            launch {
                val releasesRes = updateChecker.fetchReleases()
                setState {
                    copy(
                        isLoadingReleases = false,
                        releases = releasesRes.releases,
                    )
                }
            }
        }
    }
}
