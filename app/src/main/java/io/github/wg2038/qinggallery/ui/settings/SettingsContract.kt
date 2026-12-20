package io.github.wg2038.qinggallery.ui.settings

import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings

/**
 * Sensitive privacy settings changes that must be re-authenticated before they are applied.
 * Re-enabling biometrics always requires PIN verification so the Keystore key can be safely
 * rebound to the current biometric enrollment set.
 */
sealed interface SettingsAuthAction {
    data object DisableAppLock : SettingsAuthAction
    data object DisableBiometric : SettingsAuthAction
    data object EnableBiometric : SettingsAuthAction
    data class ChangeLockTimeout(val timeout: AppLockTimeout) : SettingsAuthAction
}

data class SettingsUiState(
    val settings: UserGallerySettings = UserGallerySettings(),
    val privacySettings: PrivacySettings = PrivacySettings(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
    /**
     * Resolved off the composition thread: [QingAppLanguage.current] reads the per-app locale over
     * IPC, so the screen starts from a configuration-only guess and refines it asynchronously.
     */
    val appLanguage: QingAppLanguage = QingAppLanguage.ENGLISH,
    /** Biometric hardware capability, probed once in the view model instead of on the first frame. */
    val canUseBiometric: Boolean = false,
    val showHiddenSheet: Boolean = false,
    val showPinSetupDialog: Boolean = false,
    val pendingEnableAppLockAfterPin: Boolean = false,
    val pendingAuthAction: SettingsAuthAction? = null,
) : UiState

sealed interface SettingsIntent : UiIntent {
    data class DynamicColorChanged(val enabled: Boolean) : SettingsIntent
    data class ThemeModeChanged(val mode: QingThemeMode) : SettingsIntent
    data class PaletteSelected(val palette: QingSeedPalette) : SettingsIntent
    data class AmoledChanged(val enabled: Boolean) : SettingsIntent
    data class UseSystemFontChanged(val enabled: Boolean) : SettingsIntent
    data class LanguageChanged(val language: QingAppLanguage) : SettingsIntent
    data object RefreshAppLanguage : SettingsIntent
    data class StripExifOnShareChanged(val enabled: Boolean) : SettingsIntent
    data class TrashRetentionSelected(val days: Int) : SettingsIntent
    data class VideoMutedChanged(val muted: Boolean) : SettingsIntent
    data class VideoAutoPlayChanged(val autoPlay: Boolean) : SettingsIntent
    data class AppLockChanged(val enabled: Boolean) : SettingsIntent
    data class BiometricChanged(val enabled: Boolean) : SettingsIntent
    data class AppLockTimeoutSelected(val timeout: AppLockTimeout) : SettingsIntent
    data object ClosePinSetupDialog : SettingsIntent
    data class SavePin(val pin: String) : SettingsIntent
    data object AuthVerified : SettingsIntent
    data object DismissAuthPrompt : SettingsIntent
    data class UnhideBucket(val bucketId: Long) : SettingsIntent
    data object OpenHiddenSheet : SettingsIntent
    data object CloseHiddenSheet : SettingsIntent
}

/**
 * Settings surfaces no transient messages, so the effect channel stays empty by design.
 */
@Suppress("unused")
sealed interface SettingsEffect : UiEffect
