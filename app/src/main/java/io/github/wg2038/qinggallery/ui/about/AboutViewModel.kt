package io.github.wg2038.qinggallery.ui.about

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.update.AuthorAvatarStore
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.update.UpdateCheckOutcome
import io.github.wg2038.qinggallery.data.update.UpdateCheckResult
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import io.github.wg2038.qinggallery.data.update.UpdateErrorReason
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.data.update.UpdateManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class AboutViewModel(
    private val updateChecker: UpdateChecker,
    private val updateManager: UpdateManager,
    private val authorAvatarStore: AuthorAvatarStore,
    initialAvailableUpdate: UpdateCheckResult? = null,
    private val onUpdateCheckResult: (UpdateCheckResult) -> Unit = {},
) : MviViewModel<AboutUiState, AboutIntent, AboutEffect>(
    initialState = AboutUiState(
        installState = initialAvailableUpdate
            ?.takeIf { it.outcome == UpdateCheckOutcome.UPDATE_AVAILABLE && it.release != null }
            ?.let { result ->
                UpdateInstallState.UpdateAvailable(
                    release = checkNotNull(result.release),
                    apkAsset = result.matchingAsset,
                )
            }
            ?: UpdateInstallState.Idle,
        authorAvatarFile = authorAvatarStore.state.value.file,
        authorAvatarVersion = authorAvatarStore.state.value.version,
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
            AboutIntent.ResumePendingInstallIfPermitted -> {
                if (currentState.installState is UpdateInstallState.ReadyToInstall &&
                    currentState.needsInstallPermissionGuidance &&
                    updateManager.canInstallUnknownPackages()
                ) {
                    installDownloadedApk()
                }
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
            onUpdateCheckResult(result)
            // Every manual check ends in one of four visible outcomes: the update dialog for a new
            // release, a persistent inline status for the rest, plus a snackbar so the result of
            // this tap is never silently swallowed when the spinner stops.
            val nextState = when (result.outcome) {
                UpdateCheckOutcome.UPDATE_AVAILABLE -> UpdateInstallState.UpdateAvailable(
                    release = checkNotNull(result.release),
                    apkAsset = result.matchingAsset,
                )
                UpdateCheckOutcome.UP_TO_DATE -> UpdateInstallState.UpToDate(BuildConfig.VERSION_NAME)
                UpdateCheckOutcome.NO_RELEASES -> UpdateInstallState.NoReleases
                UpdateCheckOutcome.CHECK_FAILED -> UpdateInstallState.CheckFailed
            }
            setState {
                copy(
                    installState = nextState,
                    showUpdateDialog = nextState is UpdateInstallState.UpdateAvailable,
                )
            }
            when (result.outcome) {
                UpdateCheckOutcome.UP_TO_DATE -> sendEffect(
                    AboutEffect.ShowMessage(
                        messageRes = R.string.about_update_status_latest,
                        formatArg = BuildConfig.VERSION_NAME,
                    ),
                )
                UpdateCheckOutcome.NO_RELEASES -> sendEffect(
                    AboutEffect.ShowMessage(messageRes = R.string.about_update_none_available),
                )
                UpdateCheckOutcome.CHECK_FAILED -> sendEffect(
                    AboutEffect.ShowMessage(messageRes = R.string.about_update_check_failed),
                )
                UpdateCheckOutcome.UPDATE_AVAILABLE -> Unit
            }
        }
    }

    private fun startDownload() {
        val (release, apkAsset) = when (val current = currentState.installState) {
            is UpdateInstallState.UpdateAvailable -> current.release to current.apkAsset
            is UpdateInstallState.Error -> {
                val rel = current.release ?: return
                rel to current.apkAsset
            }
            else -> return
        }
        val asset = apkAsset ?: run {
            sendEffect(AboutEffect.OpenUrl(release.htmlUrl))
            return
        }
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            updateManager.downloadAndVerifyApk(release, asset)
                .catch { error ->
                    setState {
                        copy(
                            installState = UpdateInstallState.Error(
                                message = error.message ?: "Download failed",
                                reason = UpdateErrorReason.DOWNLOAD_FAILED,
                                detail = error.message?.takeIf { it.isNotBlank() },
                                release = release,
                                apkAsset = asset,
                            ),
                        )
                    }
                }
                .collect { next ->
                    setState {
                        copy(
                            installState = next,
                            showUpdateDialog = if (next is UpdateInstallState.Error && next.release == null) {
                                false
                            } else {
                                showUpdateDialog
                            },
                        )
                    }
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
