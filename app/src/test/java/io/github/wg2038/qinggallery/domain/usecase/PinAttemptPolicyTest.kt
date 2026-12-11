package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinAttemptPolicyTest {

    @Test
    fun `stays frictionless below the free attempt budget`() {
        var state = PinAttemptState()
        repeat(PinAttemptPolicy.FREE_ATTEMPTS - 1) {
            state = PinAttemptPolicy.registerFailure(state, nowMillis = 1_000L)
            assertEquals(0L, state.lockoutUntilMillis)
            assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(state, 1_000L))
        }
        assertEquals(1, PinAttemptPolicy.attemptsBeforeDelay(state))
    }

    @Test
    fun `starts a cooldown on the free-attempt boundary`() {
        var state = PinAttemptState()
        repeat(PinAttemptPolicy.FREE_ATTEMPTS) {
            state = PinAttemptPolicy.registerFailure(state, nowMillis = 1_000L)
        }
        assertTrue(PinAttemptPolicy.remainingLockoutMillis(state, 1_000L) > 0L)
        assertEquals(10_000L, PinAttemptPolicy.remainingLockoutMillis(state, 1_000L))
        assertEquals(0, PinAttemptPolicy.attemptsBeforeDelay(state))
    }

    @Test
    fun `doubles the cooldown and caps it at five minutes`() {
        var state = PinAttemptState(failedAttempts = PinAttemptPolicy.FREE_ATTEMPTS)
        val delays = mutableListOf<Long>()
        repeat(8) {
            state = PinAttemptPolicy.registerFailure(state, nowMillis = 0L)
            delays.add(state.lockoutUntilMillis)
        }
        assertEquals(listOf(20_000L, 40_000L, 80_000L, 160_000L, 300_000L, 300_000L, 300_000L, 300_000L), delays)
    }

    @Test
    fun `lockout expires exactly at its deadline`() {
        val state = PinAttemptPolicy.registerFailure(
            PinAttemptState(failedAttempts = PinAttemptPolicy.FREE_ATTEMPTS - 1),
            nowMillis = 5_000L,
        )
        assertEquals(15_000L, state.lockoutUntilMillis)
        assertEquals(10_000L, PinAttemptPolicy.remainingLockoutMillis(state, 5_000L))
        assertEquals(1L, PinAttemptPolicy.remainingLockoutMillis(state, 14_999L))
        assertTrue(PinAttemptPolicy.remainingLockoutMillis(state, 14_999L) > 0L)
        assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(state, 15_000L))
        assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(state, 60_000L))
    }

    @Test
    fun `wall clock jumps cannot shorten or stretch a monotonic lockout`() {
        val state = PinAttemptPolicy.registerFailure(
            PinAttemptState(failedAttempts = PinAttemptPolicy.FREE_ATTEMPTS - 1),
            nowMillis = 1_000_000L,
            nowElapsedMillis = 500_000L,
        )
        assertEquals(
            10_000L,
            PinAttemptPolicy.remainingLockoutMillis(state, 1_000_000L, 500_000L),
        )
        // Wall clock moved a day forward: only one real second has passed.
        assertEquals(
            9_000L,
            PinAttemptPolicy.remainingLockoutMillis(state, 1_000_000L + 86_400_000L, 501_000L),
        )
        // Wall clock moved backwards: the monotonic deadline still expires on schedule.
        assertEquals(
            0L,
            PinAttemptPolicy.remainingLockoutMillis(state, 0L, 510_001L),
        )
    }

    @Test
    fun `reboot is detected from the elapsed clock and reanchor keeps the full duration`() {
        val state = PinAttemptPolicy.registerFailure(
            PinAttemptState(failedAttempts = PinAttemptPolicy.FREE_ATTEMPTS - 1),
            nowMillis = 100_000L,
            nowElapsedMillis = 50_000L,
        )
        assertTrue(PinAttemptPolicy.isFromPreviousBoot(state, 2_000L))
        assertFalse(PinAttemptPolicy.isFromPreviousBoot(state, 55_000L))
        // Policy-level fallback after a reboot: the full original duration is
        // returned, however far the wall clock jumped while powered off.
        assertEquals(
            10_000L,
            PinAttemptPolicy.remainingLockoutMillis(state, 103_000L, 2_000L),
        )
        assertEquals(
            10_000L,
            PinAttemptPolicy.remainingLockoutMillis(state, 100_000L + 86_400_000L, 2_000L),
        )

        // Even if the wall clock was moved while the device was off, reanchoring
        // restarts the whole cooldown on the new boot.
        val reanchored = PinAttemptPolicy.reanchorAfterReboot(
            state = state,
            nowMillis = 999_000_000L,
            nowElapsedMillis = 2_000L,
        )
        assertEquals(
            10_000L,
            PinAttemptPolicy.remainingLockoutMillis(reanchored, 999_000_000L, 2_000L),
        )
        assertEquals(
            0L,
            PinAttemptPolicy.remainingLockoutMillis(
                reanchored,
                999_000_000L + 86_400_000L,
                12_001L,
            ),
        )
    }

    @Test
    fun `missing monotonic reading never mixes wall time into elapsed fields`() {
        val state = PinAttemptPolicy.registerFailure(
            PinAttemptState(failedAttempts = PinAttemptPolicy.FREE_ATTEMPTS - 1),
            nowMillis = 1_000_000L,
            nowElapsedMillis = null,
        )
        assertEquals(1_010_000L, state.lockoutUntilMillis)
        assertEquals(0L, state.lockoutUntilElapsedMillis)
        assertEquals(0L, state.lockoutStartedElapsedMillis)
        assertEquals(10_000L, state.lockoutDurationMillis)

        // Without a monotonic reading only the wall deadline governs.
        assertEquals(10_000L, PinAttemptPolicy.remainingLockoutMillis(state, 1_000_000L))
        assertEquals(5_000L, PinAttemptPolicy.remainingLockoutMillis(state, 1_005_000L, null))
        assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(state, 1_010_000L, null))
    }

    @Test
    fun `legacy wall-only states still expire on wall time`() {
        val legacy = PinAttemptState(failedAttempts = 5, lockoutUntilMillis = 10_000L)
        assertEquals(6_000L, PinAttemptPolicy.remainingLockoutMillis(legacy, 4_000L, 123L))
        assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(legacy, 10_000L, 123L))
    }

    @Test
    fun `expired lockout cleared within same boot does not resurrect after reboot`() {
        val locked = PinAttemptPolicy.registerFailure(
            PinAttemptState(failedAttempts = PinAttemptPolicy.FREE_ATTEMPTS - 1),
            nowMillis = 1_000_000L,
            nowElapsedMillis = 500_000L,
        )
        // Still active: clearExpiredLockout must leave lockout metadata intact.
        val stillActive = PinAttemptPolicy.clearExpiredLockout(
            state = locked,
            nowMillis = 1_005_000L,
            nowElapsedMillis = 505_000L,
        )
        assertEquals(locked, stillActive)

        // After the 10s cooldown elapses in the same boot, lockout metadata clears while
        // preserving failedAttempts.
        val cleared = PinAttemptPolicy.clearExpiredLockout(
            state = locked,
            nowMillis = 1_010_001L,
            nowElapsedMillis = 510_001L,
        )
        assertEquals(PinAttemptPolicy.FREE_ATTEMPTS, cleared.failedAttempts)
        assertFalse(PinAttemptPolicy.hasLockoutMetadata(cleared))

        // Device subsequently reboots (elapsedRealtime resets to 2_000L): must NOT resurrect lockout.
        assertFalse(PinAttemptPolicy.isFromPreviousBoot(cleared, nowElapsedMillis = 2_000L))
        assertEquals(
            0L,
            PinAttemptPolicy.remainingLockoutMillis(
                state = cleared,
                nowMillis = 2_000_000L,
                nowElapsedMillis = 2_000L,
            ),
        )
    }

    @Test
    fun `reset clears the throttle`() {
        val state = PinAttemptState(failedAttempts = 9, lockoutUntilMillis = 999_999L)
        assertEquals(PinAttemptState(), PinAttemptPolicy.reset())
        assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(PinAttemptPolicy.reset(), 0L))
        assertTrue(PinAttemptPolicy.remainingLockoutMillis(state, 0L) > 0L)
    }
}
