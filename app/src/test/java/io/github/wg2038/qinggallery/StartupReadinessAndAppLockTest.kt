package io.github.wg2038.qinggallery

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.AppLockManager
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StartupReadinessAndAppLockTest {

    @Test
    fun `shouldAllowFirstDraw gates on theme and lock readiness unless timed out`() {
        assertFalse(shouldAllowFirstDraw(isThemeLoaded = false, isLockReady = false, timeoutReached = false))
        assertFalse(shouldAllowFirstDraw(isThemeLoaded = true, isLockReady = false, timeoutReached = false))
        assertFalse(shouldAllowFirstDraw(isThemeLoaded = false, isLockReady = true, timeoutReached = false))
        assertTrue(shouldAllowFirstDraw(isThemeLoaded = true, isLockReady = true, timeoutReached = false))
        assertTrue(shouldAllowFirstDraw(isThemeLoaded = false, isLockReady = false, timeoutReached = true))
    }

    @Test
    fun `gallery content only mounts when theme, lock and moments cache are ready`() {
        assertFalse(shouldMountGalleryContent(isThemeLoaded = true, isLockReady = false))
        assertFalse(shouldMountGalleryContent(isThemeLoaded = false, isLockReady = false))
        assertFalse(shouldMountGalleryContent(isThemeLoaded = false, isLockReady = true))
        assertFalse(
            shouldMountGalleryContent(
                isThemeLoaded = true,
                isLockReady = true,
                isMomentsSnapshotReady = false,
            ),
        )
        assertTrue(shouldMountGalleryContent(isThemeLoaded = true, isLockReady = true))
        assertTrue(
            shouldMountGalleryContent(
                isThemeLoaded = true,
                isLockReady = true,
                isMomentsSnapshotReady = true,
            ),
        )
    }

    @Test
    fun `activity window security and recents screenshot fail closed until lock state is ready`() {
        // Before readiness, FLAG_SECURE stays enabled and Recents screenshots stay disabled.
        assertTrue(shouldSecureActivityWindow(isLockReady = false, isAppLocked = false))
        assertTrue(shouldSecureActivityWindow(isLockReady = false, isAppLocked = true))
        assertFalse(shouldEnableRecentsScreenshot(isLockReady = false, appLockEnabled = false))
        assertFalse(shouldEnableRecentsScreenshot(isLockReady = false, appLockEnabled = true))

        // Once ready and locked, FLAG_SECURE remains on and Recents stays disabled.
        assertTrue(shouldSecureActivityWindow(isLockReady = true, isAppLocked = true))
        assertFalse(shouldEnableRecentsScreenshot(isLockReady = true, appLockEnabled = true))

        // Once ready and unlocked, FLAG_SECURE clears; Recents only enables when App Lock is off.
        assertFalse(shouldSecureActivityWindow(isLockReady = true, isAppLocked = false))
        assertTrue(shouldEnableRecentsScreenshot(isLockReady = true, appLockEnabled = false))
    }

    @Test
    fun `nav graph defers on locked cold start and stays mounted on background relock`() {
        // Cold start while locked: do not mount NavGraph until unlocked once.
        assertFalse(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = true,
                isAppLocked = true,
                hasUnlockedSinceLaunch = false,
            ),
        )
        // Unlocked after cold start: mount NavGraph.
        assertTrue(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = true,
                isAppLocked = false,
                hasUnlockedSinceLaunch = false,
            ),
        )
        // Re-locked after backgrounding: keep NavGraph mounted behind the opaque Activity mask.
        assertTrue(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = true,
                isAppLocked = true,
                hasUnlockedSinceLaunch = true,
            ),
        )
        // Never mount before lock readiness.
        assertFalse(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = false,
                isAppLocked = false,
                hasUnlockedSinceLaunch = true,
            ),
        )
        // Never mount before the persisted Moments projection finishes restoring.
        assertFalse(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = true,
                isAppLocked = false,
                hasUnlockedSinceLaunch = true,
                isMomentsSnapshotReady = false,
            ),
        )
    }

    @Test
    fun `appLockManager marks ready and locks atomically when pin and lock are enabled`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val store = SecurityPreferencesStore(context)
        assertTrue(store.saveNewPin("1234"))
        store.setAppLockEnabled(true)

        val manager = AppLockManager(store, backgroundScope)
        val ready = manager.isLockStateReady.first { it }

        assertTrue(ready)
        assertTrue(manager.isAppLocked.value)
        assertTrue(manager.privacySettings.value.appLockEnabled)
        assertTrue(manager.privacySettings.value.hasPin)
    }

    @Test
    fun `appLockManager marks ready and remains unlocked when lock is disabled`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val store = SecurityPreferencesStore(context)
        store.setAppLockEnabled(false)
        val manager = AppLockManager(store, backgroundScope)

        val ready = manager.isLockStateReady.first { it }

        assertTrue(ready)
        assertFalse(manager.isAppLocked.value)
        assertEquals(false, manager.privacySettings.value.appLockEnabled)
    }

    @Test
    fun `appLockManager reanchors previous-boot lockout on startup readiness`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val store = SecurityPreferencesStore(context)
        assertTrue(store.saveNewPin("1234"))
        store.setAppLockEnabled(true)

        // Simulate a lockout recorded at an uptime far higher than current Robolectric elapsedRealtime.
        repeat(5) {
            store.verifyPin(
                pin = "9999",
                nowMillis = 1_000_000L,
                nowElapsedMillis = 36_000_000L,
            )
        }
        val beforeInit = store.pinAttemptState.first()
        assertEquals(36_000_000L, beforeInit.lockoutStartedElapsedMillis)

        val manager = AppLockManager(store, backgroundScope)
        assertTrue(manager.isLockStateReady.first { it })
        assertTrue(manager.isAppLocked.value)

        val afterInit = store.pinAttemptState.first()
        assertTrue(afterInit.lockoutStartedElapsedMillis < 36_000_000L)
        assertEquals(
            afterInit.lockoutStartedElapsedMillis + afterInit.lockoutDurationMillis,
            afterInit.lockoutUntilElapsedMillis,
        )
    }

    @Test
    fun `appLockManager and appContainer mark startup readiness on unexpected flow failures`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = testDispatcher
            override val default: CoroutineDispatcher = testDispatcher
            override val main: CoroutineDispatcher = testDispatcher
        }
        Dispatchers.setMain(testDispatcher)
        try {
            val failingDataStore = object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flow {
                    throw IllegalStateException("unexpected datastore stream failure")
                }
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    throw IllegalStateException("unexpected datastore write failure")
            }
            val failingSecurityStore = SecurityPreferencesStore(failingDataStore)
            val failingPrefsRepo = object : PreferencesRepository {
                override val settings: Flow<UserGallerySettings> = flow {
                    throw IllegalStateException("unexpected settings stream failure")
                }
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

            val container = QingAppContainer(
                context = context,
                dispatchers = dispatchers,
                preferencesRepositoryFactory = { failingPrefsRepo },
                securityStoreFactory = { failingSecurityStore },
            )
            advanceUntilIdle()

            assertTrue(container.isThemeConfigLoaded.value)
            assertTrue(container.appLockManager.isLockStateReady.value)
            assertTrue(container.appLockManager.isAppLocked.value)
            assertTrue(container.appLockManager.hasStorageReadFailure.value)
            assertFalse(container.appLockManager.unlockAppViaBiometric())

            // CancellationException must not be swallowed into readiness state.
            val cancellingDataStore = object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flow {
                    throw CancellationException("scope cancelled")
                }
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    throw CancellationException("scope cancelled")
            }
            val cancellingScope = CoroutineScope(SupervisorJob() + testDispatcher)
            val cancellingManager = AppLockManager(
                securityStore = SecurityPreferencesStore(cancellingDataStore),
                scope = cancellingScope,
            )
            advanceUntilIdle()
            assertFalse(cancellingManager.isLockStateReady.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `disableAppLockAndClearPin atomically disables lock and wipes pin credential`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val store = SecurityPreferencesStore(context)
        assertTrue(store.saveNewPin("4826"))
        store.setAppLockEnabled(true)

        val enabledSettings = store.privacySettings.first()
        assertTrue(enabledSettings.appLockEnabled)
        assertTrue(enabledSettings.hasPin)

        store.disableAppLockAndClearPin()

        val disabledSettings = store.privacySettings.first()
        assertFalse(disabledSettings.appLockEnabled)
        assertFalse(disabledSettings.hasPin)

        // Turning lock back on without setting a new PIN must keep appLockEnabled false.
        store.setAppLockEnabled(true)
        val reenabledWithoutPin = store.privacySettings.first()
        assertFalse(reenabledWithoutPin.appLockEnabled)
        assertFalse(reenabledWithoutPin.hasPin)
    }

    @Test
    fun `appLockManager fails closed on IOException and corrupted security DataStore`() = runTest {
        val ioFailingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                throw java.io.IOException("disk read error")
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw java.io.IOException("disk write error")
        }
        val ioStore = SecurityPreferencesStore(ioFailingDataStore)
        val ioManager = AppLockManager(ioStore, backgroundScope)
        assertTrue(ioManager.isLockStateReady.first { it })
        assertTrue(ioManager.isAppLocked.value)
        assertTrue(ioManager.hasStorageReadFailure.value)
        assertTrue(ioStore.hasStorageReadFailure.value)
        assertFalse(ioManager.unlockAppViaBiometric())
        assertTrue(ioManager.isAppLocked.value)

        val context: Application = ApplicationProvider.getApplicationContext()
        val corruptFile = java.io.File(context.cacheDir, "corrupt_lock_${System.nanoTime()}.preferences_pb")
        try {
            corruptFile.writeBytes(byteArrayOf(0xFF.toByte(), 0x00, 0xAB.toByte(), 0xCD.toByte()))
            val corruptDataStore = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                corruptionHandler = io.github.wg2038.qinggallery.data.security.securityPreferencesCorruptionHandler(),
                produceFile = { corruptFile },
            )
            val corruptStore = SecurityPreferencesStore(corruptDataStore)
            val corruptManager = AppLockManager(corruptStore, backgroundScope)
            assertTrue(corruptManager.isLockStateReady.first { it })
            assertTrue(corruptManager.isAppLocked.value)
            assertTrue(corruptManager.hasStorageReadFailure.value)
        } finally {
            corruptFile.delete()
        }
    }

    @Test
    fun `biometric requires BIOMETRIC_STRONG and cannot bypass active PIN lockout`() = runTest {
        assertEquals(
            androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG,
            io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper.ALLOWED_AUTHENTICATORS,
        )

        val context: Application = ApplicationProvider.getApplicationContext()
        val store = SecurityPreferencesStore(context)
        assertTrue(store.saveNewPin("1234"))
        store.setAppLockEnabled(true)

        val manager = AppLockManager(store, backgroundScope)
        assertTrue(manager.isLockStateReady.first { it })
        assertTrue(manager.isAppLocked.value)

        val nowWall = 2_000_000L
        val nowElapsed = 50_000L
        repeat(5) {
            store.verifyPin(pin = "9999", nowMillis = nowWall, nowElapsedMillis = nowElapsed)
        }
        // Wait for AppLockManager to observe the updated lockout attempt state.
        store.pinAttemptState.first { it.failedAttempts >= 5 }
        advanceUntilIdle()

        // During lockout, biometric unlock is rejected and failure count is preserved.
        assertFalse(
            manager.unlockAppViaBiometric(
                nowMillis = nowWall + 1_000L,
                nowElapsedMillis = nowElapsed + 1_000L,
            ),
        )
        assertTrue(manager.isAppLocked.value)
        assertEquals(5, store.pinAttemptState.first().failedAttempts)

        // Direct store reset also refuses during active lockout.
        assertFalse(
            store.resetPinAttempts(
                nowMillis = nowWall + 1_000L,
                nowElapsedMillis = nowElapsed + 1_000L,
            ),
        )
        assertEquals(5, store.pinAttemptState.first().failedAttempts)
    }

    @Test
    fun `appLockManager syncs persisted PIN lockout before marking lock state ready`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val storeFile = java.io.File(context.cacheDir, "lockout_ready_${System.nanoTime()}.preferences_pb")
        try {
            val dataStore = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                produceFile = { storeFile },
            )
            val store = SecurityPreferencesStore(dataStore)
            assertTrue(store.saveNewPin("1234"))
            store.setAppLockEnabled(true)

            val nowWall = System.currentTimeMillis()
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            repeat(5) {
                store.verifyPin(pin = "9999", nowMillis = nowWall, nowElapsedMillis = nowElapsed)
            }

            val manager = AppLockManager(store, backgroundScope)
            // Do NOT wait for secondary collectors; readiness itself must already have latestAttemptState.
            assertTrue(manager.isLockStateReady.first { it })
            assertTrue(manager.isAppLocked.value)
            assertTrue(manager.isPinLockedOut(nowMillis = nowWall + 500L, nowElapsedMillis = nowElapsed + 500L))
            assertFalse(
                manager.unlockAppViaBiometric(
                    nowMillis = nowWall + 500L,
                    nowElapsedMillis = nowElapsed + 500L,
                ),
            )
            assertTrue(manager.isAppLocked.value)
        } finally {
            storeFile.delete()
        }
    }

    @Test
    fun `appLockManager rejects biometric unlock before lock state is ready`() = runTest {
        val neverEmittingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                kotlinx.coroutines.awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw UnsupportedOperationException()
        }
        val manager = AppLockManager(SecurityPreferencesStore(neverEmittingDataStore), backgroundScope)
        assertFalse(manager.isLockStateReady.value)
        assertFalse(manager.unlockAppViaBiometric())
    }
}
