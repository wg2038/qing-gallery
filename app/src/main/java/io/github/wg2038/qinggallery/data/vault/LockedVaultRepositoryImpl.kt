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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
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

                val lengthHint = runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.length.takeIf { it > 0L }
                    }
                }.getOrNull() ?: item.sizeBytes.takeIf { it > 0L }

                val encryptedOk = runCatching {
                    resolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(blobFile).use { output ->
                            VaultChunkedCipher.encryptStream(
                                input = input,
                                output = output,
                                key = key,
                                plaintextLengthHint = lengthHint,
                            )
                        }
                    }
                    blobFile.exists() && blobFile.length() > VaultChunkedCipher.HEADER_SIZE
                }.getOrDefault(false)

                if (!encryptedOk) {
                    blobFile.delete()
                    continue
                }

                val thumbBytes = createThumbnailBytes(item)
                if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                    runCatching {
                        thumbFile.writeBytes(VaultChunkedCipher.encryptBytes(thumbBytes, key))
                    }
                }

                stagedEntries.add(
                    item to VaultMediaItem(
                        id = vaultId,
                        displayName = item.displayName,
                        mimeType = item.mimeType,
                        mediaType = item.mediaType,
                        sizeBytes = item.sizeBytes,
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
                    val current = readManifestLocked().toMutableList()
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
                val ok = runCatching {
                    RandomAccessFile(blobFile, "r").use { raf ->
                        val header = VaultChunkedCipher.readHeader(raf)
                        resolver.openOutputStream(destUri)?.use { out ->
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
                                out.write(buffer, 0, read)
                                pos += read
                            }
                        }
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(destUri, values, null, null)
                    true
                }.getOrElse {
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
            for (id in idSet) {
                getEncryptedBlobFile(id).delete()
                getEncryptedThumbFile(id).delete()
            }
            mutex.withLock {
                val updated = readManifestLocked().filterNot { it.id in idSet }
                writeManifestLocked(updated)
                _items.value = updated
            }
        }
    }

    override suspend fun decryptThumbnailBytes(vaultId: String): ByteArray? =
        withContext(dispatchers.io) {
            val file = getEncryptedThumbFile(vaultId)
            if (!file.exists()) return@withContext null
            runCatching {
                VaultChunkedCipher.decryptBytes(file.readBytes(), keyProvider.getOrCreateVaultKey())
            }.getOrNull()
        }

    override suspend fun decryptMediaBytes(vaultId: String): ByteArray? =
        withContext(dispatchers.io) {
            val file = getEncryptedBlobFile(vaultId)
            if (!file.exists()) return@withContext null
            runCatching {
                val key = keyProvider.getOrCreateVaultKey()
                RandomAccessFile(file, "r").use { raf ->
                    val header = VaultChunkedCipher.readHeader(raf)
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
                    out
                }
            }.getOrNull()
        }

    override fun getEncryptedBlobFile(vaultId: String): File = File(blobsDir, "$vaultId.qvault")

    private fun getEncryptedThumbFile(vaultId: String): File = File(thumbsDir, "$vaultId.qthumb")

    private fun readManifestLocked(): List<VaultMediaItem> {
        if (!manifestFile.exists() || manifestFile.length() < VaultChunkedCipher.HEADER_SIZE) {
            return emptyList()
        }
        return runCatching {
            val decrypted = VaultChunkedCipher.decryptBytes(
                ciphertext = manifestFile.readBytes(),
                key = keyProvider.getOrCreateVaultKey(),
            )
            VaultManifestCodec.decode(decrypted)
        }.getOrDefault(emptyList())
    }

    private fun writeManifestLocked(items: List<VaultMediaItem>) {
        val raw = VaultManifestCodec.encode(items)
        val encrypted = VaultChunkedCipher.encryptBytes(raw, keyProvider.getOrCreateVaultKey())
        val tmp = File(vaultRoot, "vault_index.qidx.tmp")
        tmp.writeBytes(encrypted)
        tmp.renameTo(manifestFile)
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
            while ((bounds.outWidth / (sample * 2)) >= 480 && (bounds.outHeight / (sample * 2)) >= 480) {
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
}
