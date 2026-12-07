package io.github.wg2038.qinggallery.data.vault

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.security.VaultChunkedCipher
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

class LockedVaultRepositoryImpl(
    private val context: Context,
    private val keyProvider: KeystoreVaultKeyProvider,
    private val dispatchers: DispatcherProvider,
) : LockedVaultRepository {

    private val mutex = Mutex()
    private val vaultRoot: File by lazy { File(context.filesDir, "locked_vault").apply { mkdirs() } }
    private val blobsDir: File by lazy { File(vaultRoot, "blobs").apply { mkdirs() } }
    private val thumbsDir: File by lazy { File(vaultRoot, "thumbs").apply { mkdirs() } }
    private val manifestFile: File by lazy { File(vaultRoot, "vault_index.qidx") }

    private val _items = MutableStateFlow<List<VaultMediaItem>>(emptyList())

    override fun observeVaultItems(): Flow<List<VaultMediaItem>> = _items.asStateFlow()

    override suspend fun refreshFromDisk() {
        withContext(dispatchers.io) {
            mutex.withLock {
                _items.value = readManifestLocked()
            }
        }
    }

    override suspend fun stageEncryptMedia(items: List<MediaItem>): List<VaultMediaItem> =
        stageEncryptMediaDetailed(items).map { it.second }

    override suspend fun stageEncryptMediaDetailed(items: List<MediaItem>): List<Pair<MediaItem, VaultMediaItem>> =
        withContext(dispatchers.io) {
            if (items.isEmpty()) return@withContext emptyList()
            val key = keyProvider.getOrCreateVaultKey()
            val resolver = context.contentResolver
            val stagedEntries = mutableListOf<Pair<MediaItem, VaultMediaItem>>()
            val now = System.currentTimeMillis()

            for (item in items) {
                val vaultId = UUID.randomUUID().toString()
                val blobFile = getEncryptedBlobFile(vaultId)
                val thumbFile = getEncryptedThumbFile(vaultId)
                val uri = item.contentUri.toUri()

                val totalWritten = try {
                    resolver.openInputStream(uri)?.use { input ->
                        VaultChunkedCipher.encryptStreamToFile(
                            input = input,
                            destFile = blobFile,
                            key = key,
                        )
                    }
                } catch (ce: CancellationException) {
                    blobFile.delete()
                    throw ce
                } catch (_: Throwable) {
                    null
                }

                if (totalWritten == null || totalWritten <= 0L ||
                    !blobFile.exists() || blobFile.length() <= VaultChunkedCipher.HEADER_SIZE
                ) {
                    blobFile.delete()
                    continue
                }

                val thumbBytes = createThumbnailBytes(item)
                if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                    try {
                        thumbFile.writeBytes(VaultChunkedCipher.encryptBytes(thumbBytes, key))
                    } catch (ce: CancellationException) {
                        thumbFile.delete()
                        throw ce
                    } catch (_: Throwable) {
                        thumbFile.delete()
                    }
                }

                stagedEntries.add(
                    item to VaultMediaItem(
                        id = vaultId,
                        displayName = item.displayName,
                        mimeType = item.mimeType,
                        mediaType = item.mediaType,
                        sizeBytes = totalWritten,
                        width = item.width,
                        height = item.height,
                        durationMillis = item.durationMillis,
                        originalDateMillis = item.effectiveDateMillis,
                        lockedAtMillis = now,
                    ),
                )
            }

            if (stagedEntries.isNotEmpty()) {
                mutex.withLock {
                    val current = readManifestForMutationLocked().toMutableList()
                    current.addAll(0, stagedEntries.map { it.second })
                    writeManifestLocked(current)
                    _items.value = current
                }
            }
            stagedEntries
        }

    override suspend fun rollbackStaged(vaultIds: List<String>) {
        deletePermanently(vaultIds)
    }

    override suspend fun restoreToPublicGallery(items: List<VaultMediaItem>): Int =
        withContext(dispatchers.io) {
            if (items.isEmpty()) return@withContext 0
            // Fail before writing anything to MediaStore when the index cannot be trusted.
            readManifestForMutationLocked()
            val key = keyProvider.getOrCreateVaultKey()
            val resolver = context.contentResolver
            val restoredIds = mutableListOf<String>()

            for (item in items) {
                val blobFile = getEncryptedBlobFile(item.id)
                if (!blobFile.exists()) continue

                val isVideo = item.mediaType == MediaType.VIDEO
                val collection = if (isVideo) {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
                val relDir = if (isVideo) {
                    "${Environment.DIRECTORY_MOVIES}/QingGallery"
                } else {
                    "${Environment.DIRECTORY_PICTURES}/QingGallery"
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val destUri = resolver.insert(collection, values) ?: continue
                val ok = try {
                    RandomAccessFile(blobFile, "r").use { raf ->
                        val header = VaultChunkedCipher.readHeader(raf)
                        val out = resolver.openOutputStream(destUri)
                            ?: throw IOException("Failed to open output stream for $destUri")
                        out.use { stream ->
                            val buffer = ByteArray(VaultChunkedCipher.DEFAULT_CHUNK_SIZE)
                            var pos = 0L
                            while (pos < header.plaintextLength) {
                                val read = VaultChunkedCipher.readAt(
                                    raf = raf,
                                    header = header,
                                    key = key,
                                    position = pos,
                                    destBuffer = buffer,
                                    destOffset = 0,
                                    length = buffer.size,
                                )
                                if (read <= 0) break
                                stream.write(buffer, 0, read)
                                pos += read
                            }
                            check(pos == header.plaintextLength) {
                                "Restored length mismatch: expected ${header.plaintextLength}, wrote $pos"
                            }
                            stream.flush()
                        }
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(destUri, values, null, null)
                    true
                } catch (ce: CancellationException) {
                    runCatching { resolver.delete(destUri, null, null) }
                    throw ce
                } catch (_: Throwable) {
                    runCatching { resolver.delete(destUri, null, null) }
                    false
                }

                if (ok) {
                    restoredIds.add(item.id)
                }
            }

            if (restoredIds.isNotEmpty()) {
                deletePermanently(restoredIds)
            }
            restoredIds.size
        }

    override suspend fun deletePermanently(vaultIds: List<String>) {
        if (vaultIds.isEmpty()) return
        val idSet = vaultIds.toSet()
        withContext(dispatchers.io) {
            mutex.withLock {
                // Resolve the index before touching any blob so a damaged index can never
                // truncate the vault inventory.
                val current = readManifestForMutationLocked()
                val updated = current.filterNot { it.id in idSet }
                for (id in idSet) {
                    getEncryptedBlobFile(id).delete()
                    getEncryptedThumbFile(id).delete()
                }
                writeManifestLocked(updated)
                _items.value = updated
            }
        }
    }

    override suspend fun decryptThumbnailBytes(vaultId: String): ByteArray? =
        withContext(dispatchers.io) {
            val file = getEncryptedThumbFile(vaultId)
            if (!file.exists()) return@withContext null
            try {
                VaultChunkedCipher.decryptBytes(file.readBytes(), keyProvider.getOrCreateVaultKey())
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

    override suspend fun decryptMediaBytes(vaultId: String): ByteArray? =
        withContext(dispatchers.io) {
            val file = getEncryptedBlobFile(vaultId)
            if (!file.exists()) return@withContext null
            try {
                val key = keyProvider.getOrCreateVaultKey()
                RandomAccessFile(file, "r").use { raf ->
                    val header = VaultChunkedCipher.readHeader(raf)
                    // In-memory decryption only backs previews; oversized payloads must be streamed
                    // instead of exhausting the heap (or overflowing a Long-to-Int cast).
                    if (header.plaintextLength <= 0L ||
                        header.plaintextLength > MAX_IN_MEMORY_DECRYPT_BYTES
                    ) {
                        return@withContext null
                    }
                    val out = ByteArray(header.plaintextLength.toInt())
                    var pos = 0L
                    while (pos < header.plaintextLength) {
                        val read = VaultChunkedCipher.readAt(
                            raf = raf,
                            header = header,
                            key = key,
                            position = pos,
                            destBuffer = out,
                            destOffset = pos.toInt(),
                            length = (header.plaintextLength - pos).toInt(),
                        )
                        if (read <= 0) break
                        pos += read
                    }
                    check(pos == header.plaintextLength) {
                        "Decrypted length mismatch: expected ${header.plaintextLength}, read $pos"
                    }
                    out
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

    override fun getEncryptedBlobFile(vaultId: String): File = File(blobsDir, "$vaultId.qvault")

    private fun getEncryptedThumbFile(vaultId: String): File = File(thumbsDir, "$vaultId.qthumb")

    private fun readManifestLocked(): List<VaultMediaItem> = readManifestInternalLocked().orEmpty()

    /**
     * Mutation paths must never treat an unreadable index as an empty vault, otherwise the next
     * write would replace the real inventory and orphan every encrypted blob.
     */
    private fun readManifestForMutationLocked(): List<VaultMediaItem> =
        readManifestInternalLocked() ?: throw VaultIndexCorruptException(
            "Encrypted vault index is unreadable; refusing to overwrite ${manifestFile.name}",
        )

    /**
     * Returns `null` when the index exists but cannot be read, and an empty list for a fresh vault.
     */
    private fun readManifestInternalLocked(): List<VaultMediaItem>? {
        if (!manifestFile.exists() || manifestFile.length() < VaultChunkedCipher.HEADER_SIZE) {
            return emptyList()
        }
        val decoded = runCatching {
            val decrypted = VaultChunkedCipher.decryptBytes(
                ciphertext = manifestFile.readBytes(),
                key = keyProvider.getOrCreateVaultKey(),
            )
            VaultManifestCodec.decode(decrypted)
        }.getOrNull() ?: return null

        // A header that decrypts but yields no entries while blobs exist means the payload was
        // rewritten or truncated; treat it as damage rather than an empty vault.
        if (decoded.isEmpty() && hasEncryptedBlobs()) return null
        return decoded
    }

    private fun hasEncryptedBlobs(): Boolean =
        blobsDir.listFiles()?.any { it.isFile && it.length() > 0L } == true

    private fun writeManifestLocked(items: List<VaultMediaItem>) {
        val raw = VaultManifestCodec.encode(items)
        val encrypted = VaultChunkedCipher.encryptBytes(raw, keyProvider.getOrCreateVaultKey())
        val tmp = File(vaultRoot, "vault_index.qidx.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(encrypted)
            fos.flush()
            fos.fd.sync()
        }
        if (!tmp.renameTo(manifestFile)) {
            val backup = File(vaultRoot, "vault_index.qidx.bak")
            if (backup.exists()) backup.delete()
            val movedAside = !manifestFile.exists() || manifestFile.renameTo(backup)
            if (movedAside && tmp.renameTo(manifestFile)) {
                backup.delete()
            } else {
                if (movedAside && backup.exists() && !manifestFile.exists()) {
                    backup.renameTo(manifestFile)
                }
                try {
                    FileOutputStream(manifestFile).use { fos ->
                        fos.write(encrypted)
                        fos.flush()
                        fos.fd.sync()
                    }
                    tmp.delete()
                    backup.delete()
                } catch (t: Throwable) {
                    tmp.delete()
                    throw IOException("Failed to commit vault manifest to ${manifestFile.absolutePath}", t)
                }
            }
        }
    }

    private fun createThumbnailBytes(item: MediaItem): ByteArray? = runCatching {
        val bitmap: Bitmap? = if (item.mediaType == MediaType.VIDEO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, item.contentUri.toUri())
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            val uri = item.contentUri.toUri()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sample = 1
            val longestEdge = maxOf(bounds.outWidth, bounds.outHeight)
            while (longestEdge / sample > 480) {
                sample *= 2
            }
            val rot = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).rotationDegrees
            } ?: 0
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(
                    stream,
                    null,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }
            if (decoded != null && rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
                if (rotated !== decoded) decoded.recycle()
                rotated
            } else {
                decoded
            }
        }
        bitmap?.let { bmp ->
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            bmp.recycle()
            out.toByteArray()
        }
    }.getOrNull()

    private companion object {
        const val MAX_IN_MEMORY_DECRYPT_BYTES = 128L * 1024L * 1024L
    }
}
