package io.github.wg2038.qinggallery.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class MotionPhotoInfo(
    val videoOffsetBytes: Long,
    val videoLengthBytes: Long,
    val presentationTimestampUs: Long = -1L,
)

/**
 * Clean-room pure binary & XMP sniffer detecting embedded MP4 video tracks inside Motion Photo JPEGs
 * (supports Google MotionPhoto Container:Directory XMP, legacy GCamera:MicroVideoOffset,
 * Samsung MotionPhoto_Data marker, and universal JPEG EOI + ISO-BMFF `ftyp` box sniffing).
 */
object MotionPhotoDetector {

    private val KNOWN_FTYP_BRANDS = setOf(
        "mp41", "mp42", "isom", "iso2", "iso5", "iso6", "avc1", "M4V ", "qt  ", "nvr1",
    )
    private val MOTION_PHOTO_XMP_LENGTH_REGEX = Regex(
        """Item:Semantic="MotionPhoto"[^>]*Item:Length="(\d+)"|Item:Length="(\d+)"[^>]*Item:Semantic="MotionPhoto"""",
    )
    private val MICRO_VIDEO_FLAG_REGEX = Regex("""GCamera:MicroVideo="1"|GCamera:MotionPhoto="1"""")
    private val MICRO_VIDEO_OFFSET_REGEX = Regex("""GCamera:MicroVideoOffset="(\d+)"""")
    private val TIMESTAMP_REGEX = Regex(
        """GCamera:(?:MotionPhotoPresentationTimestampUs|MicroVideoPresentationTimestampUs)="(-?\d+)"""",
    )
    private val SAMSUNG_MARKER = "MotionPhoto_Data".toByteArray(Charsets.US_ASCII)

    fun detect(fileBytes: ByteArray): MotionPhotoInfo? {
        if (fileBytes.size < 64) return null
        if ((fileBytes[0].toInt() and 0xFF) != 0xFF || (fileBytes[1].toInt() and 0xFF) != 0xD8) {
            return null
        }
        val totalLen = fileBytes.size.toLong()

        // 1. Parse XMP header slice (typically within first 256 KB)
        val headerLimit = minOf(fileBytes.size, 256 * 1024)
        val headerText = String(fileBytes, 0, headerLimit, Charsets.ISO_8859_1)
        val timestampUs = TIMESTAMP_REGEX.find(headerText)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L

        if (MICRO_VIDEO_FLAG_REGEX.containsMatchIn(headerText)) {
            val lengthMatch = MOTION_PHOTO_XMP_LENGTH_REGEX.find(headerText)
            val xmpLength = lengthMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toLongOrNull()
            if (xmpLength != null && xmpLength in 1024L until totalLen) {
                val offset = totalLen - xmpLength
                if (isValidMp4BoxAt(fileBytes, offset.toInt())) {
                    return MotionPhotoInfo(offset, xmpLength, timestampUs)
                }
            }

            val microOffset = MICRO_VIDEO_OFFSET_REGEX.find(headerText)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (microOffset != null && microOffset in 1024L until totalLen) {
                val offset = totalLen - microOffset
                if (isValidMp4BoxAt(fileBytes, offset.toInt())) {
                    return MotionPhotoInfo(offset, microOffset, timestampUs)
                }
            }
        }

        // 2. Samsung `MotionPhoto_Data` marker immediately preceding embedded MP4
        val samsungIdx = indexOfBytes(fileBytes, SAMSUNG_MARKER, 0)
        if (samsungIdx >= 0) {
            val candidateOffset = samsungIdx + SAMSUNG_MARKER.size
            if (candidateOffset < fileBytes.size - 16 && isValidMp4BoxAt(fileBytes, candidateOffset)) {
                return MotionPhotoInfo(
                    videoOffsetBytes = candidateOffset.toLong(),
                    videoLengthBytes = totalLen - candidateOffset,
                    presentationTimestampUs = timestampUs,
                )
            }
        }

        // 3. Universal JPEG EOI (`FF D9`) + ISO BMFF `ftyp` box sniffer
        for (i in 2 until fileBytes.size - 16) {
            if ((fileBytes[i].toInt() and 0xFF) == 0xFF && (fileBytes[i + 1].toInt() and 0xFF) == 0xD9) {
                val mp4Start = i + 2
                if (isValidMp4BoxAt(fileBytes, mp4Start)) {
                    return MotionPhotoInfo(
                        videoOffsetBytes = mp4Start.toLong(),
                        videoLengthBytes = totalLen - mp4Start,
                        presentationTimestampUs = timestampUs,
                    )
                }
            }
        }

        // 4. Direct scan for `ftyp` box preceded by valid 4-byte box size near tail
        var idx = 16
        while (idx < fileBytes.size - 12) {
            if (fileBytes[idx] == 'f'.code.toByte() &&
                fileBytes[idx + 1] == 't'.code.toByte() &&
                fileBytes[idx + 2] == 'y'.code.toByte() &&
                fileBytes[idx + 3] == 'p'.code.toByte()
            ) {
                val boxStart = idx - 4
                if (boxStart > 32 && isValidMp4BoxAt(fileBytes, boxStart)) {
                    return MotionPhotoInfo(
                        videoOffsetBytes = boxStart.toLong(),
                        videoLengthBytes = totalLen - boxStart,
                        presentationTimestampUs = timestampUs,
                    )
                }
            }
            idx++
        }

        return null
    }

    internal fun isValidMp4BoxAt(bytes: ByteArray, offset: Int): Boolean {
        if (offset < 0 || offset + 12 > bytes.size) return false
        val boxSize = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int
        if (boxSize < 16 || boxSize > 1024) return false
        if (bytes[offset + 4] != 'f'.code.toByte() ||
            bytes[offset + 5] != 't'.code.toByte() ||
            bytes[offset + 6] != 'y'.code.toByte() ||
            bytes[offset + 7] != 'p'.code.toByte()
        ) {
            return false
        }
        val brand = String(bytes, offset + 8, 4, Charsets.US_ASCII)
        return brand in KNOWN_FTYP_BRANDS || brand.all { it.code in 0x20..0x7E }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, start: Int): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in start..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}

/**
 * Android ContentResolver-backed Motion Photo probe, temporary preview cache writer,
 * and MediaStore exporter for extracting the embedded video or clean still frame.
 */
class MotionPhotoExtractor(
    private val context: Context,
    private val dispatchers: DispatcherProvider,
) {
    suspend fun probe(item: MediaItem): MotionPhotoInfo? = withContext(dispatchers.io) {
        if (item.mediaType != MediaType.IMAGE) return@withContext null
        val lowerMime = item.mimeType.lowercase()
        if (!lowerMime.contains("jpeg") && !lowerMime.contains("jpg") &&
            !item.displayName.endsWith(".jpg", true) &&
            !item.displayName.endsWith(".jpeg", true)
        ) {
            return@withContext null
        }
        if (item.sizeBytes > 64L * 1024L * 1024L) return@withContext null

        runCatching {
            context.contentResolver.openInputStream(item.contentUri.toUri())?.use { stream ->
                val allBytes = stream.readBytes()
                MotionPhotoDetector.detect(allBytes)
            }
        }.getOrNull()
    }

    suspend fun extractPreviewVideoFile(item: MediaItem, info: MotionPhotoInfo): File? =
        withContext(dispatchers.io) {
            val cacheDir = File(context.cacheDir, "motion_preview").apply { mkdirs() }
            val outFile = File(cacheDir, "motion_${item.id}_${item.dateModifiedSeconds}.mp4")
            if (outFile.exists() && outFile.length() == info.videoLengthBytes) {
                // Refresh recency so the bounded cache keeps frequently viewed clips.
                outFile.setLastModified(System.currentTimeMillis())
                pruneMotionPreviewCache(cacheDir, keepFile = outFile)
                return@withContext outFile
            }
            val copied = runCatching {
                context.contentResolver.openInputStream(item.contentUri.toUri())?.use { input ->
                    copySliceToStream(input, info.videoOffsetBytes, info.videoLengthBytes) { sliceInput ->
                        FileOutputStream(outFile).use { output ->
                            sliceInput.copyTo(output)
                        }
                    }
                    true
                } ?: false
            }.getOrDefault(false)
            if (copied && outFile.length() > 0L) {
                pruneMotionPreviewCache(cacheDir, keepFile = outFile)
                outFile
            } else {
                null
            }
        }

    suspend fun exportVideoToGallery(item: MediaItem, info: MotionPhotoInfo): Uri? =
        withContext(dispatchers.io) {
            val baseName = item.displayName.substringBeforeLast('.').ifBlank { "motion_${item.id}" }
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${baseName}_motion.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/QingGallery")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            val ok = runCatching {
                resolver.openInputStream(item.contentUri.toUri())?.use { input ->
                    resolver.openOutputStream(insertedUri)?.use { output ->
                        copySliceToStream(input, info.videoOffsetBytes, info.videoLengthBytes) { slice ->
                            slice.copyTo(output)
                        }
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(insertedUri, values, null, null)
                true
            }.getOrElse {
                runCatching { resolver.delete(insertedUri, null, null) }
                false
            }
            if (ok) insertedUri else null
        }

    suspend fun extractStillFrameToGallery(
        item: MediaItem,
        info: MotionPhotoInfo,
        frameTimeUs: Long? = null,
    ): Uri? = withContext(dispatchers.io) {
        val baseName = item.displayName.substringBeforeLast('.').ifBlank { "still_${item.id}" }
        val resolver = context.contentResolver

        // If no specific video timestamp requested, write the exact JPEG prefix (lossless)
        if (frameTimeUs == null) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "${baseName}_still.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/QingGallery")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            val ok = runCatching {
                resolver.openInputStream(item.contentUri.toUri())?.use { input ->
                    resolver.openOutputStream(uri)?.use { output ->
                        copyPrefix(input, output, info.videoOffsetBytes)
                    }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            }.getOrElse {
                runCatching { resolver.delete(uri, null, null) }
                false
            }
            return@withContext if (ok) uri else null
        }

        // Otherwise extract frame from embedded MP4 via MediaMetadataRetriever
        val previewFile = extractPreviewVideoFile(item, info) ?: return@withContext null
        val retriever = MediaMetadataRetriever()
        val bitmap: Bitmap? = runCatching {
            retriever.setDataSource(previewFile.absolutePath)
            retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull()
        runCatching { retriever.release() }
        bitmap ?: return@withContext null

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${baseName}_frame.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/QingGallery")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: run {
            bitmap.recycle()
            return@withContext null
        }
        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrElse {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
        bitmap.recycle()
        if (ok) uri else null
    }

    private fun copySliceToStream(
        input: InputStream,
        offset: Long,
        length: Long,
        block: (InputStream) -> Unit,
    ) {
        var skipped = 0L
        while (skipped < offset) {
            val s = input.skip(offset - skipped)
            if (s <= 0L) {
                if (input.read() == -1) break
                skipped += 1L
            } else {
                skipped += s
            }
        }
        val bounded = object : InputStream() {
            var remaining = length
            override fun read(): Int {
                if (remaining <= 0L) return -1
                val b = input.read()
                if (b != -1) remaining--
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0L) return -1
                val maxRead = minOf(len.toLong(), remaining).toInt()
                val count = input.read(b, off, maxRead)
                if (count > 0) remaining -= count
                return count
            }
        }
        block(bounded)
    }

    private fun copyPrefix(input: InputStream, output: FileOutputStream, length: Long) {
        val buf = ByteArray(16 * 1024)
        var remaining = length
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            output.write(buf, 0, read)
            remaining -= read
        }
    }

    private fun copyPrefix(input: InputStream, output: java.io.OutputStream, length: Long) {
        val buf = ByteArray(16 * 1024)
        var remaining = length
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            output.write(buf, 0, read)
            remaining -= read
        }
    }
}

/** Bounds on the extracted motion-preview cache; see [pruneMotionPreviewCache]. */
internal const val MAX_MOTION_PREVIEW_FILES = 32
internal const val MAX_MOTION_PREVIEW_BYTES = 256L * 1024L * 1024L

/**
 * Keeps the motion-preview cache bounded in both count and total bytes.
 * Extracted previews are never invalidated by anything else, so without this
 * they accumulate for every motion photo ever opened. [keepFile] (the preview
 * just produced or reused) always survives; the rest are kept most-recent-first
 * by modification time until either bound is reached.
 */
internal fun pruneMotionPreviewCache(
    cacheDir: File,
    keepFile: File? = null,
    maxFiles: Int = MAX_MOTION_PREVIEW_FILES,
    maxBytes: Long = MAX_MOTION_PREVIEW_BYTES,
) {
    val candidates = cacheDir.listFiles()
        ?.filter { file ->
            file.isFile &&
                file.name.startsWith("motion_") &&
                file.name.endsWith(".mp4", ignoreCase = true)
        }
        ?.sortedByDescending { it.lastModified() }
        ?: return
    val keepPath = keepFile?.let { file ->
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
    }
    var keptFiles = 0
    var keptBytes = 0L
    for (file in candidates) {
        val isKeepFile = keepPath != null &&
            runCatching { file.canonicalPath }.getOrDefault(file.absolutePath) == keepPath
        if (!isKeepFile && (keptFiles >= maxFiles || keptBytes + file.length() > maxBytes)) {
            file.delete()
            continue
        }
        keptFiles++
        keptBytes += file.length()
    }
}
