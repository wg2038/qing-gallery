package io.github.wg2038.qinggallery.ui.settings

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.data.worker.TrashCleanupWorker
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val securityStore: SecurityPreferencesStore,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
    initialSettings: UserGallerySettings = UserGallerySettings(),
    initialPrivacySettings: PrivacySettings = PrivacySettings(),
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(
    initialState = SettingsUiState(
        settings = initialSettings,
        privacySettings = initialPrivacySettings,
    ),
) {

    init {
        observeSettings()
        observeHiddenAlbums()
        observePrivacySettings()
    }

    private fun observePrivacySettings() {
        viewModelScope.launch {
            securityStore.privacySettings.collect { privacy ->
                setState { copy(privacySettings = privacy) }
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            preferencesRepository.settings
                .distinctUntilChanged()
                .collect { settings ->
                    setState { copy(settings = settings) }
                }
        }
    }

    private fun observeHiddenAlbums() {
        viewModelScope.launch {
            combine(
                mediaRepository.observeAlbumBucketSummaries(),
                preferencesRepository.pinnedBucketIds.distinctUntilChanged(),
                preferencesRepository.hiddenBucketIds.distinctUntilChanged(),
            ) { buckets, pinnedBucketIds, hiddenBucketIds ->
                aggregationUseCase.sortAndSplitBuckets(
                    buckets = buckets,
                    pinnedBucketIds = pinnedBucketIds,
                    hiddenBucketIds = hiddenBucketIds,
                ).second
            }
                .flowOn(dispatchers.default)
                .collect { hiddenAlbums ->
                    setState { copy(hiddenAlbums = hiddenAlbums) }
                }
        }
    }

    override fun onIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.DynamicColorChanged -> updateTheme {
                copy(useDynamicColor = intent.enabled)
            }

            is SettingsIntent.ThemeModeChanged -> updateTheme {
                copy(themeMode = intent.mode)
            }

            is SettingsIntent.PaletteSelected -> updateTheme {
                copy(useDynamicColor = false, palette = intent.palette)
            }

            is SettingsIntent.AmoledChanged -> updateTheme {
                copy(amoledPureBlack = intent.enabled)
            }

            is SettingsIntent.UseSystemFontChanged -> updateTheme {
                copy(useSystemFont = intent.enabled)
            }

            is SettingsIntent.StripExifOnShareChanged -> {
                viewModelScope.launch { preferencesRepository.setStripExifOnShare(intent.enabled) }
            }

            is SettingsIntent.TrashRetentionSelected -> {
                viewModelScope.launch {
                    preferencesRepository.setTrashRetentionDays(intent.days)
                    TrashCleanupWorker.enqueueCheckOnce(appContext)
                }
            }

            is SettingsIntent.VideoMutedChanged -> {
                viewModelScope.launch { preferencesRepository.setVideoDefaultMuted(intent.muted) }
            }

            is SettingsIntent.VideoAutoPlayChanged -> {
                viewModelScope.launch { preferencesRepository.setVideoAutoPlay(intent.autoPlay) }
            }

            is SettingsIntent.AppLockChanged -> {
                if (intent.enabled && !currentState.privacySettings.hasPin) {
                    setState { copy(showPinSetupDialog = true, pendingEnableAppLockAfterPin = true) }
                } else {
                    viewModelScope.launch { securityStore.setAppLockEnabled(intent.enabled) }
                }
            }

            is SettingsIntent.BiometricChanged -> {
                viewModelScope.launch { securityStore.setBiometricEnabled(intent.enabled) }
            }

            is SettingsIntent.AppLockTimeoutSelected -> {
                viewModelScope.launch { securityStore.setAppLockTimeout(intent.timeout) }
            }

            SettingsIntent.OpenPinSetupDialog -> {
                setState { copy(showPinSetupDialog = true, pendingEnableAppLockAfterPin = false) }
            }

            SettingsIntent.ClosePinSetupDialog -> {
                setState { copy(showPinSetupDialog = false, pendingEnableAppLockAfterPin = false) }
            }

            is SettingsIntent.SavePin -> {
                val enableAppLock = currentState.pendingEnableAppLockAfterPin
                setState { copy(showPinSetupDialog = false, pendingEnableAppLockAfterPin = false) }
                viewModelScope.launch {
                    if (securityStore.saveNewPin(intent.pin)) {
                        if (enableAppLock) securityStore.setAppLockEnabled(true)
                        sendEffect(SettingsEffect.ShowMessage(R.string.settings_pin_saved))
                    }
                }
            }

            is SettingsIntent.UnhideBucket -> {
                viewModelScope.launch { preferencesRepository.setBucketHidden(intent.bucketId, false) }
            }

            SettingsIntent.OpenHiddenSheet -> setState { copy(showHiddenSheet = true) }
            SettingsIntent.CloseHiddenSheet -> setState { copy(showHiddenSheet = false) }
        }
    }

    private fun updateTheme(
        transform: io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig.() -> io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig,
    ) {
        val updated = currentState.settings.themeConfig.transform()
        viewModelScope.launch {
            preferencesRepository.setThemeConfig(updated)
        }
    }
}
