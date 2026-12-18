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
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setVideoDefaultMuted(muted: Boolean) {}
        override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
        override suspend fun setTrashRetentionDays(days: Int) {}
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
}
