package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import org.junit.Assert.assertEquals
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
    fun `reset clears the throttle`() {
        val state = PinAttemptState(failedAttempts = 9, lockoutUntilMillis = 999_999L)
        assertEquals(PinAttemptState(), PinAttemptPolicy.reset())
        assertEquals(0L, PinAttemptPolicy.remainingLockoutMillis(PinAttemptPolicy.reset(), 0L))
        assertTrue(PinAttemptPolicy.remainingLockoutMillis(state, 0L) > 0L)
    }
}
