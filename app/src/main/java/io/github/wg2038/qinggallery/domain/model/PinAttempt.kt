package io.github.wg2038.qinggallery.domain.model

/**
 * Persisted brute-force throttle state for the 4-digit privacy PIN.
 *
 * The PIN space is tiny, so successive wrong entries must become progressively more expensive
 * to try. The cooldown deadline is tracked on both clocks: [lockoutUntilElapsedMillis] is the
 * authoritative monotonic deadline (immune to wall-clock changes within a boot), while
 * [lockoutUntilMillis] keeps the cooldown meaningful across process restarts and serves as the
 * fallback for states persisted before the monotonic deadline existed. A zero elapsed deadline
 * marks such a legacy state.
 */
data class PinAttemptState(
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L,
    val lockoutUntilElapsedMillis: Long = 0L,
    val lockoutStartedElapsedMillis: Long = 0L,
    val lockoutDurationMillis: Long = 0L,
)

/**
 * Outcome of a PIN verification attempt.
 */
sealed interface PinVerificationResult {
    data object Success : PinVerificationResult

    data class WrongPin(
        val remainingAttemptsBeforeDelay: Int,
    ) : PinVerificationResult

    data class LockedOut(
        val retryAfterMillis: Long,
    ) : PinVerificationResult
}
