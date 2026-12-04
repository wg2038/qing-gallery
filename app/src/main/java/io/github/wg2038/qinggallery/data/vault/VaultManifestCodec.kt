package io.github.wg2038.qinggallery.data.vault

import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Pure deterministic binary codec (`QVM1`) for the AES-GCM encrypted Locked Folder manifest.
 */
object VaultManifestCodec {

    private const val MAGIC = 0x51564D31 // "QVM1"

    fun encode(items: List<VaultMediaItem>): ByteArray {
        val out = ByteArrayOutputStream(items.size * 96 + 8)
        DataOutputStream(out).use { dos ->
            dos.writeInt(MAGIC)
            dos.writeInt(items.size)
            for (item in items) {
                dos.writeUTF(item.id)
                dos.writeUTF(item.displayName)
                dos.writeUTF(item.mimeType)
                dos.writeUTF(item.mediaType.name)
                dos.writeLong(item.sizeBytes)
                dos.writeInt(item.width)
                dos.writeInt(item.height)
                dos.writeLong(item.durationMillis)
                dos.writeLong(item.originalDateMillis)
                dos.writeLong(item.lockedAtMillis)
            }
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<VaultMediaItem> {
        if (bytes.size < 8) return emptyList()
        DataInputStream(ByteArrayInputStream(bytes)).use { dis ->
            val magic = dis.readInt()
            if (magic != MAGIC) return emptyList()
            val count = dis.readInt().coerceAtLeast(0)
            val items = ArrayList<VaultMediaItem>(count)
            repeat(count) {
                val id = dis.readUTF()
                val displayName = dis.readUTF()
                val mimeType = dis.readUTF()
                val mediaTypeName = dis.readUTF()
                val sizeBytes = dis.readLong()
                val width = dis.readInt()
                val height = dis.readInt()
                val durationMillis = dis.readLong()
                val originalDateMillis = dis.readLong()
                val lockedAtMillis = dis.readLong()
                items.add(
                    VaultMediaItem(
                        id = id,
                        displayName = displayName,
                        mimeType = mimeType,
                        mediaType = if (mediaTypeName == MediaType.VIDEO.name) MediaType.VIDEO else MediaType.IMAGE,
                        sizeBytes = sizeBytes,
                        width = width,
                        height = height,
                        durationMillis = durationMillis,
                        originalDateMillis = originalDateMillis,
                        lockedAtMillis = lockedAtMillis,
                    ),
                )
            }
            return items.sortedByDescending { it.lockedAtMillis }
        }
    }
}
