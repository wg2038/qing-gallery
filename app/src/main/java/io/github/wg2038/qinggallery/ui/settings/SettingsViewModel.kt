package io.github.wg2038.qinggallery.ui.settings

import android.content.Context
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val securityStore: SecurityPreferencesStore,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(
    initialState = SettingsUiState(),
) {

    init {
        observeSettingsAndHiddenAlbums()
        observePrivacySettings()
        refreshCacheSize()
        refreshManageMediaPermission()
    }

    private fun observePrivacySettings() {
        viewModelScope.launch {
            securityStore.privacySettings.collect { privacy ->
                setState { copy(privacySettings = privacy) }
            }
        }
    }

    private fun observeSettingsAndHiddenAlbums() {
        viewModelScope.launch {
            combine(
                preferencesRepository.settings,
                mediaRepository.observeAllIndexedMedia(),
                mediaRepository.scanState,
            ) { settings, allItems, scanState ->
                val hiddenAlbums = aggregationUseCase.aggregate(
                    allItems = allItems,
                    pinnedBucketIds = settings.pinnedBucketIds,
                    hiddenBucketIds = settings.hiddenBucketIds,
                ).hiddenAlbums
                Triple(settings, hiddenAlbums, scanState.isScanning)
            }
                .flowOn(dispatchers.default)
                .collect { (settings, hiddenAlbums, scanning) ->
                    setState {
                        copy(
                            settings = settings,
                            hiddenAlbums = hiddenAlbums,
                            isRescanning = scanning,
                        )
                    }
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

            is SettingsIntent.GridDensitySelected -> {
                viewModelScope.launch { preferencesRepository.setGridDensityMode(intent.density) }
            }

            is SettingsIntent.StackSimilarChanged -> {
                viewModelScope.launch { preferencesRepository.setStackSimilarPhotos(intent.enabled) }
            }

            is SettingsIntent.StripExifOnShareChanged -> {
                viewModelScope.launch { preferencesRepository.setStripExifOnShare(intent.enabled) }
            }

            is SettingsIntent.TrashRetentionSelected -> {
                viewModelScope.launch {
                    preferencesRepository.setTrashRetentionDays(intent.days)
                    io.github.wg2038.qinggallery.data.worker.TrashCleanupWorker.enqueueCheckOnce(appContext)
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

            is SettingsIntent.LocalAiEnabledChanged -> {
                viewModelScope.launch {
                    preferencesRepository.setLocalAiIndexingEnabled(intent.enabled)
                    if (intent.enabled) {
                        io.github.wg2038.qinggallery.data.worker.AiIndexingWorker.enqueueIncremental(
                            context = appContext,
                            requireCharging = currentState.settings.aiRequireCharging,
                        )
                    }
                }
            }

            is SettingsIntent.AiRequireChargingChanged -> {
                viewModelScope.launch {
                    preferencesRepository.setAiRequireCharging(intent.requireCharging)
                }
            }

            SettingsIntent.ReindexAiClicked -> {
                io.github.wg2038.qinggallery.data.worker.AiIndexingWorker.enqueueIncremental(
                    context = appContext,
                    requireCharging = false,
                )
                sendEffect(SettingsEffect.ShowMessage(R.string.settings_ai_reindex_started))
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

            SettingsIntent.RescanMediaClicked -> {
                viewModelScope.launch {
                    mediaRepository.syncWithMediaStore(forceFullScan = true)
                    val count = mediaRepository.scanState.value.indexedCount
                    sendEffect(SettingsEffect.ShowMessage(R.string.settings_rescan_done, count))
                }
            }

            SettingsIntent.ClearCacheClicked -> {
                viewModelScope.launch {
                    clearCaches()
                    refreshCacheSize()
                    sendEffect(SettingsEffect.ShowMessage(R.string.settings_cache_cleared))
                }
            }

            SettingsIntent.RefreshManageMediaPermission -> refreshManageMediaPermission()
        }
    }

    private fun refreshManageMediaPermission() {
        setState { copy(canManageMedia = SystemMediaRequests.canManageMedia(appContext)) }
    }

    private fun updateTheme(
        transform: io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig.() -> io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig,
    ) {
        val updated = currentState.settings.themeConfig.transform()
        viewModelScope.launch {
            preferencesRepository.setThemeConfig(updated)
        }
    }

    private fun refreshCacheSize() {
        viewModelScope.launch {
            val bytes = withContext(dispatchers.io) {
                directorySize(appContext.cacheDir)
            }
            setState { copy(cacheSizeBytes = bytes) }
        }
    }

    private suspend fun clearCaches() = withContext(dispatchers.io) {
        runCatching {
            val loader = SingletonImageLoader.get(appContext)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        runCatching {
            appContext.cacheDir.listFiles()?.forEach { child ->
                if (child.name != "lib") {
                    child.deleteRecursively()
                }
            }
        }
    }

    private fun directorySize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) directorySize(child) else child.length()
        }
        return total
    }
}
