package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AppLockTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {

    @Test
    fun `never locks if app lock disabled or credential missing`() {
        assertFalse(
            AppLockPolicy.shouldLockOnResume(
                appLockEnabled = false,
                hasCredential = true,
                currentlyLocked = false,
                backgroundedAtElapsedMs = 1_000L,
                resumedAtElapsedMs = 999_999L,
                timeout = AppLockTimeout.IMMEDIATE,
            ),
        )
        assertFalse(
            AppLockPolicy.shouldLockOnResume(
                appLockEnabled = true,
                hasCredential = false,
                currentlyLocked = false,
                backgroundedAtElapsedMs = 1_000L,
                resumedAtElapsedMs = 999_999L,
                timeout = AppLockTimeout.IMMEDIATE,
            ),
        )
    }

    @Test
    fun `enforces configured background timeout thresholds accurately`() {
        assertTrue(
            AppLockPolicy.shouldLockOnResume(
                appLockEnabled = true,
                hasCredential = true,
                currentlyLocked = false,
                backgroundedAtElapsedMs = 10_000L,
                resumedAtElapsedMs = 10_001L,
                timeout = AppLockTimeout.IMMEDIATE,
            ),
        )
        assertFalse(
            AppLockPolicy.shouldLockOnResume(
                appLockEnabled = true,
                hasCredential = true,
                currentlyLocked = false,
                backgroundedAtElapsedMs = 10_000L,
                resumedAtElapsedMs = 25_000L,
                timeout = AppLockTimeout.SECONDS_20,
            ),
        )
        assertTrue(
            AppLockPolicy.shouldLockOnResume(
                appLockEnabled = true,
                hasCredential = true,
                currentlyLocked = false,
                backgroundedAtElapsedMs = 10_000L,
                resumedAtElapsedMs = 30_000L,
                timeout = AppLockTimeout.SECONDS_20,
            ),
        )
    }
}
