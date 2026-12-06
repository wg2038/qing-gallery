package io.github.wg2038.qinggallery.data.security

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Clean-room chunked AES-256-GCM authenticated stream & random-access cipher (`QVG1`).
 *
 * File layout:
 * - [0..3]   4-byte magic `"QVG1"`
 * - [4..15]  12-byte base nonce
 * - [16..19] 4-byte chunk size in bytes (big-endian)
 * - [20..27] 8-byte plaintext total length (big-endian)
 * - [28..]   Sequence of AES-GCM encrypted chunks, each `(chunkPlainLen + 16)` bytes,
 *            with per-chunk IV derived from base nonce XOR chunkIndex and AAD `(magic + chunkIndex)`.
 */
object VaultChunkedCipher {

    private val MAGIC = byteArrayOf('Q'.code.toByte(), 'V'.code.toByte(), 'G'.code.toByte(), '1'.code.toByte())
    const val HEADER_SIZE = 28
    const val DEFAULT_CHUNK_SIZE = 64 * 1024
    private const val NONCE_SIZE = 12
    private const val TAG_BYTES = 16
    private const val TAG_BITS = 128

    data class VaultHeader(
        val baseNonce: ByteArray,
        val chunkSize: Int,
        val plaintextLength: Long,
    )

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        plaintextLengthHint: Long? = null,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
    ): Long {
        require(chunkSize in 1024..(1024 * 1024)) { "Invalid chunk size $chunkSize" }
        if (plaintextLengthHint != null) {
            require(plaintextLengthHint >= 0L) { "Negative plaintextLengthHint: $plaintextLengthHint" }
        } else if (output !is FileOutputStream) {
            throw IllegalArgumentException(
                "plaintextLengthHint is required for non-seekable OutputStream; use encryptStreamToFile instead",
            )
        }

        val baseNonce = ByteArray(NONCE_SIZE).also { SecureRandom().nextBytes(it) }
        val headerTotal = plaintextLengthHint ?: 0L
        output.write(encodeHeader(baseNonce, chunkSize, headerTotal))

        val totalWritten = streamEncryptedChunks(input, key, baseNonce, chunkSize) { encrypted ->
            output.write(encrypted)
        }

        if (plaintextLengthHint == null) {
            val fos = output as FileOutputStream
            fos.flush()
            val channel = fos.channel
            val endPos = channel.position()
            channel.position(0L)
            val patched = ByteBuffer.wrap(encodeHeader(baseNonce, chunkSize, totalWritten))
            while (patched.hasRemaining()) {
                channel.write(patched)
            }
            channel.position(endPos)
        } else if (totalWritten != plaintextLengthHint) {
            throw IllegalStateException(
                "Plaintext length mismatch: expected $plaintextLengthHint, actual $totalWritten",
            )
        }
        return totalWritten
    }

    /**
     * Streams [input] into [destFile] in [chunkSize]-byte AES-GCM chunks without reading the entire
     * payload into memory or trusting potentially stale length hints, then rewinds to offset 0 to
     * record the exact encrypted [totalWritten] byte count in the QVG1 header.
     */
    fun encryptStreamToFile(
        input: InputStream,
        destFile: File,
        key: SecretKey,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
    ): Long {
        require(chunkSize in 1024..(1024 * 1024)) { "Invalid chunk size $chunkSize" }
        val baseNonce = ByteArray(NONCE_SIZE).also { SecureRandom().nextBytes(it) }
        return try {
            var totalWritten = 0L
            RandomAccessFile(destFile, "rw").use { raf ->
                raf.setLength(0L)
                raf.seek(0L)
                raf.write(encodeHeader(baseNonce, chunkSize, 0L))
                totalWritten = streamEncryptedChunks(input, key, baseNonce, chunkSize) { encrypted ->
                    raf.write(encrypted)
                }
                raf.seek(0L)
                raf.write(encodeHeader(baseNonce, chunkSize, totalWritten))
            }
            totalWritten
        } catch (t: Throwable) {
            runCatching { destFile.delete() }
            throw t
        }
    }

    private inline fun streamEncryptedChunks(
        input: InputStream,
        key: SecretKey,
        baseNonce: ByteArray,
        chunkSize: Int,
        writeEncryptedChunk: (ByteArray) -> Unit,
    ): Long {
        val buffer = ByteArray(chunkSize)
        var totalWritten = 0L
        var chunkIndex = 0
        while (true) {
            val read = readFullChunk(input, buffer)
            if (read <= 0) break
            val encrypted = sealChunk(buffer, 0, read, key, baseNonce, chunkIndex)
            writeEncryptedChunk(encrypted)
            totalWritten += read
            chunkIndex++
        }
        return totalWritten
    }

    fun encryptBytes(plaintext: ByteArray, key: SecretKey): ByteArray {
        val out = ByteArrayOutputStream(plaintext.size + HEADER_SIZE + TAG_BYTES)
        encryptStream(
            input = plaintext.inputStream(),
            output = out,
            key = key,
            plaintextLengthHint = plaintext.size.toLong(),
        )
        return out.toByteArray()
    }

    fun decryptBytes(ciphertext: ByteArray, key: SecretKey): ByteArray {
        require(ciphertext.size >= HEADER_SIZE) { "Truncated vault payload" }
        val header = parseHeader(ciphertext, 0)
        val out = ByteArrayOutputStream(header.plaintextLength.toInt().coerceAtLeast(0))
        var encOffset = HEADER_SIZE
        var remaining = header.plaintextLength
        var chunkIndex = 0
        while (remaining > 0L) {
            val plainChunkLen = minOf(header.chunkSize.toLong(), remaining).toInt()
            val encChunkLen = plainChunkLen + TAG_BYTES
            require(encOffset + encChunkLen <= ciphertext.size) { "Corrupt vault chunk $chunkIndex" }
            val decrypted = openChunk(ciphertext, encOffset, encChunkLen, key, header.baseNonce, chunkIndex)
            out.write(decrypted)
            encOffset += encChunkLen
            remaining -= plainChunkLen
            chunkIndex++
        }
        return out.toByteArray()
    }

    fun readHeader(raf: RandomAccessFile): VaultHeader {
        raf.seek(0L)
        val headerBytes = ByteArray(HEADER_SIZE)
        raf.readFully(headerBytes)
        return parseHeader(headerBytes, 0)
    }

    /**
     * Random-access decrypted read at plaintext [position] into [destBuffer] for Media3 seekable playback.
     */
    fun readAt(
        raf: RandomAccessFile,
        header: VaultHeader,
        key: SecretKey,
        position: Long,
        destBuffer: ByteArray,
        destOffset: Int,
        length: Int,
    ): Int {
        if (length <= 0 || position >= header.plaintextLength) return -1
        val available = (header.plaintextLength - position).coerceAtMost(length.toLong()).toInt()
        if (available <= 0) return -1

        val chunkSize = header.chunkSize
        val encStride = chunkSize + TAG_BYTES
        var remaining = available
        var curPlainPos = position
        var outOffset = destOffset

        while (remaining > 0) {
            val chunkIndex = (curPlainPos / chunkSize).toInt()
            val offsetInChunk = (curPlainPos % chunkSize).toInt()
            val expectedPlainChunkLen = minOf(
                chunkSize.toLong(),
                header.plaintextLength - chunkIndex.toLong() * chunkSize.toLong(),
            ).toInt()
            val encChunkLen = expectedPlainChunkLen + TAG_BYTES
            val fileOffset = HEADER_SIZE.toLong() + chunkIndex.toLong() * encStride.toLong()

            val encBytes = ByteArray(encChunkLen)
            raf.seek(fileOffset)
            raf.readFully(encBytes)

            val plainChunk = openChunk(encBytes, 0, encChunkLen, key, header.baseNonce, chunkIndex)
            val toCopy = minOf(remaining, plainChunk.size - offsetInChunk)
            System.arraycopy(plainChunk, offsetInChunk, destBuffer, outOffset, toCopy)

            curPlainPos += toCopy
            outOffset += toCopy
            remaining -= toCopy
        }
        return available
    }

    private fun encodeHeader(
        baseNonce: ByteArray,
        chunkSize: Int,
        plaintextLength: Long,
    ): ByteArray = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.BIG_ENDIAN).apply {
        put(MAGIC)
        put(baseNonce)
        putInt(chunkSize)
        putLong(plaintextLength)
    }.array()

    internal fun parseHeader(bytes: ByteArray, offset: Int): VaultHeader {
        for (i in MAGIC.indices) {
            require(bytes[offset + i] == MAGIC[i]) { "Invalid vault header magic" }
        }
        val baseNonce = bytes.copyOfRange(offset + 4, offset + 16)
        val buf = ByteBuffer.wrap(bytes, offset + 16, 12).order(ByteOrder.BIG_ENDIAN)
        val chunkSize = buf.int
        val plaintextLength = buf.long
        require(chunkSize in 1024..(1024 * 1024)) { "Invalid chunk size $chunkSize" }
        require(plaintextLength >= 0L) { "Negative plaintext length" }
        return VaultHeader(baseNonce = baseNonce, chunkSize = chunkSize, plaintextLength = plaintextLength)
    }

    private fun sealChunk(
        plain: ByteArray,
        offset: Int,
        len: Int,
        key: SecretKey,
        baseNonce: ByteArray,
        chunkIndex: Int,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, deriveChunkNonce(baseNonce, chunkIndex)))
        cipher.updateAAD(buildChunkAad(chunkIndex))
        return cipher.doFinal(plain, offset, len)
    }

    private fun openChunk(
        enc: ByteArray,
        offset: Int,
        len: Int,
        key: SecretKey,
        baseNonce: ByteArray,
        chunkIndex: Int,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, deriveChunkNonce(baseNonce, chunkIndex)))
        cipher.updateAAD(buildChunkAad(chunkIndex))
        return cipher.doFinal(enc, offset, len)
    }

    private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
        val iv = baseNonce.copyOf()
        val idxBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(chunkIndex).array()
        for (i in 0 until 4) {
            iv[NONCE_SIZE - 4 + i] = (iv[NONCE_SIZE - 4 + i].toInt() xor idxBytes[i].toInt()).toByte()
        }
        return iv
    }

    private fun buildChunkAad(chunkIndex: Int): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC)
            .putInt(chunkIndex)
            .array()

    private fun readFullChunk(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }
}
