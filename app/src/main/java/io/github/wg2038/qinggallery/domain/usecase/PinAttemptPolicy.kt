package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.PinAttemptState

/**
 * Pure throttle engine for wrong privacy-PIN entries.
 *
 * The first [FREE_ATTEMPTS] failures resolve immediately so ordinary typos stay painless, after
 * which each failure adds a cooldown that doubles until [MAX_LOCKOUT_MILLIS].
 */
object PinAttemptPolicy {

    const val FREE_ATTEMPTS = 5
    private const val BASE_LOCKOUT_MILLIS = 10_000L
    private const val MAX_LOCKOUT_MILLIS = 5L * 60_000L

    fun lockoutMillisFor(failedAttempts: Int): Long {
        if (failedAttempts < FREE_ATTEMPTS) return 0L
        val escalation = failedAttempts - FREE_ATTEMPTS
        var delay = BASE_LOCKOUT_MILLIS
        var remainingSteps = escalation
        while (remainingSteps > 0 && delay < MAX_LOCKOUT_MILLIS) {
            delay *= 2
            remainingSteps--
        }
        return delay.coerceAtMost(MAX_LOCKOUT_MILLIS)
    }

    fun remainingLockoutMillis(state: PinAttemptState, nowMillis: Long): Long =
        (state.lockoutUntilMillis - nowMillis).coerceAtLeast(0L)

    fun isLockedOut(state: PinAttemptState, nowMillis: Long): Boolean =
        remainingLockoutMillis(state, nowMillis) > 0L

    fun registerFailure(state: PinAttemptState, nowMillis: Long): PinAttemptState {
        val attempts = state.failedAttempts + 1
        val lockout = lockoutMillisFor(attempts)
        return PinAttemptState(
            failedAttempts = attempts,
            lockoutUntilMillis = if (lockout > 0L) nowMillis + lockout else 0L,
        )
    }

    /**
     * Attempts left before the next cooldown kicks in; `0` once a cooldown is active.
     */
    fun attemptsBeforeDelay(state: PinAttemptState): Int =
        (FREE_ATTEMPTS - state.failedAttempts).coerceAtLeast(0)

    fun reset(): PinAttemptState = PinAttemptState()
}
