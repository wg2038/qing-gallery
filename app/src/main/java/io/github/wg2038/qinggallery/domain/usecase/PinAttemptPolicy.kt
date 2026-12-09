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

    /**
     * Remaining cooldown. Within the boot that started the lockout the monotonic
     * deadline is authoritative, so moving the wall clock (forwards to skip the
     * wait, or backwards to stretch it) has no effect. States written before the
     * monotonic deadline existed (elapsed fields zero) fall back to wall time.
     * After a reboot the elapsed clock restarts near zero; that case is detected
     * by [isFromPreviousBoot] and normally re-anchored by the caller, with wall
     * time clamped to the original duration as the policy-level fallback.
     */
    fun remainingLockoutMillis(
        state: PinAttemptState,
        nowMillis: Long,
        nowElapsedMillis: Long? = null,
    ): Long {
        val wallRemaining = (state.lockoutUntilMillis - nowMillis).coerceAtLeast(0L)
        if (state.lockoutUntilElapsedMillis <= 0L) return wallRemaining
        val elapsedNow = nowElapsedMillis ?: nowMillis
        if (isFromPreviousBoot(state, elapsedNow)) {
            return wallRemaining.coerceAtMost(state.lockoutDurationMillis)
        }
        return (state.lockoutUntilElapsedMillis - elapsedNow).coerceAtLeast(0L)
    }

    /**
     * True when the monotonic clock has gone backwards past the lockout start,
     * which can only mean the device rebooted since the lockout began (the
     * elapsed clock never runs backwards within a boot).
     */
    fun isFromPreviousBoot(state: PinAttemptState, nowElapsedMillis: Long): Boolean =
        state.lockoutDurationMillis > 0L &&
            state.lockoutStartedElapsedMillis > 0L &&
            nowElapsedMillis < state.lockoutStartedElapsedMillis

    /**
     * Restarts the cooldown clock from the current boot, keeping the full
     * original duration on both clocks. Wall time spent powered off (or a wall
     * clock moved forwards while off) must not shorten the cooldown.
     */
    fun reanchorAfterReboot(
        state: PinAttemptState,
        nowMillis: Long,
        nowElapsedMillis: Long,
    ): PinAttemptState = state.copy(
        lockoutUntilMillis = nowMillis + state.lockoutDurationMillis,
        lockoutUntilElapsedMillis = nowElapsedMillis + state.lockoutDurationMillis,
        lockoutStartedElapsedMillis = nowElapsedMillis,
    )

    fun registerFailure(
        state: PinAttemptState,
        nowMillis: Long,
        nowElapsedMillis: Long? = null,
    ): PinAttemptState {
        val attempts = state.failedAttempts + 1
        val lockout = lockoutMillisFor(attempts)
        val elapsedNow = nowElapsedMillis ?: nowMillis
        return if (lockout > 0L) {
            PinAttemptState(
                failedAttempts = attempts,
                lockoutUntilMillis = nowMillis + lockout,
                lockoutUntilElapsedMillis = elapsedNow + lockout,
                lockoutStartedElapsedMillis = elapsedNow,
                lockoutDurationMillis = lockout,
            )
        } else {
            PinAttemptState(failedAttempts = attempts)
        }
    }

    /**
     * Attempts left before the next cooldown kicks in; `0` once a cooldown is active.
     */
    fun attemptsBeforeDelay(state: PinAttemptState): Int =
        (FREE_ATTEMPTS - state.failedAttempts).coerceAtLeast(0)

    fun reset(): PinAttemptState = PinAttemptState()
}
