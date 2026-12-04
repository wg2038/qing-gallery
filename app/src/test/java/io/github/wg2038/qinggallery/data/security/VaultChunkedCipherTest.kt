package io.github.wg2038.qinggallery.data.security

import io.github.wg2038.qinggallery.data.vault.VaultManifestCodec
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class VaultChunkedCipherTest {

    private fun testKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `encryptBytes and decryptBytes round-trip and reject tampered ciphertext`() {
        val key = testKey()
        val plaintext = "Qing Gallery Encrypted Vault Test Payload — 中文与特殊字符".toByteArray(Charsets.UTF_8)

        val ciphertext = VaultChunkedCipher.encryptBytes(plaintext, key)
        val decrypted = VaultChunkedCipher.decryptBytes(ciphertext, key)
        assertArrayEquals(plaintext, decrypted)

        // Tamper a byte in the encrypted tag/body
        ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 0xFF).toByte()
        var failedWithAuthError = false
        try {
            VaultChunkedCipher.decryptBytes(ciphertext, key)
        } catch (_: AEADBadTagException) {
            failedWithAuthError = true
        }
        assertTrue(failedWithAuthError)
    }

    @Test
    fun `chunked stream encryption supports multi-chunk random-access readAt across boundaries`() {
        val key = testKey()
        val chunkSize = 4096
        val plain = ByteArray(chunkSize * 3 + 517) { idx -> ((idx * 31) and 0xFF).toByte() }
        val tempFile = File.createTempFile("qvault_test_", ".bin")
        try {
            FileOutputStream(tempFile).use { out ->
                VaultChunkedCipher.encryptStream(
                    input = plain.inputStream(),
                    output = out,
                    key = key,
                    plaintextLengthHint = plain.size.toLong(),
                    chunkSize = chunkSize,
                )
            }

            RandomAccessFile(tempFile, "r").use { raf ->
                val header = VaultChunkedCipher.readHeader(raf)
                assertEquals(plain.size.toLong(), header.plaintextLength)

                // Read spanning chunk 0 -> chunk 1 -> chunk 2 boundary
                val sliceStart = chunkSize - 123
                val sliceLen = chunkSize + 500
                val dest = ByteArray(sliceLen)
                val bytesRead = VaultChunkedCipher.readAt(
                    raf = raf,
                    header = header,
                    key = key,
                    position = sliceStart.toLong(),
                    destBuffer = dest,
                    destOffset = 0,
                    length = sliceLen,
                )
                assertEquals(sliceLen, bytesRead)
                assertArrayEquals(
                    plain.copyOfRange(sliceStart, sliceStart + sliceLen),
                    dest,
                )
            }
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `manifest codec round-trips encrypted vault item metadata`() {
        val key = testKey()
        val items = listOf(
            VaultMediaItem(
                id = "uuid-1",
                displayName = "SECRET.mp4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                sizeBytes = 10_000_000L,
                width = 1920,
                height = 1080,
                durationMillis = 15_400L,
                originalDateMillis = 1_700_000_000_000L,
                lockedAtMillis = 1_700_001_000_000L,
            ),
            VaultMediaItem(
                id = "uuid-2",
                displayName = "PRIVATE.jpg",
                mimeType = "image/jpeg",
                mediaType = MediaType.IMAGE,
                sizeBytes = 250_000L,
                width = 4000,
                height = 3000,
                durationMillis = 0L,
                originalDateMillis = 1_700_000_500_000L,
                lockedAtMillis = 1_700_002_000_000L,
            ),
        )

        val encrypted = VaultChunkedCipher.encryptBytes(VaultManifestCodec.encode(items), key)
        val decoded = VaultManifestCodec.decode(VaultChunkedCipher.decryptBytes(encrypted, key))

        assertEquals(2, decoded.size)
        // Sorted by lockedAtMillis DESC
        assertEquals("uuid-2", decoded[0].id)
        assertEquals("uuid-1", decoded[1].id)
        assertEquals(MediaType.VIDEO, decoded[1].mediaType)
    }
}
