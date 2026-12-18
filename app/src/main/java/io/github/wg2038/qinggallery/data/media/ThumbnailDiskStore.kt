package io.github.wg2038.qinggallery.data.media

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock

/**
 * Durable, size-bounded, lossy WebP thumbnail cache stored outside `cacheDir` so the OS cannot
 * silently evict warm thumbnails under storage pressure. Entries are canonicalized to one
 * master WebP per media item and evicted by last-access order once the budget is exceeded.
 */
class ThumbnailDiskStore(
    private val directory: File,
    private val maxSizeBytes: Long = DEFAULT_MAX_SIZE_BYTES,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val encodeBitmap: (Bitmap, OutputStream) -> Boolean = { bitmap, out ->
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, THUMBNAIL_WEBP_LOSSY_QUALITY, out)
    },
) {
    private val rwLock = ReentrantReadWriteLock()
    private val readLock = rwLock.readLock()
    private val writeLock = rwLock.writeLock()
    private val knownSizeBytes = AtomicLong(UNINITIALIZED_SIZE)
    private val tempSequence = AtomicLong(0L)

    fun contains(key: String): Boolean = readLock.withLock {
        val file = fileForKey(key)
        file.isFile && file.length() > 0L
    }

    /**
     * Reads the raw WebP bytes and refreshes the LRU timestamp. Reads take the shared lock so
     * concurrent thumbnail loads run in parallel while trim/commit operations wait for them.
     */
    fun read(key: String): ByteArray? = readFile(key) { file ->
        file.readBytes().takeIf { it.isNotEmpty() }
    }

    /**
     * Runs [decode] against the cached [File] while holding the read lock. Prefer this over
     * [read] when the decoder accepts a File so callers avoid copying the WebP through a JVM
     * byte array.
     */
    fun <T> readFile(key: String, decode: (File) -> T?): T? {
        val file = fileForKey(key)
        var deleteEmpty = false
        var deleteCorrupt = false
        var corruptLength = 0L
        var corruptLastModified = 0L
        val result = readLock.withLock {
            if (!file.isFile) return@withLock null
            val length = file.length()
            if (length <= 0L) {
                deleteEmpty = true
                null
            } else {
                val decoded = try {
                    decode(file)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
                if (decoded != null) {
                    refreshLastModified(file)
                } else {
                    deleteCorrupt = true
                    corruptLength = length
                    corruptLastModified = runCatching { file.lastModified() }.getOrDefault(0L)
                }
                decoded
            }
        }
        if (deleteEmpty || deleteCorrupt) {
            writeLock.withLock {
                if (file.isFile) {
                    if (deleteEmpty && file.length() <= 0L) {
                        deleteFileLocked(file)
                    } else if (
                        deleteCorrupt &&
                        file.length() == corruptLength &&
                        runCatching { file.lastModified() }.getOrDefault(0L) == corruptLastModified
                    ) {
                        deleteFileLocked(file)
                    }
                }
            }
        }
        return result
    }

    /**
     * Compresses [bitmap] to a temporary file and atomically commits it under [key], then trims
     * the oldest entries if the cache grew past its budget.
     */
    fun write(key: String, bitmap: Bitmap): Boolean {
        if (bitmap.isRecycled) return false
        val dir = directory
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) return false
        if (knownSizeBytes.get() < 0L) {
            writeLock.withLock { ensureInitializedLocked() }
        }
        val writeTimestamp = clockMillis()
        val tempFile = File(
            dir,
            "${thumbnailFileName(key)}.$writeTimestamp.${tempSequence.incrementAndGet()}.tmp",
        )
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
            deleteQuietly(tempFile)
            return false
        }
        return writeLock.withLock {
            val target = fileForKey(key)
            val oldSize = if (target.isFile) target.length() else 0L
            if (!tempFile.renameTo(target)) {
                val deletedOld = target.exists() && runCatching { target.delete() }.getOrDefault(false)
                if (!tempFile.renameTo(target)) {
                    deleteQuietly(tempFile)
                    if (oldSize > 0L && (deletedOld || !target.exists())) {
                        knownSizeBytes.updateAndGet { current ->
                            if (current >= 0L) (current - oldSize).coerceAtLeast(0L) else current
                        }
                    }
                    return@withLock false
                }
            }
            try {
                target.setLastModified(writeTimestamp)
            } catch (_: SecurityException) {
                // Best effort LRU timestamp; eviction still works from filesystem metadata.
            }
            knownSizeBytes.addAndGet(target.length() - oldSize)
            if (knownSizeBytes.get() > maxSizeBytes) {
                trimLocked()
            }
            true
        }
    }

    internal fun fileForKey(key: String): File = File(directory, thumbnailFileName(key))

    internal fun cachedFileCount(): Int = readLock.withLock {
        directory.listFiles()?.count { it.isFile && it.name.endsWith(FILE_SUFFIX) } ?: 0
    }

    internal fun knownSizeBytes(): Long = knownSizeBytes.get()

    private fun refreshLastModified(file: File) {
        val now = clockMillis()
        val lastModified = runCatching { file.lastModified() }.getOrDefault(0L)
        if (now - lastModified > LAST_ACCESS_TOUCH_INTERVAL_MS) {
            try {
                file.setLastModified(now)
            } catch (_: SecurityException) {
                // Best effort LRU touch; read still succeeds when metadata is read-only.
            }
        }
    }

    private fun ensureInitializedLocked() {
        if (knownSizeBytes.get() >= 0L) return
        directory.mkdirs()
        var total = 0L
        directory.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            when {
                file.name.endsWith(FILE_SUFFIX) -> total += file.length()
                file.name.endsWith(TEMP_SUFFIX) -> deleteQuietly(file)
            }
        }
        knownSizeBytes.set(total)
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
        knownSizeBytes.set(remaining)
    }

    private fun deleteFileLocked(file: File) {
        val size = file.length()
        if (runCatching { file.delete() }.getOrDefault(false)) {
            knownSizeBytes.updateAndGet { current ->
                if (current >= 0L) (current - size).coerceAtLeast(0L) else current
            }
        }
    }

    private fun deleteQuietly(file: File) {
        try {
            file.delete()
        } catch (_: SecurityException) {
            // Best effort temp cleanup; stale temp files are swept during initialization.
        }
    }

    companion object {
        const val DEFAULT_MAX_SIZE_BYTES: Long = 512L * 1024L * 1024L
        private const val UNINITIALIZED_SIZE = -1L
        private const val LAST_ACCESS_TOUCH_INTERVAL_MS = 10L * 60L * 1000L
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
