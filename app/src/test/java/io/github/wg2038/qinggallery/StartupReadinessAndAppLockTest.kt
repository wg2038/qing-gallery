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
    fun `gallery content never mounts before the lock state is ready even after the startup timeout`() {
        // The startup timeout may release the first frame (plain surface mask), but a timed-out
        // frame with an unread lock state must not compose the media graph.
        assertFalse(
            shouldMountGalleryContent(
                isThemeLoaded = true,
                isLockReady = false,
                timeoutReached = true,
            ),
        )
        assertFalse(
            shouldMountGalleryContent(
                isThemeLoaded = false,
                isLockReady = false,
                timeoutReached = true,
            ),
        )
        assertFalse(
            shouldMountGalleryContent(
                isThemeLoaded = true,
                isLockReady = false,
                timeoutReached = false,
            ),
        )
        assertFalse(
            shouldMountGalleryContent(
                isThemeLoaded = false,
                isLockReady = true,
                timeoutReached = true,
            ),
        )
        assertTrue(
            shouldMountGalleryContent(
                isThemeLoaded = true,
                isLockReady = true,
                timeoutReached = false,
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
                timeoutReached = false,
                isAppLocked = true,
                hasUnlockedSinceLaunch = false,
            ),
        )
        // Unlocked after cold start: mount NavGraph.
        assertTrue(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = true,
                timeoutReached = false,
                isAppLocked = false,
                hasUnlockedSinceLaunch = false,
            ),
        )
        // Re-locked after backgrounding: keep NavGraph mounted behind the opaque Activity mask.
        assertTrue(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = true,
                timeoutReached = false,
                isAppLocked = true,
                hasUnlockedSinceLaunch = true,
            ),
        )
        // Never mount before lock readiness even if timed out.
        assertFalse(
            shouldMountNavGraph(
                isThemeLoaded = true,
                isLockReady = false,
                timeoutReached = true,
                isAppLocked = false,
                hasUnlockedSinceLaunch = true,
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

            val container = QingAppContainer(
                context = context,
                dispatchers = dispatchers,
                preferencesRepositoryFactory = { failingPrefsRepo },
                securityStoreFactory = { failingSecurityStore },
            )
            advanceUntilIdle()

            assertTrue(container.isThemeConfigLoaded.value)
            assertTrue(container.appLockManager.isLockStateReady.value)
            assertFalse(container.appLockManager.isAppLocked.value)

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
}
