package io.github.wg2038.qinggallery.ui.about

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.update.AuthorAvatarStore
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.data.update.UpdateManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class AboutViewModel(
    private val updateChecker: UpdateChecker,
    private val updateManager: UpdateManager,
    private val authorAvatarStore: AuthorAvatarStore,
) : MviViewModel<AboutUiState, AboutIntent, AboutEffect>(
    initialState = AboutUiState(
        authorAvatarFile = authorAvatarStore.state.value.file,
        authorAvatarVersion = authorAvatarStore.state.value.version,
        isRefreshingAvatar = authorAvatarStore.state.value.isRefreshing,
    ),
) {

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            authorAvatarStore.state.collect { avatar ->
                setState {
                    copy(
                        authorAvatarFile = avatar.file,
                        authorAvatarVersion = avatar.version,
                        isRefreshingAvatar = avatar.isRefreshing,
                    )
                }
            }
        }
        viewModelScope.launch {
            authorAvatarStore.ensureLoadedOnce()
        }
    }

    override fun onIntent(intent: AboutIntent) {
        when (intent) {
            AboutIntent.CheckUpdateClicked -> handleCheckClicked()
            AboutIntent.DownloadUpdateClicked -> startDownload()
            AboutIntent.InstallReadyApkClicked -> installDownloadedApk()
            AboutIntent.DismissUpdateDialog -> setState {
                copy(showUpdateDialog = false, needsInstallPermissionGuidance = false)
            }
            AboutIntent.OpenUpdateDialog -> setState { copy(showUpdateDialog = true) }
            AboutIntent.EnsureAvatarLoaded -> {
                if (currentState.authorAvatarFile == null) {
                    viewModelScope.launch { authorAvatarStore.ensureLoadedOnce() }
                }
            }
            AboutIntent.RefreshAvatarClicked -> {
                viewModelScope.launch { authorAvatarStore.forceRefresh() }
            }
            AboutIntent.RequestInstallPermissionSettings -> {
                sendEffect(AboutEffect.LaunchIntent(updateManager.createInstallPermissionSettingsIntent()))
            }
        }
    }

    private fun handleCheckClicked() {
        val current = currentState.installState
        when (current) {
            is UpdateInstallState.UpdateAvailable,
            is UpdateInstallState.Downloading,
            is UpdateInstallState.ReadyToInstall -> {
                setState { copy(showUpdateDialog = true) }
                return
            }
            UpdateInstallState.Checking -> return
            else -> Unit
        }

        setState { copy(installState = UpdateInstallState.Checking, needsInstallPermissionGuidance = false) }
        viewModelScope.launch {
            authorAvatarStore.forceRefresh()
        }
        viewModelScope.launch {
            val result = updateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
            val nextState = when {
                result.isUpdateAvailable && result.release != null -> {
                    UpdateInstallState.UpdateAvailable(result.release, result.matchingAsset)
                }
                result.release != null -> {
                    UpdateInstallState.UpToDate(BuildConfig.VERSION_NAME)
                }
                result.errorMessage != null -> {
                    UpdateInstallState.Error(result.errorMessage)
                }
                else -> {
                    UpdateInstallState.UpToDate(BuildConfig.VERSION_NAME)
                }
            }
            setState {
                copy(
                    installState = nextState,
                    showUpdateDialog = nextState is UpdateInstallState.UpdateAvailable,
                )
            }
        }
    }

    private fun startDownload() {
        val avail = currentState.installState as? UpdateInstallState.UpdateAvailable ?: return
        val asset = avail.apkAsset ?: run {
            sendEffect(AboutEffect.OpenUrl(avail.release.htmlUrl))
            return
        }
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            updateManager.downloadAndVerifyApk(avail.release, asset).collect { next ->
                setState { copy(installState = next) }
            }
        }
    }

    private fun installDownloadedApk() {
        val ready = currentState.installState as? UpdateInstallState.ReadyToInstall ?: return
        if (!updateManager.canInstallUnknownPackages()) {
            setState { copy(needsInstallPermissionGuidance = true) }
            return
        }
        setState { copy(needsInstallPermissionGuidance = false) }
        sendEffect(AboutEffect.LaunchIntent(updateManager.createInstallApkIntent(ready.apkFile)))
    }
}
