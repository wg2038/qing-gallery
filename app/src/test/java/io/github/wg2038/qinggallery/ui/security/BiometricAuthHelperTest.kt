package io.github.wg2038.qinggallery.ui.security

import android.app.Application
import android.security.keystore.KeyPermanentlyInvalidatedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.KeyStoreSpi
import java.security.cert.Certificate
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BiometricAuthHelperTest {

    private fun newAesKey(): SecretKey = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()

    private fun newEncryptCipher(key: SecretKey): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }

    private fun fakeKeyStore(
        initialKey: SecretKey? = null,
        throwOnDelete: Boolean = false,
    ): InMemoryKeyStoreHolder {
        val entries = mutableMapOf<String, SecretKey>()
        if (initialKey != null) {
            entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS] = initialKey
        }
        var deleteCount = 0
        val spi = object : KeyStoreSpi() {
            override fun engineGetKey(alias: String?, password: CharArray?): Key? = entries[alias]
            override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null
            override fun engineGetCertificate(alias: String?): Certificate? = null
            override fun engineGetCreationDate(alias: String?): Date? = null
            override fun engineSetKeyEntry(alias: String?, key: Key?, password: CharArray?, chain: Array<Certificate>?) {
                if (alias != null && key is SecretKey) {
                    entries[alias] = key
                }
            }
            override fun engineSetKeyEntry(alias: String?, key: ByteArray?, chain: Array<Certificate>?) {}
            override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) {}
            override fun engineDeleteEntry(alias: String?) {
                deleteCount++
                if (throwOnDelete) {
                    throw KeyStoreException("Simulated delete failure")
                }
                entries.remove(alias)
            }
            override fun engineAliases(): Enumeration<String> = Collections.enumeration(entries.keys)
            override fun engineContainsAlias(alias: String?): Boolean = entries.containsKey(alias)
            override fun engineSize(): Int = entries.size
            override fun engineIsKeyEntry(alias: String?): Boolean = entries.containsKey(alias)
            override fun engineIsCertificateEntry(alias: String?): Boolean = false
            override fun engineGetCertificateAlias(cert: Certificate?): String? = null
            override fun engineStore(stream: OutputStream?, password: CharArray?) {}
            override fun engineLoad(stream: InputStream?, password: CharArray?) {}
        }
        val keyStore = object : KeyStore(spi, null, "FakeAndroidKeyStore") {}
        keyStore.load(null)
        return InMemoryKeyStoreHolder(
            keyStore = keyStore,
            entries = entries,
            deleteCountProvider = { deleteCount },
        )
    }

    private class InMemoryKeyStoreHolder(
        val keyStore: KeyStore,
        val entries: MutableMap<String, SecretKey>,
        private val deleteCountProvider: () -> Int,
    ) {
        val deleteCount: Int get() = deleteCountProvider()
        val hasBiometricKey: Boolean
            get() = entries.containsKey(BiometricAuthHelper.BIOMETRIC_KEY_ALIAS)
    }

    @Test
    fun `initEncryptCipher returns null and does not create key when alias is missing`() {
        val holder = fakeKeyStore(initialKey = null)

        val cipher = BiometricAuthHelper.initEncryptCipher(
            keyStore = holder.keyStore,
            cipherInitializer = ::newEncryptCipher,
        )

        assertNull(cipher)
        assertFalse(holder.hasBiometricKey)
        assertEquals(0, holder.deleteCount)
    }

    @Test
    fun `initEncryptCipher returns cipher and preserves valid existing key`() {
        val existingKey = newAesKey()
        val holder = fakeKeyStore(initialKey = existingKey)

        val cipher = BiometricAuthHelper.initEncryptCipher(
            keyStore = holder.keyStore,
            cipherInitializer = ::newEncryptCipher,
        )

        assertNotNull(cipher)
        assertTrue(holder.hasBiometricKey)
        assertSame(existingKey, holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS])
        assertEquals(0, holder.deleteCount)
    }

    @Test
    fun `initEncryptCipher deletes invalidated key, returns null, and never auto-recreates`() {
        val invalidatedKey = newAesKey()
        val holder = fakeKeyStore(initialKey = invalidatedKey)
        var initializerCalls = 0

        val firstAttempt = BiometricAuthHelper.initEncryptCipher(
            keyStore = holder.keyStore,
            cipherInitializer = {
                initializerCalls++
                throw KeyPermanentlyInvalidatedException("Biometric enrollment changed")
            },
        )

        assertNull(firstAttempt)
        assertEquals(1, initializerCalls)
        assertEquals(1, holder.deleteCount)
        assertFalse(holder.hasBiometricKey)

        // Subsequent attempts without explicit PIN-verified recreation must continue returning null.
        val secondAttempt = BiometricAuthHelper.initEncryptCipher(
            keyStore = holder.keyStore,
            cipherInitializer = {
                initializerCalls++
                newEncryptCipher(it)
            },
        )

        assertNull(secondAttempt)
        assertEquals(1, initializerCalls)
        assertFalse(holder.hasBiometricKey)
    }

    @Test
    fun `initEncryptCipher still returns null if deleting invalidated key throws`() {
        val holder = fakeKeyStore(initialKey = newAesKey(), throwOnDelete = true)

        val cipher = BiometricAuthHelper.initEncryptCipher(
            keyStore = holder.keyStore,
            cipherInitializer = {
                throw KeyPermanentlyInvalidatedException("Biometric enrollment changed")
            },
        )

        assertNull(cipher)
        assertEquals(1, holder.deleteCount)
    }

    @Test
    fun `ensureBiometricKeyAfterPinVerified keeps valid existing key without regenerating`() {
        val existingKey = newAesKey()
        val holder = fakeKeyStore(initialKey = existingKey)
        var generatorCalls = 0

        val ensured = BiometricAuthHelper.ensureBiometricKeyAfterPinVerifiedInternal(
            keyStoreProvider = { holder.keyStore },
            cipherInitializer = ::newEncryptCipher,
            keyGenerator = {
                generatorCalls++
                newAesKey().also { holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS] = it }
            },
        )

        assertTrue(ensured)
        assertEquals(0, generatorCalls)
        assertEquals(0, holder.deleteCount)
        assertSame(existingKey, holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS])
    }

    @Test
    fun `ensureBiometricKeyAfterPinVerified recreates key when missing after invalidation`() {
        val holder = fakeKeyStore(initialKey = null)
        val newKey = newAesKey()
        var generatorCalls = 0

        val ensured = BiometricAuthHelper.ensureBiometricKeyAfterPinVerifiedInternal(
            keyStoreProvider = { holder.keyStore },
            cipherInitializer = ::newEncryptCipher,
            keyGenerator = {
                generatorCalls++
                newKey.also { holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS] = it }
            },
        )

        assertTrue(ensured)
        assertEquals(1, generatorCalls)
        assertSame(newKey, holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS])
    }

    @Test
    fun `ensureBiometricKeyAfterPinVerified deletes and recreates invalidated key`() {
        val invalidatedKey = newAesKey()
        val freshKey = newAesKey()
        val holder = fakeKeyStore(initialKey = invalidatedKey)
        var generatorCalls = 0

        val ensured = BiometricAuthHelper.ensureBiometricKeyAfterPinVerifiedInternal(
            keyStoreProvider = { holder.keyStore },
            cipherInitializer = { key ->
                if (key === invalidatedKey) {
                    throw KeyPermanentlyInvalidatedException("Biometric enrollment changed")
                }
                newEncryptCipher(key)
            },
            keyGenerator = {
                generatorCalls++
                freshKey.also { holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS] = it }
            },
        )

        assertTrue(ensured)
        assertEquals(1, holder.deleteCount)
        assertEquals(1, generatorCalls)
        assertSame(freshKey, holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS])
    }

    @Test
    fun `ensureBiometricKeyAfterPinVerified does not delete or recreate key on non-invalidation error`() {
        val existingKey = newAesKey()
        val holder = fakeKeyStore(initialKey = existingKey)
        var generatorCalls = 0

        val ensured = BiometricAuthHelper.ensureBiometricKeyAfterPinVerifiedInternal(
            keyStoreProvider = { holder.keyStore },
            cipherInitializer = {
                throw IllegalStateException("Transient Keystore error")
            },
            keyGenerator = {
                generatorCalls++
                newAesKey()
            },
        )

        assertFalse(ensured)
        assertEquals(0, holder.deleteCount)
        assertEquals(0, generatorCalls)
        assertSame(existingKey, holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS])
    }

    @Test
    fun `recreateBiometricKey deletes existing entry and generates a new key`() {
        val oldKey = newAesKey()
        val freshKey = newAesKey()
        val holder = fakeKeyStore(initialKey = oldKey)
        var generatorCalls = 0

        val result = BiometricAuthHelper.recreateBiometricKeyInternal(
            keyStoreProvider = { holder.keyStore },
            keyGenerator = {
                generatorCalls++
                freshKey.also { holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS] = it }
            },
        )

        assertSame(freshKey, result)
        assertEquals(1, holder.deleteCount)
        assertEquals(1, generatorCalls)
        assertSame(freshKey, holder.entries[BiometricAuthHelper.BIOMETRIC_KEY_ALIAS])
    }
}
