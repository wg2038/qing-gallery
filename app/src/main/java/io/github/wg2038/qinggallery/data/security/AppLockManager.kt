package io.github.wg2038.qinggallery.data.security

import android.os.SystemClock
import android.util.Log
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.usecase.AppLockPolicy
import io.github.wg2038.qinggallery.domain.usecase.PinAttemptPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Coordinates global App Lock state and background timeout tracking.
 */
class AppLockManager(
    private val securityStore: SecurityPreferencesStore,
    private val scope: CoroutineScope,
) {
    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _isLockStateReady = MutableStateFlow(false)
    val isLockStateReady: StateFlow<Boolean> = _isLockStateReady.asStateFlow()

    private val _privacySettings = MutableStateFlow(PrivacySettings())
    val privacySettings: StateFlow<PrivacySettings> = _privacySettings.asStateFlow()

    private val _hasStorageReadFailure = MutableStateFlow(false)
    val hasStorageReadFailure: StateFlow<Boolean> = _hasStorageReadFailure.asStateFlow()

    private var latestSettings = PrivacySettings()
    @Volatile
    private var latestAttemptState = PinAttemptState()
    private var backgroundedAtElapsedMs: Long? = null
    private var initializedInitialLock = false

    init {
        scope.launch {
            combine(
                securityStore.privacySettingsReadState,
                securityStore.pinAttemptState,
            ) { readState, attemptState ->
                readState to attemptState
            }
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    Log.e(TAG, "Failed to observe privacy settings", throwable)
                    _hasStorageReadFailure.value = true
                    _isAppLocked.value = true
                    if (!initializedInitialLock) {
                        initializedInitialLock = true
                        _isLockStateReady.value = true
                    }
                }
                .collect { (readState, attemptState) ->
                    val settings = readState.settings
                    val storageFailed = readState.storageReadFailed
                    latestSettings = settings
                    _privacySettings.value = settings
                    _hasStorageReadFailure.value = storageFailed
                    if (!initializedInitialLock) {
                        initializedInitialLock = true
                        val syncedAttemptState = if (!storageFailed) {
                            try {
                                securityStore.reanchorLockoutIfFromPreviousBoot()
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                Log.e(TAG, "Failed to reanchor lockout on startup", t)
                                attemptState
                            }
                        } else {
                            attemptState
                        }
                        latestAttemptState = syncedAttemptState
                        // Fail-closed: storage read errors or corruption keep the app locked.
                        if (storageFailed || (settings.appLockEnabled && settings.hasPin)) {
                            _isAppLocked.value = true
                        }
                        _isLockStateReady.value = true
                    } else {
                        latestAttemptState = attemptState
                    }
                    if (storageFailed) {
                        _isAppLocked.value = true
                    } else if (!settings.appLockEnabled || !settings.hasPin) {
                        _isAppLocked.value = false
                    }
                }
        }
        scope.launch {
            _isLockStateReady.first { it }
            securityStore.pinAttemptState
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    Log.e(TAG, "Failed to observe PIN attempt state", throwable)
                }
                .collectLatest { attemptState ->
                    latestAttemptState = attemptState
                    if (!PinAttemptPolicy.hasLockoutMetadata(attemptState)) return@collectLatest
                    val nowWall = System.currentTimeMillis()
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (PinAttemptPolicy.isFromPreviousBoot(attemptState, nowElapsed)) {
                        return@collectLatest
                    }
                    val remaining = PinAttemptPolicy.remainingLockoutMillis(
                        state = attemptState,
                        nowMillis = nowWall,
                        nowElapsedMillis = nowElapsed,
                    )
                    if (remaining > 0L) {
                        delay(remaining)
                    }
                    try {
                        securityStore.clearExpiredLockout()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.e(TAG, "Failed to clear expired PIN lockout", t)
                    }
                }
        }
    }

    fun onAppBackgrounded() {
        backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
        if (_hasStorageReadFailure.value ||
            (latestSettings.appLockEnabled && latestSettings.hasPin &&
                latestSettings.appLockTimeout.millis == 0L)
        ) {
            _isAppLocked.value = true
        }
    }

    fun onAppForegrounded(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        if (_hasStorageReadFailure.value) {
            _isAppLocked.value = true
            backgroundedAtElapsedMs = null
            return
        }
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

    fun isPinLockedOut(
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): Boolean {
        val state = latestAttemptState
        if (PinAttemptPolicy.isFromPreviousBoot(state, nowElapsedMillis) &&
            PinAttemptPolicy.hasLockoutMetadata(state)
        ) {
            return true
        }
        return PinAttemptPolicy.remainingLockoutMillis(
            state = state,
            nowMillis = nowMillis,
            nowElapsedMillis = nowElapsedMillis,
        ) > 0L
    }

    suspend fun verifyAndUnlockApp(pin: String): PinVerificationResult {
        if (_hasStorageReadFailure.value) {
            return PinVerificationResult.WrongPin(remainingAttemptsBeforeDelay = 0)
        }
        val result = securityStore.verifyPin(pin)
        if (result is PinVerificationResult.Success) _isAppLocked.value = false
        return result
    }

    fun unlockAppViaBiometric(
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): Boolean {
        if (!_isLockStateReady.value ||
            _hasStorageReadFailure.value ||
            securityStore.hasStorageReadFailure.value
        ) {
            return false
        }
        if (isPinLockedOut(nowMillis = nowMillis, nowElapsedMillis = nowElapsedMillis)) {
            return false
        }
        _isAppLocked.value = false
        scope.launch {
            securityStore.resetPinAttempts(
                nowMillis = nowMillis,
                nowElapsedMillis = nowElapsedMillis,
            )
        }
        return true
    }

    private companion object {
        const val TAG = "AppLockManager"
    }
}
