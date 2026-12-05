package io.github.wg2038.qinggallery.ui.settings

import android.net.Uri
import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings

data class SettingsUiState(
    val settings: UserGallerySettings = UserGallerySettings(),
    val privacySettings: PrivacySettings = PrivacySettings(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
    val cacheSizeBytes: Long = 0L,
    val isRescanning: Boolean = false,
    val showHiddenSheet: Boolean = false,
    val showPinSetupDialog: Boolean = false,
    val pendingEnableAppLockAfterPin: Boolean = false,
) : UiState

sealed interface SettingsIntent : UiIntent {
    data class DynamicColorChanged(val enabled: Boolean) : SettingsIntent
    data class ThemeModeChanged(val mode: QingThemeMode) : SettingsIntent
    data class PaletteSelected(val palette: QingSeedPalette) : SettingsIntent
    data class AmoledChanged(val enabled: Boolean) : SettingsIntent
    data class UseSystemFontChanged(val enabled: Boolean) : SettingsIntent
    data class GridDensitySelected(val density: GridDensityMode) : SettingsIntent
    data class StackSimilarChanged(val enabled: Boolean) : SettingsIntent
    data class StripExifOnShareChanged(val enabled: Boolean) : SettingsIntent
    data class TrashRetentionSelected(val days: Int) : SettingsIntent
    data class VideoMutedChanged(val muted: Boolean) : SettingsIntent
    data class VideoAutoPlayChanged(val autoPlay: Boolean) : SettingsIntent
    data class AppLockChanged(val enabled: Boolean) : SettingsIntent
    data class BiometricChanged(val enabled: Boolean) : SettingsIntent
    data class AppLockTimeoutSelected(val timeout: AppLockTimeout) : SettingsIntent
    data class BlockScreenshotsChanged(val block: Boolean) : SettingsIntent
    data class LocalAiEnabledChanged(val enabled: Boolean) : SettingsIntent
    data class AiRequireChargingChanged(val requireCharging: Boolean) : SettingsIntent
    data object ReindexAiClicked : SettingsIntent
    data object OpenPinSetupDialog : SettingsIntent
    data object ClosePinSetupDialog : SettingsIntent
    data class SavePin(val pin: String) : SettingsIntent
    data class UnhideBucket(val bucketId: Long) : SettingsIntent
    data object OpenHiddenSheet : SettingsIntent
    data object CloseHiddenSheet : SettingsIntent
    data object RescanMediaClicked : SettingsIntent
    data object ClearCacheClicked : SettingsIntent
    data class ExportConfigToUri(val uri: Uri) : SettingsIntent
    data class ImportConfigFromUri(val uri: Uri) : SettingsIntent
}

sealed interface SettingsEffect : UiEffect {
    data class ShowMessage(
        @param:StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : SettingsEffect
}
