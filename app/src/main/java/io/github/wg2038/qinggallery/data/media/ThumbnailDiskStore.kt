package io.github.wg2038.qinggallery.data.media

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Durable, size-bounded, lossless thumbnail cache stored outside `cacheDir` so the OS cannot
 * silently evict warm thumbnails under storage pressure. Entries are canonicalized to one
 * master WebP per media item and evicted by last-access order once the budget is exceeded.
 */
class ThumbnailDiskStore(
    private val directory: File,
    private val maxSizeBytes: Long = DEFAULT_MAX_SIZE_BYTES,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val encodeBitmap: (Bitmap, OutputStream) -> Boolean = { bitmap, out ->
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out)
    },
) {
    private val lock = Any()
    private var knownSizeBytes: Long = -1L

    fun contains(key: String): Boolean {
        val file = fileForKey(key)
        return file.isFile && file.length() > 0L
    }

    /**
     * Reads the raw lossless WebP bytes and refreshes the LRU timestamp. The copy happens under
     * the store lock so a concurrent trim can never delete the file mid-read.
     */
    fun read(key: String): ByteArray? = synchronized(lock) {
        val file = fileForKey(key)
        if (!file.isFile) return null
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
        if (bytes.isEmpty()) {
            deleteLocked(file)
            return null
        }
        runCatching { file.setLastModified(clockMillis()) }
        bytes
    }

    /**
     * Compresses [bitmap] to a temporary file and atomically commits it under [key], then trims
     * the oldest entries if the cache grew past its budget.
     */
    fun write(key: String, bitmap: Bitmap): Boolean {
        if (bitmap.isRecycled) return false
        val dir = directory
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) return false
        synchronized(lock) { ensureInitializedLocked() }
        val tempFile = File(dir, "${thumbnailFileName(key)}.${clockMillis()}.tmp")
        val written = try {
            FileOutputStream(tempFile).use { out ->
                encodeBitmap(bitmap, out)
            }
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        if (!written) {
            runCatching { tempFile.delete() }
            return false
        }
        return synchronized(lock) {
            val target = fileForKey(key)
            val oldSize = if (target.isFile) target.length() else 0L
            if (!tempFile.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tempFile.renameTo(target)) {
                    runCatching { tempFile.delete() }
                    return@synchronized false
                }
            }
            knownSizeBytes += target.length() - oldSize
            if (knownSizeBytes > maxSizeBytes) {
                trimLocked()
            }
            true
        }
    }

    internal fun fileForKey(key: String): File = File(directory, thumbnailFileName(key))

    internal fun cachedFileCount(): Int =
        directory.listFiles()?.count { it.isFile && it.name.endsWith(FILE_SUFFIX) } ?: 0

    private fun ensureInitializedLocked() {
        if (knownSizeBytes >= 0L) return
        directory.mkdirs()
        var total = 0L
        directory.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            when {
                file.name.endsWith(FILE_SUFFIX) -> total += file.length()
                file.name.endsWith(TEMP_SUFFIX) -> runCatching { file.delete() }
            }
        }
        knownSizeBytes = total
    }

    private fun trimLocked() {
        val files = directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(FILE_SUFFIX) }
            ?.sortedBy { it.lastModified() }
            ?: return
        val targetBytes = (maxSizeBytes * TRIM_TARGET_RATIO).toLong().coerceAtLeast(0L)
        var remaining = files.sumOf { it.length() }
        var index = 0
        // Always retain the newest entry even if a single large thumbnail exceeds the budget.
        while (remaining > targetBytes && index < files.lastIndex) {
            val victim = files[index++]
            val size = victim.length()
            if (runCatching { victim.delete() }.getOrDefault(false)) {
                remaining -= size
            }
        }
        knownSizeBytes = remaining
    }

    private fun deleteLocked(file: File) {
        val size = file.length()
        if (runCatching { file.delete() }.getOrDefault(false) && knownSizeBytes >= 0L) {
            knownSizeBytes = (knownSizeBytes - size).coerceAtLeast(0L)
        }
    }

    companion object {
        const val DEFAULT_MAX_SIZE_BYTES: Long = 512L * 1024L * 1024L
        private const val TRIM_TARGET_RATIO = 0.85f
        private const val FILE_SUFFIX = ".webp"
        private const val TEMP_SUFFIX = ".tmp"

        internal fun thumbnailFileName(key: String): String {
            val safe = key.map { ch ->
                if (ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.') ch else '_'
            }.joinToString("")
            return "$safe$FILE_SUFFIX"
        }
    }
}
