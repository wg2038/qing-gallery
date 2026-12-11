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
     *
     * Clock domains are never mixed: without a monotonic reading the wall
     * deadline alone governs, and after a reboot (detected by
     * [isFromPreviousBoot]) the full original duration is returned instead of
     * letting wall time spent powered off shorten the cooldown.
     */
    fun remainingLockoutMillis(
        state: PinAttemptState,
        nowMillis: Long,
        nowElapsedMillis: Long? = null,
    ): Long {
        val wallRemaining = (state.lockoutUntilMillis - nowMillis).coerceAtLeast(0L)
        if (nowElapsedMillis == null) return wallRemaining
        if (state.lockoutUntilElapsedMillis <= 0L) return wallRemaining
        if (isFromPreviousBoot(state, nowElapsedMillis)) {
            return state.lockoutDurationMillis.coerceAtLeast(0L)
        }
        return (state.lockoutUntilElapsedMillis - nowElapsedMillis).coerceAtLeast(0L)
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

    /**
     * True when any lockout deadline or duration field is still persisted.
     */
    fun hasLockoutMetadata(state: PinAttemptState): Boolean =
        state.lockoutUntilMillis > 0L ||
            state.lockoutUntilElapsedMillis > 0L ||
            state.lockoutStartedElapsedMillis > 0L ||
            state.lockoutDurationMillis > 0L

    /**
     * Clears expired lockout metadata while preserving [PinAttemptState.failedAttempts],
     * so a cooldown that already elapsed within the current boot cannot be resurrected
     * as an active previous-boot lockout after a later reboot.
     */
    fun clearExpiredLockout(
        state: PinAttemptState,
        nowMillis: Long,
        nowElapsedMillis: Long? = null,
    ): PinAttemptState {
        if (!hasLockoutMetadata(state)) return state
        if (remainingLockoutMillis(state, nowMillis, nowElapsedMillis) > 0L) return state
        return state.copy(
            lockoutUntilMillis = 0L,
            lockoutUntilElapsedMillis = 0L,
            lockoutStartedElapsedMillis = 0L,
            lockoutDurationMillis = 0L,
        )
    }

    fun registerFailure(
        state: PinAttemptState,
        nowMillis: Long,
        nowElapsedMillis: Long? = null,
    ): PinAttemptState {
        val attempts = state.failedAttempts + 1
        val lockout = lockoutMillisFor(attempts)
        return if (lockout > 0L) {
            PinAttemptState(
                failedAttempts = attempts,
                lockoutUntilMillis = nowMillis + lockout,
                // Without a monotonic reading the elapsed fields stay zero
                // (legacy wall-only state) instead of storing wall-clock epoch
                // millis in the monotonic domain.
                lockoutUntilElapsedMillis = nowElapsedMillis?.plus(lockout) ?: 0L,
                lockoutStartedElapsedMillis = nowElapsedMillis ?: 0L,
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
