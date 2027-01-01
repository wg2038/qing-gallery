package io.github.wg2038.qinggallery.ui.settings

import android.app.Application
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsAuthLockoutTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun fakeMediaRepository(): MediaRepository =
        Proxy.newProxyInstance(
            MediaRepository::class.java.classLoader,
            arrayOf(MediaRepository::class.java),
        ) { _, method, _ -> throw UnsupportedOperationException(method.name) } as MediaRepository

    private fun fakePrefsRepo(): PreferencesRepository = object : PreferencesRepository {
        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
    }

    @Test
    fun `AuthVerified blocks sensitive action during active PIN lockout and succeeds when not locked out`() =
        runTest(testDispatcher) {
            val context: Application = ApplicationProvider.getApplicationContext()
            val storeFile = File(context.cacheDir, "settings_auth_${System.nanoTime()}.preferences_pb")
            try {
                val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { storeFile })
                val store = SecurityPreferencesStore(dataStore, hashDispatcher = testDispatcher)
                assertTrue(store.saveNewPin("1234"))
                store.setAppLockEnabled(true)

                val nowWall = System.currentTimeMillis()
                val nowElapsed = SystemClock.elapsedRealtime()
                repeat(5) {
                    store.verifyPin(pin = "9999", nowMillis = nowWall, nowElapsedMillis = nowElapsed)
                }

                val viewModel = SettingsViewModel(
                    appContext = context,
                    mediaRepository = fakeMediaRepository(),
                    preferencesRepository = fakePrefsRepo(),
                    securityStore = store,
                    dispatchers = testDispatchers(),
                )
                advanceUntilIdle()

                viewModel.onIntent(SettingsIntent.AppLockChanged(false))
                assertEquals(SettingsAuthAction.DisableAppLock, viewModel.uiState.value.pendingAuthAction)

                // Biometric AuthVerified must be rejected while PIN lockout is active.
                viewModel.onIntent(SettingsIntent.AuthVerified)
                advanceUntilIdle()
                assertEquals(SettingsAuthAction.DisableAppLock, viewModel.uiState.value.pendingAuthAction)
                assertTrue(store.privacySettings.first().appLockEnabled)

                // Once lockout is cleared (e.g. fresh PIN save), AuthVerified proceeds normally.
                assertTrue(store.saveNewPin("1234"))
                store.setAppLockEnabled(true)
                advanceUntilIdle()

                viewModel.onIntent(SettingsIntent.AuthVerified)
                advanceUntilIdle()
                assertNull(viewModel.uiState.value.pendingAuthAction)
                val updated = store.privacySettings.first { !it.appLockEnabled }
                assertFalse(updated.appLockEnabled)
                assertFalse(updated.hasPin)
            } finally {
                storeFile.delete()
            }
        }

    @Test
    fun `security storage write failures return safe results instead of throwing`() = runTest(testDispatcher) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val storeFile = File(context.cacheDir, "settings_write_fail_${System.nanoTime()}.preferences_pb")
        try {
            val backing = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { storeFile })
            val initialStore = SecurityPreferencesStore(backing, hashDispatcher = testDispatcher)
            assertTrue(initialStore.saveNewPin("1234"))

            var failWrites = false
            val failingDataStore = object : DataStore<Preferences> {
                override val data: Flow<Preferences> = backing.data
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                    if (failWrites) throw IOException("disk full")
                    return backing.updateData(transform)
                }
            }
            val store = SecurityPreferencesStore(failingDataStore, hashDispatcher = testDispatcher)
            failWrites = true

            assertFalse(store.saveNewPin("5678"))
            store.setAppLockEnabled(true)
            store.setAppLockTimeout(io.github.wg2038.qinggallery.domain.model.AppLockTimeout.IMMEDIATE)

            val wrong = store.verifyPin("9999")
            assertTrue(wrong is io.github.wg2038.qinggallery.domain.model.PinVerificationResult.WrongPin)
            val correct = store.verifyPin("1234")
            assertEquals(io.github.wg2038.qinggallery.domain.model.PinVerificationResult.Success, correct)
        } finally {
            storeFile.delete()
        }
    }

    @Test
    fun `AuthVerified blocks sensitive action when security storage has read failure`() =
        runTest(testDispatcher) {
            val context: Application = ApplicationProvider.getApplicationContext()
            val failingDataStore = object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flow {
                    throw IOException("storage error")
                }
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    throw IOException("storage error")
            }
            val store = SecurityPreferencesStore(failingDataStore, hashDispatcher = testDispatcher)
            val viewModel = SettingsViewModel(
                appContext = context,
                mediaRepository = fakeMediaRepository(),
                preferencesRepository = fakePrefsRepo(),
                securityStore = store,
                dispatchers = testDispatchers(),
                initialPrivacySettings = io.github.wg2038.qinggallery.domain.model.PrivacySettings(
                    hasPin = true,
                    appLockEnabled = true,
                ),
            )
            // Queue pendingAuthAction before the failing stream overwrites initialPrivacySettings.
            viewModel.onIntent(SettingsIntent.AppLockChanged(false))
            assertEquals(SettingsAuthAction.DisableAppLock, viewModel.uiState.value.pendingAuthAction)

            viewModel.onIntent(SettingsIntent.AuthVerified)
            advanceUntilIdle()

            assertTrue(store.hasStorageReadFailure.value)
            assertEquals(SettingsAuthAction.DisableAppLock, viewModel.uiState.value.pendingAuthAction)
        }

    @Test
    fun `BiometricChanged true requires PIN verification and ensures biometric key only after AuthVerified`() =
        runTest(testDispatcher) {
            val context: Application = ApplicationProvider.getApplicationContext()
            val storeFile = File(context.cacheDir, "settings_bio_enable_${System.nanoTime()}.preferences_pb")
            try {
                val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { storeFile })
                val store = SecurityPreferencesStore(dataStore, hashDispatcher = testDispatcher)
                assertTrue(store.saveNewPin("1234"))
                store.setAppLockEnabled(true)
                store.setBiometricEnabled(false)

                val nowWall = System.currentTimeMillis()
                val nowElapsed = SystemClock.elapsedRealtime()
                repeat(5) {
                    store.verifyPin(pin = "9999", nowMillis = nowWall, nowElapsedMillis = nowElapsed)
                }

                var ensureCalls = 0
                val viewModel = SettingsViewModel(
                    appContext = context,
                    mediaRepository = fakeMediaRepository(),
                    preferencesRepository = fakePrefsRepo(),
                    securityStore = store,
                    dispatchers = testDispatchers(),
                    ensureBiometricKeyAfterPinVerified = {
                        ensureCalls++
                    },
                )
                advanceUntilIdle()

                viewModel.onIntent(SettingsIntent.BiometricChanged(true))
                advanceUntilIdle()
                assertEquals(SettingsAuthAction.EnableBiometric, viewModel.uiState.value.pendingAuthAction)
                assertFalse(store.privacySettings.first().biometricEnabled)
                assertEquals(0, ensureCalls)

                // Blocked during active lockout.
                viewModel.onIntent(SettingsIntent.AuthVerified)
                advanceUntilIdle()
                assertEquals(SettingsAuthAction.EnableBiometric, viewModel.uiState.value.pendingAuthAction)
                assertFalse(store.privacySettings.first().biometricEnabled)
                assertEquals(0, ensureCalls)

                // Allowed once lockout is cleared.
                assertTrue(store.saveNewPin("1234"))
                store.setAppLockEnabled(true)
                store.setBiometricEnabled(false)
                advanceUntilIdle()

                viewModel.onIntent(SettingsIntent.AuthVerified)
                advanceUntilIdle()
                assertNull(viewModel.uiState.value.pendingAuthAction)
                assertTrue(store.privacySettings.first { it.biometricEnabled }.biometricEnabled)
                assertEquals(1, ensureCalls)
            } finally {
                storeFile.delete()
            }
        }

    @Test
    fun `verifySensitiveActionPin ensures biometric key only on success for ChangeLockTimeout`() =
        runTest(testDispatcher) {
            val context: Application = ApplicationProvider.getApplicationContext()
            val storeFile = File(context.cacheDir, "settings_timeout_pin_${System.nanoTime()}.preferences_pb")
            try {
                val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { storeFile })
                val store = SecurityPreferencesStore(dataStore, hashDispatcher = testDispatcher)
                assertTrue(store.saveNewPin("1234"))
                store.setAppLockEnabled(true)
                store.setBiometricEnabled(true)

                var ensureCalls = 0
                val viewModel = SettingsViewModel(
                    appContext = context,
                    mediaRepository = fakeMediaRepository(),
                    preferencesRepository = fakePrefsRepo(),
                    securityStore = store,
                    dispatchers = testDispatchers(),
                    ensureBiometricKeyAfterPinVerified = {
                        ensureCalls++
                    },
                )
                advanceUntilIdle()

                viewModel.onIntent(
                    SettingsIntent.AppLockTimeoutSelected(
                        io.github.wg2038.qinggallery.domain.model.AppLockTimeout.MINUTES_5,
                    ),
                )
                assertTrue(viewModel.uiState.value.pendingAuthAction is SettingsAuthAction.ChangeLockTimeout)

                val wrongResult = viewModel.verifySensitiveActionPin("9999")
                assertTrue(wrongResult is io.github.wg2038.qinggallery.domain.model.PinVerificationResult.WrongPin)
                assertEquals(0, ensureCalls)

                val okResult = viewModel.verifySensitiveActionPin("1234")
                assertTrue(okResult is io.github.wg2038.qinggallery.domain.model.PinVerificationResult.Success)
                assertEquals(1, ensureCalls)

                // DisableBiometric must not recreate the biometric key.
                viewModel.onIntent(SettingsIntent.BiometricChanged(false))
                val disableResult = viewModel.verifySensitiveActionPin("1234")
                assertTrue(disableResult is io.github.wg2038.qinggallery.domain.model.PinVerificationResult.Success)
                assertEquals(1, ensureCalls)
            } finally {
                storeFile.delete()
            }
        }

    @Test
    fun `SavePin ensures biometric key on initial setup when biometricEnabled is true`() =
        runTest(testDispatcher) {
            val context: Application = ApplicationProvider.getApplicationContext()
            val storeFile = File(context.cacheDir, "settings_save_pin_${System.nanoTime()}.preferences_pb")
            try {
                val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { storeFile })
                val store = SecurityPreferencesStore(dataStore, hashDispatcher = testDispatcher)

                var ensureCalls = 0
                val viewModel = SettingsViewModel(
                    appContext = context,
                    mediaRepository = fakeMediaRepository(),
                    preferencesRepository = fakePrefsRepo(),
                    securityStore = store,
                    dispatchers = testDispatchers(),
                    ensureBiometricKeyAfterPinVerified = {
                        ensureCalls++
                    },
                )
                advanceUntilIdle()

                viewModel.onIntent(SettingsIntent.AppLockChanged(true))
                viewModel.onIntent(SettingsIntent.SavePin("1234"))
                store.privacySettings.first { it.hasPin && it.appLockEnabled }
                advanceUntilIdle()
                assertEquals(1, ensureCalls)

                // Invalid PIN format must not trigger key generation.
                viewModel.onIntent(SettingsIntent.SavePin("12"))
                advanceUntilIdle()
                assertEquals(1, ensureCalls)

                // When biometric is disabled, saving a PIN must not generate a biometric key.
                store.disableAppLockAndClearPin()
                store.setBiometricEnabled(false)
                store.privacySettings.first { !it.hasPin && !it.biometricEnabled }
                viewModel.onIntent(SettingsIntent.SavePin("5678"))
                store.privacySettings.first { it.hasPin }
                advanceUntilIdle()
                assertEquals(1, ensureCalls)
            } finally {
                storeFile.delete()
            }
        }
}
