package io.github.wg2038.qinggallery.data.security

import android.os.SystemClock
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.usecase.AppLockPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Coordinates global App Lock state and background timeout tracking.
 */
class AppLockManager(
    private val securityStore: SecurityPreferencesStore,
    scope: CoroutineScope,
) {
    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _isLockStateReady = MutableStateFlow(false)
    val isLockStateReady: StateFlow<Boolean> = _isLockStateReady.asStateFlow()

    private val _privacySettings = MutableStateFlow(PrivacySettings())
    val privacySettings: StateFlow<PrivacySettings> = _privacySettings.asStateFlow()

    private val _pinAttemptState = MutableStateFlow(PinAttemptState())
    val pinAttemptState: StateFlow<PinAttemptState> = _pinAttemptState.asStateFlow()

    private var latestSettings = PrivacySettings()
    private var backgroundedAtElapsedMs: Long? = null
    private var initializedInitialLock = false

    init {
        scope.launch {
            securityStore.pinAttemptState.collect { state ->
                _pinAttemptState.value = state
            }
        }
        scope.launch {
            securityStore.privacySettings.collect { settings ->
                latestSettings = settings
                _privacySettings.value = settings
                if (!initializedInitialLock) {
                    initializedInitialLock = true
                    if (settings.appLockEnabled && settings.hasPin) {
                        _isAppLocked.value = true
                    }
                    _isLockStateReady.value = true
                }
                if (!settings.appLockEnabled || !settings.hasPin) {
                    _isAppLocked.value = false
                }
            }
        }
    }

    fun onAppBackgrounded() {
        backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
        if (latestSettings.appLockEnabled && latestSettings.hasPin &&
            latestSettings.appLockTimeout.millis == 0L
        ) {
            _isAppLocked.value = true
        }
    }

    fun onAppForegrounded(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val lock = AppLockPolicy.shouldLockOnResume(
            appLockEnabled = latestSettings.appLockEnabled,
            hasCredential = latestSettings.hasPin,
            currentlyLocked = _isAppLocked.value,
            backgroundedAtElapsedMs = backgroundedAtElapsedMs,
            resumedAtElapsedMs = nowElapsedMs,
            timeout = latestSettings.appLockTimeout,
        )
        if (lock) {
            _isAppLocked.value = true
        }
        backgroundedAtElapsedMs = null
    }

    suspend fun verifyAndUnlockApp(pin: String): PinVerificationResult {
        val result = securityStore.verifyPin(pin)
        if (result is PinVerificationResult.Success) _isAppLocked.value = false
        return result
    }

    fun unlockAppViaBiometric() {
        _isAppLocked.value = false
    }

    suspend fun currentSettingsSnapshot(): PrivacySettings = securityStore.privacySettings.first()
}
