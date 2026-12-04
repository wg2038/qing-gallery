package io.github.wg2038.qinggallery.data.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.securityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qing_security_prefs",
)

/**
 * Isolated security & credential preferences store. Never included in JSON config exports.
 */
class SecurityPreferencesStore(
    context: Context,
) {
    private val dataStore = context.applicationContext.securityDataStore

    val privacySettings: Flow<PrivacySettings> = dataStore.data.map { prefs ->
        val salt = prefs[KEY_PIN_SALT].orEmpty()
        val hash = prefs[KEY_PIN_HASH].orEmpty()
        val hasPin = salt.isNotBlank() && hash.isNotBlank()
        PrivacySettings(
            hasPin = hasPin,
            biometricEnabled = prefs[KEY_BIOMETRIC_ENABLED] ?: true,
            appLockEnabled = (prefs[KEY_APP_LOCK_ENABLED] ?: false) && hasPin,
            appLockTimeout = AppLockTimeout.fromStorage(prefs[KEY_APP_LOCK_TIMEOUT]),
            blockScreenshots = prefs[KEY_BLOCK_SCREENSHOTS] ?: false,
        )
    }

    suspend fun saveNewPin(pin: String): Boolean {
        if (!PinCredentialHelper.isValidPinFormat(pin)) return false
        val hashed = PinCredentialHelper.hashPin(pin)
        dataStore.edit { prefs ->
            prefs[KEY_PIN_SALT] = hashed.saltBase64
            prefs[KEY_PIN_HASH] = hashed.hashBase64
        }
        return true
    }

    suspend fun verifyPin(pin: String): Boolean {
        val prefs = dataStore.data.first()
        val salt = prefs[KEY_PIN_SALT].orEmpty()
        val hash = prefs[KEY_PIN_HASH].orEmpty()
        return PinCredentialHelper.verifyPin(pin, salt, hash)
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setAppLockTimeout(timeout: AppLockTimeout) {
        dataStore.edit { prefs -> prefs[KEY_APP_LOCK_TIMEOUT] = timeout.name }
    }

    suspend fun setBlockScreenshots(block: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_BLOCK_SCREENSHOTS] = block }
    }

    private companion object {
        val KEY_PIN_SALT = stringPreferencesKey("pin_salt")
        val KEY_PIN_HASH = stringPreferencesKey("pin_hash")
        val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val KEY_APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val KEY_APP_LOCK_TIMEOUT = stringPreferencesKey("app_lock_timeout")
        val KEY_BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
    }
}
