package io.github.wg2038.qinggallery.ui.settings

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.data.worker.TrashCleanupWorker
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.PinAttemptPolicy
import io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SettingsViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val securityStore: SecurityPreferencesStore,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
    initialSettings: UserGallerySettings = UserGallerySettings(),
    initialPrivacySettings: PrivacySettings = PrivacySettings(),
    initialAppLanguage: QingAppLanguage = QingAppLanguage.fromConfiguration(appContext),
    private val ensureBiometricKeyAfterPinVerified: () -> Unit = {
        BiometricAuthHelper.ensureBiometricKeyAfterPinVerified(appContext)
    },
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(
    initialState = SettingsUiState(
        settings = initialSettings,
        privacySettings = initialPrivacySettings,
        appLanguage = initialAppLanguage,
    ),
) {

    /** Persisted PIN throttle state, shared with [PinVerifyDialog] so lockouts are never reset. */
    val pinAttemptState: Flow<PinAttemptState> = securityStore.pinAttemptState

    suspend fun verifySensitiveActionPin(pin: String): PinVerificationResult {
        val result = securityStore.verifyPin(pin)
        if (result is PinVerificationResult.Success) {
            val action = currentState.pendingAuthAction
            if (action is SettingsAuthAction.ChangeLockTimeout &&
                currentState.privacySettings.biometricEnabled
            ) {
                withContext(dispatchers.io) {
                    ensureBiometricKeyAfterPinVerified()
                }
            }
        }
        return result
    }

    suspend fun reanchorPinLockout(): PinAttemptState =
        securityStore.reanchorLockoutIfFromPreviousBoot()

    private var hiddenAlbumsJob: Job? = null
    private val themeWriteMutex = Mutex()
    private var lastPersistedThemeConfig: QingThemeConfig? = initialSettings.themeConfig
    private var pendingThemeConfig: QingThemeConfig? = null
    private var latestThemeRequestId: Long = 0L

    init {
        observeSettings()
        observePrivacySettings()
        resolveDeviceCapabilities()
    }

    /**
     * Locale and biometric lookups cross a Binder boundary, so they run off the first frame while
     * the screen composes from a cheap configuration-based guess.
     */
    private fun resolveDeviceCapabilities() {
        refreshAppLanguage()
        viewModelScope.launch {
            val canUseBiometric = withContext(dispatchers.io) {
                BiometricAuthHelper.canUseBiometric(appContext)
            }
            setState { copy(canUseBiometric = canUseBiometric) }
        }
    }

    /**
     * Re-reads the persisted per-app locale off the main thread. Language changes happen in place
     * (the activity handles `locale` config changes, so neither it nor this view model is
     * recreated), which means nothing else ever refreshes [SettingsUiState.appLanguage]: without
     * this, the selected segment and the click guard keep comparing against the stale value from
     * construction and the previously selected language can never be chosen again in-session.
     */
    private fun refreshAppLanguage() {
        viewModelScope.launch {
            val language = withContext(dispatchers.io) { QingAppLanguage.current(appContext) }
            if (language != currentState.appLanguage) {
                setState { copy(appLanguage = language) }
            }
        }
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
                    // While a theme write is in flight, an older persisted theme
                    // must not overwrite the optimistic one (rapid successive
                    // toggles would otherwise read a stale base and lose the
                    // first change). Only the theme field is held back: every
                    // other setting in the emission still applies immediately.
                    lastPersistedThemeConfig = settings.themeConfig
                    val pending = pendingThemeConfig
                    if (pending != null && settings.themeConfig == pending) {
                        pendingThemeConfig = null
                    }
                    val effectiveSettings = pendingThemeConfig?.let { pendingTheme ->
                        settings.copy(themeConfig = pendingTheme)
                    } ?: settings
                    setState { copy(settings = effectiveSettings) }
                }
        }
    }

    /**
     * Hidden folders are only needed once the sheet opens: subscribing at construction queried the
     * media provider while the settings route was still animating in.
     */
    private fun ensureHiddenAlbumsObserved() {
        if (hiddenAlbumsJob != null) return
        hiddenAlbumsJob = viewModelScope.launch {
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

            is SettingsIntent.LanguageChanged -> {
                setState { copy(appLanguage = intent.language) }
            }

            SettingsIntent.RefreshAppLanguage -> refreshAppLanguage()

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
                when {
                    intent.enabled && !currentState.privacySettings.hasPin -> {
                        setState { copy(showPinSetupDialog = true, pendingEnableAppLockAfterPin = true) }
                    }

                    !intent.enabled && currentState.privacySettings.hasPin -> {
                        // Disabling App Lock wipes the PIN credential: require re-authentication.
                        setState { copy(pendingAuthAction = SettingsAuthAction.DisableAppLock) }
                    }

                    else -> {
                        viewModelScope.launch {
                            if (intent.enabled) {
                                securityStore.setAppLockEnabled(true)
                            } else {
                                securityStore.disableAppLockAndClearPin()
                                setState { copy(pendingEnableAppLockAfterPin = false) }
                            }
                        }
                    }
                }
            }

            is SettingsIntent.BiometricChanged -> {
                when {
                    !intent.enabled && currentState.privacySettings.hasPin -> {
                        setState { copy(pendingAuthAction = SettingsAuthAction.DisableBiometric) }
                    }
                    intent.enabled && currentState.privacySettings.hasPin -> {
                        setState { copy(pendingAuthAction = SettingsAuthAction.EnableBiometric) }
                    }
                    else -> {
                        viewModelScope.launch { securityStore.setBiometricEnabled(intent.enabled) }
                    }
                }
            }

            is SettingsIntent.AppLockTimeoutSelected -> {
                if (currentState.privacySettings.appLockEnabled &&
                    intent.timeout != currentState.privacySettings.appLockTimeout
                ) {
                    setState {
                        copy(pendingAuthAction = SettingsAuthAction.ChangeLockTimeout(intent.timeout))
                    }
                } else {
                    viewModelScope.launch { securityStore.setAppLockTimeout(intent.timeout) }
                }
            }

            SettingsIntent.AuthVerified -> {
                val action = currentState.pendingAuthAction ?: return
                viewModelScope.launch {
                    if (!canProceedAfterAuth()) return@launch
                    if (currentState.pendingAuthAction != action) return@launch
                    setState { copy(pendingAuthAction = null) }
                    applyProtectedAction(action)
                }
            }

            SettingsIntent.DismissAuthPrompt -> {
                setState { copy(pendingAuthAction = null) }
            }

            SettingsIntent.ClosePinSetupDialog -> {
                setState { copy(showPinSetupDialog = false, pendingEnableAppLockAfterPin = false) }
            }

            is SettingsIntent.SavePin -> {
                val enableAppLock = currentState.pendingEnableAppLockAfterPin
                val biometricEnabled = currentState.privacySettings.biometricEnabled
                setState { copy(showPinSetupDialog = false, pendingEnableAppLockAfterPin = false) }
                viewModelScope.launch {
                    if (securityStore.saveNewPin(intent.pin)) {
                        if (enableAppLock) securityStore.setAppLockEnabled(true)
                        if (biometricEnabled) {
                            withContext(dispatchers.io) {
                                ensureBiometricKeyAfterPinVerified()
                            }
                        }
                    }
                }
            }

            is SettingsIntent.UnhideBucket -> {
                viewModelScope.launch { preferencesRepository.setBucketHidden(intent.bucketId, false) }
            }

            SettingsIntent.OpenHiddenSheet -> {
                ensureHiddenAlbumsObserved()
                setState { copy(showHiddenSheet = true) }
            }
            SettingsIntent.CloseHiddenSheet -> setState { copy(showHiddenSheet = false) }
        }
    }

    private suspend fun canProceedAfterAuth(
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): Boolean {
        if (securityStore.hasStorageReadFailure.value) return false
        val readState = try {
            securityStore.privacySettingsReadState.first()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return false
        }
        if (readState.storageReadFailed) return false
        val attemptState = try {
            securityStore.pinAttemptState.first()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return false
        }
        if (PinAttemptPolicy.isFromPreviousBoot(attemptState, nowElapsedMillis) &&
            PinAttemptPolicy.hasLockoutMetadata(attemptState)
        ) {
            return false
        }
        return PinAttemptPolicy.remainingLockoutMillis(
            state = attemptState,
            nowMillis = nowMillis,
            nowElapsedMillis = nowElapsedMillis,
        ) == 0L
    }

    private suspend fun applyProtectedAction(action: SettingsAuthAction) {
        when (action) {
            SettingsAuthAction.DisableAppLock -> {
                securityStore.disableAppLockAndClearPin()
                setState { copy(pendingEnableAppLockAfterPin = false) }
            }

            SettingsAuthAction.DisableBiometric -> {
                securityStore.setBiometricEnabled(false)
            }

            SettingsAuthAction.EnableBiometric -> {
                withContext(dispatchers.io) {
                    ensureBiometricKeyAfterPinVerified()
                }
                securityStore.setBiometricEnabled(true)
            }

            is SettingsAuthAction.ChangeLockTimeout -> {
                securityStore.setAppLockTimeout(action.timeout)
            }
        }
    }

    private fun updateTheme(
        transform: QingThemeConfig.() -> QingThemeConfig,
    ) {
        val updated = currentState.settings.themeConfig.transform()
        val requestId = ++latestThemeRequestId
        pendingThemeConfig = updated
        setState { copy(settings = settings.copy(themeConfig = updated)) }
        viewModelScope.launch {
            themeWriteMutex.withLock {
                if (requestId != latestThemeRequestId) return@withLock
                try {
                    preferencesRepository.setThemeConfig(updated)
                    if (latestThemeRequestId == requestId && lastPersistedThemeConfig == updated) {
                        pendingThemeConfig = null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (latestThemeRequestId == requestId) {
                        pendingThemeConfig = null
                        lastPersistedThemeConfig?.let { persisted ->
                            setState { copy(settings = settings.copy(themeConfig = persisted)) }
                        }
                    }
                }
            }
        }
    }
}
