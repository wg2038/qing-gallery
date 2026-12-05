package io.github.wg2038.qinggallery.ui.about

import android.content.Intent
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.data.update.UpdateInstallState

data class AboutUiState(
    val installState: UpdateInstallState = UpdateInstallState.Idle,
    val autoCheckUpdates: Boolean = true,
    val showUpdateDialog: Boolean = false,
    val showLicensesDialog: Boolean = false,
    val needsInstallPermissionGuidance: Boolean = false,
) : UiState

sealed interface AboutIntent : UiIntent {
    data object CheckUpdateClicked : AboutIntent
    data object DownloadUpdateClicked : AboutIntent
    data object InstallReadyApkClicked : AboutIntent
    data object DismissUpdateDialog : AboutIntent
    data object OpenUpdateDialog : AboutIntent
    data class AutoCheckUpdatesChanged(val enabled: Boolean) : AboutIntent
    data object OpenLicensesDialog : AboutIntent
    data object CloseLicensesDialog : AboutIntent
    data object RequestInstallPermissionSettings : AboutIntent
}

sealed interface AboutEffect : UiEffect {
    data class LaunchIntent(val intent: Intent) : AboutEffect
    data class OpenUrl(val url: String) : AboutEffect
}
