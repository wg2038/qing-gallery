package io.github.wg2038.qinggallery.ui.about

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.data.update.UpdateManager
import io.github.wg2038.qinggallery.data.worker.UpdateCheckWorker
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class AboutViewModel(
    private val appContext: Context,
    private val preferencesRepository: PreferencesRepository,
    private val updateChecker: UpdateChecker,
    private val updateManager: UpdateManager,
) : MviViewModel<AboutUiState, AboutIntent, AboutEffect>(
    initialState = AboutUiState(),
) {

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.autoCheckUpdates.collect { enabled ->
                setState { copy(autoCheckUpdates = enabled) }
            }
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
            is AboutIntent.AutoCheckUpdatesChanged -> {
                viewModelScope.launch {
                    preferencesRepository.setAutoCheckUpdates(intent.enabled)
                    UpdateCheckWorker.syncSchedule(appContext, intent.enabled)
                }
            }
            AboutIntent.OpenLicensesDialog -> setState { copy(showLicensesDialog = true) }
            AboutIntent.CloseLicensesDialog -> setState { copy(showLicensesDialog = false) }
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
