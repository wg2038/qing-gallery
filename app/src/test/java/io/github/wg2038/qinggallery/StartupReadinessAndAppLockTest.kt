package io.github.wg2038.qinggallery

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.data.security.AppLockManager
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
}
