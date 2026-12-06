package io.github.wg2038.qinggallery.data.vault

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.security.VaultChunkedCipher
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import java.io.IOException
import java.io.RandomAccessFile
import javax.crypto.SecretKey

/**
 * Seekable Media3 [DataSource] decrypting `.qvault` video chunks directly in memory
 * so locked videos play smoothly in ExoPlayer without ever leaving plaintext files on disk.
 */
@OptIn(UnstableApi::class)
class VaultVideoDataSource(
    private val vaultRepository: LockedVaultRepository,
    private val keyProvider: KeystoreVaultKeyProvider,
) : BaseDataSource(/* isNetwork = */ false) {

    private var currentUri: Uri? = null
    private var raf: RandomAccessFile? = null
    private var header: VaultChunkedCipher.VaultHeader? = null
    private var key: SecretKey? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val uri = dataSpec.uri
        val vaultId = uri.lastPathSegment
            ?: throw IOException("Missing vaultId in $uri")
        val blobFile = vaultRepository.getEncryptedBlobFile(vaultId)
        if (!blobFile.exists()) {
            throw IOException("Encrypted vault file missing for $vaultId")
        }

        val secretKey = keyProvider.getOrCreateVaultKey()
        val openedRaf = RandomAccessFile(blobFile, "r")
        try {
            val vaultHeader = VaultChunkedCipher.readHeader(openedRaf)

            if (dataSpec.position < 0L || dataSpec.position > vaultHeader.plaintextLength) {
                throw IOException(
                    "Seek position ${dataSpec.position} out of bounds [0, ${vaultHeader.plaintextLength}]",
                )
            }
            if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length < 0L) {
                throw IOException("Invalid negative DataSpec length: ${dataSpec.length}")
            }

            val remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, vaultHeader.plaintextLength - dataSpec.position)
            } else {
                vaultHeader.plaintextLength - dataSpec.position
            }

            currentUri = uri
            raf = openedRaf
            header = vaultHeader
            key = secretKey
            readPosition = dataSpec.position
            bytesRemaining = remaining
            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (t: Throwable) {
            currentUri = null
            raf = null
            header = null
            key = null
            opened = false
            runCatching { openedRaf.close() }.onFailure { t.addSuppressed(it) }
            throw if (t is IOException) t else IOException("Failed to open encrypted vault media", t)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val activeRaf = raf ?: return C.RESULT_END_OF_INPUT
        val activeHeader = header ?: return C.RESULT_END_OF_INPUT
        val activeKey = key ?: return C.RESULT_END_OF_INPUT

        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = VaultChunkedCipher.readAt(
            raf = activeRaf,
            header = activeHeader,
            key = activeKey,
            position = readPosition,
            destBuffer = buffer,
            destOffset = offset,
            length = toRead,
        )
        if (read <= 0) return C.RESULT_END_OF_INPUT
        readPosition += read
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        try {
            raf?.close()
        } finally {
            raf = null
            header = null
            key = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    class Factory(
        private val vaultRepository: LockedVaultRepository,
        private val keyProvider: KeystoreVaultKeyProvider,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            VaultVideoDataSource(vaultRepository, keyProvider)
    }
}
