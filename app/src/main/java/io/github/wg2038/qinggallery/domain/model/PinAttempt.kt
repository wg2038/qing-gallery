package io.github.wg2038.qinggallery.domain.model

/**
 * Persisted brute-force throttle state for the 4-digit privacy PIN.
 *
 * The PIN space is tiny, so successive wrong entries must become progressively more expensive
 * to try. [lockoutUntilMillis] uses wall-clock time so the cooldown survives process restarts.
 */
data class PinAttemptState(
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L,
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
