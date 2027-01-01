package io.github.wg2038.qinggallery.data.security

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.domain.usecase.PinAttemptPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

private const val SECURITY_STORE_TAG = "SecurityPreferencesStore"

private val KEY_STORAGE_CORRUPTED = booleanPreferencesKey("security_storage_corrupted")

internal fun securityPreferencesCorruptionHandler(): ReplaceFileCorruptionHandler<Preferences> =
    ReplaceFileCorruptionHandler { exception ->
        Log.e(SECURITY_STORE_TAG, "Security DataStore corrupted; marking fail-closed state", exception)
        preferencesOf(KEY_STORAGE_CORRUPTED to true)
    }

private val Context.securityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qing_security_prefs",
    corruptionHandler = securityPreferencesCorruptionHandler(),
)

/**
 * Isolated security & credential preferences store. Never included in JSON config exports.
 *
 * [verifyPin] is the single choke point for PIN checks (App Lock and the Locked Folder both use
 * it) so the brute-force throttle cannot be bypassed through a secondary entry point.
 */
class SecurityPreferencesStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val hashDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    constructor(
        context: Context,
        hashDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(
        dataStore = context.applicationContext.securityDataStore,
        hashDispatcher = hashDispatcher,
    )

    // Serializes every read-modify-write of the PIN credential and its failure
    // throttle: concurrent verifies/saves must not interleave and lose failure
    // counts (which would let parallel guesses bypass the lockout).
    private val pinMutex = Mutex()

    internal data class PrivacySettingsReadState(
        val settings: PrivacySettings,
        val storageReadFailed: Boolean,
    )

    private sealed interface ReadOutcome {
        data class Loaded(val prefs: Preferences, val corrupted: Boolean) : ReadOutcome
        data object IoFailure : ReadOutcome
    }

    private val _hasStorageReadFailure = MutableStateFlow(false)
    val hasStorageReadFailure: StateFlow<Boolean> = _hasStorageReadFailure.asStateFlow()

    private val rawOutcomes: Flow<ReadOutcome> = dataStore.data
        .map<Preferences, ReadOutcome> { prefs ->
            val corrupted = prefs[KEY_STORAGE_CORRUPTED] == true
            if (corrupted) {
                _hasStorageReadFailure.value = true
            }
            ReadOutcome.Loaded(prefs = prefs, corrupted = corrupted)
        }
        .catch { exception ->
            if (exception is IOException) {
                Log.e(SECURITY_STORE_TAG, "Failed to read security preferences", exception)
                _hasStorageReadFailure.value = true
                emit(ReadOutcome.IoFailure)
            } else {
                throw exception
            }
        }

    private val safeData: Flow<Preferences> = rawOutcomes.map { outcome ->
        when (outcome) {
            is ReadOutcome.Loaded -> outcome.prefs
            ReadOutcome.IoFailure -> emptyPreferences()
        }
    }

    private fun Preferences.toPrivacySettings(): PrivacySettings {
        val salt = this[KEY_PIN_SALT].orEmpty()
        val hash = this[KEY_PIN_HASH].orEmpty()
        val hasPin = salt.isNotBlank() && hash.isNotBlank()
        return PrivacySettings(
            hasPin = hasPin,
            biometricEnabled = this[KEY_BIOMETRIC_ENABLED] ?: true,
            appLockEnabled = (this[KEY_APP_LOCK_ENABLED] ?: false) && hasPin,
            appLockTimeout = AppLockTimeout.fromStorage(this[KEY_APP_LOCK_TIMEOUT]),
        )
    }

    internal val privacySettingsReadState: Flow<PrivacySettingsReadState> = rawOutcomes.map { outcome ->
        when (outcome) {
            is ReadOutcome.Loaded -> PrivacySettingsReadState(
                settings = outcome.prefs.toPrivacySettings(),
                storageReadFailed = outcome.corrupted,
            )
            ReadOutcome.IoFailure -> PrivacySettingsReadState(
                settings = PrivacySettings(),
                storageReadFailed = true,
            )
        }
    }

    val privacySettings: Flow<PrivacySettings> = privacySettingsReadState.map { it.settings }

    val pinAttemptState: Flow<PinAttemptState> = safeData
        .map { prefs -> prefs.toAttemptState() }
        .distinctUntilChanged()

    private fun Preferences.toAttemptState(): PinAttemptState = PinAttemptState(
        failedAttempts = this[KEY_PIN_FAILED_ATTEMPTS] ?: 0,
        lockoutUntilMillis = this[KEY_PIN_LOCKOUT_UNTIL] ?: 0L,
        lockoutUntilElapsedMillis = this[KEY_PIN_LOCKOUT_UNTIL_ELAPSED] ?: 0L,
        lockoutStartedElapsedMillis = this[KEY_PIN_LOCKOUT_STARTED_ELAPSED] ?: 0L,
        lockoutDurationMillis = this[KEY_PIN_LOCKOUT_DURATION] ?: 0L,
    )

    private suspend fun editSafely(
        block: suspend (MutablePreferences) -> Unit,
    ): Boolean = try {
        dataStore.edit { prefs -> block(prefs) }
        true
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Log.e(SECURITY_STORE_TAG, "Security preferences write failed", t)
        _hasStorageReadFailure.value = true
        false
    }

    private suspend fun persistAttemptState(state: PinAttemptState): Boolean = editSafely { editable ->
        editable[KEY_PIN_FAILED_ATTEMPTS] = state.failedAttempts
        editable[KEY_PIN_LOCKOUT_UNTIL] = state.lockoutUntilMillis
        editable[KEY_PIN_LOCKOUT_UNTIL_ELAPSED] = state.lockoutUntilElapsedMillis
        editable[KEY_PIN_LOCKOUT_STARTED_ELAPSED] = state.lockoutStartedElapsedMillis
        editable[KEY_PIN_LOCKOUT_DURATION] = state.lockoutDurationMillis
    }

    suspend fun saveNewPin(pin: String): Boolean = pinMutex.withLock {
        if (!PinCredentialHelper.isValidSetupPinFormat(pin)) return@withLock false
        // PBKDF2 at 100k iterations is CPU work callers (usually the main
        // thread) should never pay for inline.
        val hashed = try {
            withContext(hashDispatcher) { PinCredentialHelper.hashPin(pin) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(SECURITY_STORE_TAG, "Failed to derive PIN credential", t)
            _hasStorageReadFailure.value = true
            return@withLock false
        }
        val saved = editSafely { prefs ->
            prefs.remove(KEY_STORAGE_CORRUPTED)
            prefs[KEY_PIN_SALT] = hashed.saltBase64
            prefs[KEY_PIN_HASH] = hashed.hashBase64
            // A freshly chosen PIN starts with a clean throttle slate.
            prefs[KEY_PIN_FAILED_ATTEMPTS] = 0
            prefs[KEY_PIN_LOCKOUT_UNTIL] = 0L
            prefs[KEY_PIN_LOCKOUT_UNTIL_ELAPSED] = 0L
            prefs[KEY_PIN_LOCKOUT_STARTED_ELAPSED] = 0L
            prefs[KEY_PIN_LOCKOUT_DURATION] = 0L
        }
        if (saved) {
            _hasStorageReadFailure.value = false
        }
        saved
    }

    /**
     * If the persisted lockout belongs to a previous boot, re-anchors it to the
     * current boot's monotonic clock and persists the updated deadlines so the
     * UI countdown and subsequent [verifyPin] calls share one cooldown instead
     * of restarting the full lockout a second time when the user submits a PIN
     * after waiting out the countdown.
     */
    suspend fun reanchorLockoutIfFromPreviousBoot(
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): PinAttemptState = pinMutex.withLock {
        val attemptState = safeData.first().toAttemptState()
        if (PinAttemptPolicy.isFromPreviousBoot(attemptState, nowElapsedMillis)) {
            val reanchored = PinAttemptPolicy.reanchorAfterReboot(
                state = attemptState,
                nowMillis = nowMillis,
                nowElapsedMillis = nowElapsedMillis,
            )
            persistAttemptState(reanchored)
            return@withLock reanchored
        }
        val cleaned = PinAttemptPolicy.clearExpiredLockout(
            state = attemptState,
            nowMillis = nowMillis,
            nowElapsedMillis = nowElapsedMillis,
        )
        if (cleaned != attemptState) {
            persistAttemptState(cleaned)
        }
        cleaned
    }

    /**
     * Clears persisted lockout metadata once the cooldown has already elapsed within the
     * current boot so a subsequent reboot cannot resurrect an expired lockout.
     */
    suspend fun clearExpiredLockout(
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): PinAttemptState = pinMutex.withLock {
        val attemptState = safeData.first().toAttemptState()
        val cleaned = PinAttemptPolicy.clearExpiredLockout(
            state = attemptState,
            nowMillis = nowMillis,
            nowElapsedMillis = nowElapsedMillis,
        )
        if (cleaned != attemptState) {
            persistAttemptState(cleaned)
        }
        cleaned
    }

    /**
     * Resets persisted PIN failure counters and lockout timestamps (e.g. after biometric unlock),
     * refusing to clear state while an active brute-force lockout is still in effect.
     */
    suspend fun resetPinAttempts(
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): Boolean = pinMutex.withLock {
        val attemptState = safeData.first().toAttemptState()
        if (PinAttemptPolicy.isFromPreviousBoot(attemptState, nowElapsedMillis) &&
            PinAttemptPolicy.hasLockoutMetadata(attemptState)
        ) {
            return@withLock false
        }
        val remaining = PinAttemptPolicy.remainingLockoutMillis(
            state = attemptState,
            nowMillis = nowMillis,
            nowElapsedMillis = nowElapsedMillis,
        )
        if (remaining > 0L) {
            return@withLock false
        }
        if (attemptState != PinAttemptState()) {
            return@withLock persistAttemptState(PinAttemptPolicy.reset())
        }
        true
    }

    /**
     * Verifies [pin] against the stored credential while enforcing the failure throttle.
     */
    suspend fun verifyPin(
        pin: String,
        nowMillis: Long = System.currentTimeMillis(),
        nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
    ): PinVerificationResult = pinMutex.withLock {
        try {
            val prefs = safeData.first()
            val salt = prefs[KEY_PIN_SALT].orEmpty()
            val hash = prefs[KEY_PIN_HASH].orEmpty()
            var attemptState = prefs.toAttemptState()

            // The monotonic clock restarted with a reboot: the stored elapsed
            // deadline belongs to the previous boot, so restart the cooldown from
            // now instead of trusting wall time that may have been moved while off.
            if (PinAttemptPolicy.isFromPreviousBoot(attemptState, nowElapsedMillis)) {
                attemptState = PinAttemptPolicy.reanchorAfterReboot(
                    state = attemptState,
                    nowMillis = nowMillis,
                    nowElapsedMillis = nowElapsedMillis,
                )
                persistAttemptState(attemptState)
            }

            val remainingLockout = PinAttemptPolicy.remainingLockoutMillis(
                state = attemptState,
                nowMillis = nowMillis,
                nowElapsedMillis = nowElapsedMillis,
            )
            if (remainingLockout > 0L) {
                return@withLock PinVerificationResult.LockedOut(retryAfterMillis = remainingLockout)
            }

            val pinMatches = withContext(hashDispatcher) {
                PinCredentialHelper.verifyPin(pin, salt, hash)
            }
            if (pinMatches) {
                if (attemptState != PinAttemptState()) {
                    persistAttemptState(PinAttemptState())
                }
                return@withLock PinVerificationResult.Success
            }

            val nextState = PinAttemptPolicy.registerFailure(
                state = attemptState,
                nowMillis = nowMillis,
                nowElapsedMillis = nowElapsedMillis,
            )
            persistAttemptState(nextState)
            val nextLockout = PinAttemptPolicy.remainingLockoutMillis(
                state = nextState,
                nowMillis = nowMillis,
                nowElapsedMillis = nowElapsedMillis,
            )
            if (nextLockout > 0L) {
                PinVerificationResult.LockedOut(retryAfterMillis = nextLockout)
            } else {
                PinVerificationResult.WrongPin(
                    remainingAttemptsBeforeDelay = PinAttemptPolicy.attemptsBeforeDelay(nextState),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(SECURITY_STORE_TAG, "PIN verification failed due to security storage error", t)
            _hasStorageReadFailure.value = true
            PinVerificationResult.WrongPin(remainingAttemptsBeforeDelay = 0)
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        editSafely { prefs -> prefs[KEY_BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        pinMutex.withLock {
            editSafely { prefs -> prefs[KEY_APP_LOCK_ENABLED] = enabled }
        }
    }

    /**
     * Atomically disables App Lock and wipes the stored PIN credential + throttle metadata
     * in a single DataStore transaction so a process death or rapid toggle cannot leave
     * an orphaned PIN behind.
     */
    suspend fun disableAppLockAndClearPin() {
        pinMutex.withLock {
            val cleared = editSafely { prefs ->
                prefs.remove(KEY_STORAGE_CORRUPTED)
                prefs[KEY_APP_LOCK_ENABLED] = false
                prefs.clearPinKeys()
            }
            if (cleared) {
                _hasStorageReadFailure.value = false
            }
        }
    }

    private fun MutablePreferences.clearPinKeys() {
        remove(KEY_PIN_SALT)
        remove(KEY_PIN_HASH)
        remove(KEY_PIN_FAILED_ATTEMPTS)
        remove(KEY_PIN_LOCKOUT_UNTIL)
        remove(KEY_PIN_LOCKOUT_UNTIL_ELAPSED)
        remove(KEY_PIN_LOCKOUT_STARTED_ELAPSED)
        remove(KEY_PIN_LOCKOUT_DURATION)
    }

    suspend fun setAppLockTimeout(timeout: AppLockTimeout) {
        editSafely { prefs -> prefs[KEY_APP_LOCK_TIMEOUT] = timeout.name }
    }

    private companion object {
        val KEY_PIN_SALT = stringPreferencesKey("pin_salt")
        val KEY_PIN_HASH = stringPreferencesKey("pin_hash")
        val KEY_PIN_FAILED_ATTEMPTS = intPreferencesKey("pin_failed_attempts")
        val KEY_PIN_LOCKOUT_UNTIL = longPreferencesKey("pin_lockout_until_millis")
        val KEY_PIN_LOCKOUT_UNTIL_ELAPSED = longPreferencesKey("pin_lockout_until_elapsed_millis")
        val KEY_PIN_LOCKOUT_STARTED_ELAPSED = longPreferencesKey("pin_lockout_started_elapsed_millis")
        val KEY_PIN_LOCKOUT_DURATION = longPreferencesKey("pin_lockout_duration_millis")
        val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val KEY_APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val KEY_APP_LOCK_TIMEOUT = stringPreferencesKey("app_lock_timeout")
    }
}
