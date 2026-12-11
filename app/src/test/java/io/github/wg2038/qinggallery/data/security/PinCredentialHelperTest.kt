package io.github.wg2038.qinggallery.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinCredentialHelperTest {

    @Test
    fun `validates strictly 4 digit pins and rejects short long or non-numeric`() {
        assertEquals(4, PinCredentialHelper.MIN_PIN_LENGTH)
        assertEquals(4, PinCredentialHelper.MAX_PIN_LENGTH)
        assertEquals(4, PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH)

        assertTrue(PinCredentialHelper.isValidPinFormat("1234"))
        assertTrue(PinCredentialHelper.isValidSetupPinFormat("0428"))

        assertFalse(PinCredentialHelper.isValidPinFormat("123"))
        assertFalse(PinCredentialHelper.isValidPinFormat("12345"))
        assertFalse(PinCredentialHelper.isValidPinFormat("123456"))
        assertFalse(PinCredentialHelper.isValidPinFormat("12a4"))
        assertFalse(PinCredentialHelper.isValidPinFormat(""))

        assertFalse(PinCredentialHelper.isValidSetupPinFormat("123"))
        assertFalse(PinCredentialHelper.isValidSetupPinFormat("12345"))
        assertFalse(PinCredentialHelper.isValidSetupPinFormat("123456"))
        assertFalse(PinCredentialHelper.isValidSetupPinFormat("12a4"))
    }

    @Test
    fun `hashes with unique random salts and verifies matching pin accurately`() {
        val first = PinCredentialHelper.hashPin("2580")
        val second = PinCredentialHelper.hashPin("2580")

        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.hashBase64, second.hashBase64)

        assertTrue(PinCredentialHelper.verifyPin("2580", first.saltBase64, first.hashBase64))
        assertTrue(PinCredentialHelper.verifyPin("2580", second.saltBase64, second.hashBase64))
        assertFalse(PinCredentialHelper.verifyPin("2581", first.saltBase64, first.hashBase64))
        assertFalse(PinCredentialHelper.verifyPin("123", first.saltBase64, first.hashBase64))
        assertFalse(PinCredentialHelper.verifyPin("25801", first.saltBase64, first.hashBase64))
    }
}
