package io.github.wg2038.qinggallery.ui.about

import android.content.Intent
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import java.io.File

data class AboutUiState(
    val installState: UpdateInstallState = UpdateInstallState.Idle,
    val showUpdateDialog: Boolean = false,
    val needsInstallPermissionGuidance: Boolean = false,
    val authorAvatarFile: File? = null,
    val authorAvatarVersion: Long = 0L,
) : UiState {
    val hasUpdateBadge: Boolean
        get() = installState is UpdateInstallState.UpdateAvailable ||
            installState is UpdateInstallState.ReadyToInstall
}

sealed interface AboutIntent : UiIntent {
    data object CheckUpdateClicked : AboutIntent
    data object DownloadUpdateClicked : AboutIntent
    data object InstallReadyApkClicked : AboutIntent
    data object DismissUpdateDialog : AboutIntent
    data object OpenUpdateDialog : AboutIntent
    data object EnsureAvatarLoaded : AboutIntent
    data object RefreshAvatarClicked : AboutIntent
    data object RequestInstallPermissionSettings : AboutIntent
    data object ResumePendingInstallIfPermitted : AboutIntent
}

sealed interface AboutEffect : UiEffect {
    data class LaunchIntent(val intent: Intent) : AboutEffect
    data class OpenUrl(val url: String) : AboutEffect
    data class ShowMessage(@param:StringRes val messageRes: Int, val formatArg: String? = null) : AboutEffect
}
