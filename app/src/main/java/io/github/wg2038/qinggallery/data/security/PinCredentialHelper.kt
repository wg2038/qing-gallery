package io.github.wg2038.qinggallery.data.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted PBKDF2-HMAC-SHA256 PIN credential creator & constant-time verifier.
 * Never persists or compares plaintext PIN codes.
 */
object PinCredentialHelper {

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    const val MIN_PIN_LENGTH = 4

    /**
     * Longest PIN accepted by [verifyPin] / [isValidPinFormat] for legacy 5–6 digit credentials.
     * The UI always renders and captures exactly [REQUIRED_SETUP_PIN_LENGTH] digits.
     */
    const val MAX_PIN_LENGTH = 6
    const val REQUIRED_SETUP_PIN_LENGTH = 4

    data class HashedPin(
        val saltBase64: String,
        val hashBase64: String,
    )

    fun isValidPinFormat(pin: String): Boolean =
        pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it.isDigit() }

    /** Every PIN written by the current UI is exactly 4 digits. */
    fun isValidSetupPinFormat(pin: String): Boolean =
        pin.length == REQUIRED_SETUP_PIN_LENGTH && pin.all { it.isDigit() }

    fun hashPin(pin: String, saltBytes: ByteArray = randomSalt()): HashedPin {
        require(isValidPinFormat(pin)) { "PIN must be $MIN_PIN_LENGTH..$MAX_PIN_LENGTH digits" }
        val derived = deriveKey(pin, saltBytes)
        val encoder = Base64.getEncoder().withoutPadding()
        return HashedPin(
            saltBase64 = encoder.encodeToString(saltBytes),
            hashBase64 = encoder.encodeToString(derived),
        )
    }

    fun verifyPin(pin: String, storedSaltBase64: String, storedHashBase64: String): Boolean {
        if (!isValidPinFormat(pin) || storedSaltBase64.isBlank() || storedHashBase64.isBlank()) {
            return false
        }
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(storedSaltBase64) }.getOrNull() ?: return false
        val expectedHash = runCatching { decoder.decode(storedHashBase64) }.getOrNull() ?: return false
        val actualHash = deriveKey(pin, salt)
        return MessageDigest.isEqual(actualHash, expectedHash)
    }

    private fun deriveKey(pin: String, salt: ByteArray): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun randomSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
}
