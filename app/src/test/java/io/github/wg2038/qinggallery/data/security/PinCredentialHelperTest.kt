package io.github.wg2038.qinggallery.data.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinCredentialHelperTest {

    @Test
    fun `validates 4 to 6 digit pins and rejects short long or non-numeric`() {
        assertTrue(PinCredentialHelper.isValidPinFormat("1234"))
        assertTrue(PinCredentialHelper.isValidPinFormat("12345"))
        assertTrue(PinCredentialHelper.isValidPinFormat("123456"))

        assertFalse(PinCredentialHelper.isValidPinFormat("123"))
        assertFalse(PinCredentialHelper.isValidPinFormat("1234567"))
        assertFalse(PinCredentialHelper.isValidPinFormat("12a4"))
        assertFalse(PinCredentialHelper.isValidPinFormat(""))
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
    }
}
