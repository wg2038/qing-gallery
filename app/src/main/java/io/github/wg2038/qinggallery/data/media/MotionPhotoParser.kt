package io.github.wg2038.qinggallery.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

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
    private val CONTAINER_DIRECTORY_REGEX = Regex(
        """<Container:Directory\b[^>]*>(.*?)</Container:Directory>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val RDF_LI_REGEX = Regex(
        """<rdf:li\b[^>]*/>|<rdf:li\b[^>]*>.*?</rdf:li>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val ITEM_SEMANTIC_REGEX = Regex("""Item:Semantic="([^"]+)"""")
    private val ITEM_LENGTH_REGEX = Regex("""Item:Length="(\d+)"""")
    private val ITEM_PADDING_REGEX = Regex("""Item:Padding="(\d+)"""")
    private val MICRO_VIDEO_FLAG_REGEX = Regex("""GCamera:MicroVideo="1"|(?:GCamera|Camera):MotionPhoto="1"""")
    private val MICRO_VIDEO_OFFSET_REGEX = Regex("""GCamera:MicroVideoOffset="(\d+)"""")
    private val TIMESTAMP_REGEX = Regex(
        """(?:GCamera|Camera):(?:MotionPhotoPresentationTimestampUs|MicroVideoPresentationTimestampUs)="(-?\d+)"""",
    )

    private data class XmpMotionPhotoSlice(
        val motionLength: Long,
        val trailingBytes: Long,
    )

    private fun parseContainerDirectoryMotionPhoto(headerText: String): XmpMotionPhotoSlice? {
        val directoryBody = CONTAINER_DIRECTORY_REGEX.find(headerText)?.groupValues?.getOrNull(1)
        if (directoryBody != null) {
            var motionLength: Long? = null
            var trailingBytes = 0L
            for (itemMatch in RDF_LI_REGEX.findAll(directoryBody)) {
                val itemText = itemMatch.value
                val semantic = ITEM_SEMANTIC_REGEX.find(itemText)?.groupValues?.getOrNull(1)
                val length = ITEM_LENGTH_REGEX.find(itemText)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val padding = ITEM_PADDING_REGEX.find(itemText)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                if (motionLength == null) {
                    if (semantic == "MotionPhoto" && length > 0L) {
                        motionLength = length
                    }
                } else {
                    trailingBytes += length + padding
                }
            }
            if (motionLength != null) {
                return XmpMotionPhotoSlice(motionLength = motionLength, trailingBytes = trailingBytes)
            }
        }
        val lengthMatch = MOTION_PHOTO_XMP_LENGTH_REGEX.find(headerText)
        val xmpLength = lengthMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toLongOrNull()
            ?: return null
        return XmpMotionPhotoSlice(motionLength = xmpLength, trailingBytes = 0L)
    }
    private val SAMSUNG_MARKER = "MotionPhoto_Data".toByteArray(Charsets.US_ASCII)
    private const val HEADER_SCAN_BYTES = 256 * 1024
    private const val SCAN_CHUNK_BYTES = 64 * 1024
    private const val SCAN_TAIL_BYTES = 32
    private const val TAIL_SCAN_BYTES = 64
    private const val MAX_JPEG_EOI_TRAILING_ZEROS = 8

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

        val hasMotionFlagInHeader = MICRO_VIDEO_FLAG_REGEX.containsMatchIn(headerText)
        if (hasMotionFlagInHeader) {
            val xmpSlice = parseContainerDirectoryMotionPhoto(headerText)
            if (xmpSlice != null &&
                xmpSlice.motionLength in 1024L until totalLen &&
                xmpSlice.trailingBytes in 0L until (totalLen - xmpSlice.motionLength)
            ) {
                val offset = totalLen - (xmpSlice.motionLength + xmpSlice.trailingBytes)
                if (isValidMp4BoxAt(fileBytes, offset.toInt())) {
                    return MotionPhotoInfo(offset, xmpSlice.motionLength, timestampUs)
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

        if (!hasMotionFlagInHeader && hasJpegEoiAtTail(fileBytes)) return null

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

    /**
     * Streaming counterpart of [detect] with the same candidate priority (XMP
     * length/offset, then the Samsung marker, then JPEG EOI, then the trailing
     * `ftyp` scan) that never holds more than the 256 KB XMP header plus one
     * scan chunk and its tail in memory. [openStream] must return a fresh
     * stream on every invocation; [totalLen] is the source length in bytes.
     */
    fun detectStreaming(openStream: () -> InputStream?, totalLen: Long): MotionPhotoInfo? {
        if (totalLen < 64) return null
        val header = openStream()?.use { readUpTo(it, HEADER_SCAN_BYTES) } ?: return null
        if (header.size < 2 ||
            (header[0].toInt() and 0xFF) != 0xFF ||
            (header[1].toInt() and 0xFF) != 0xD8
        ) {
            return null
        }
        // A short header read means EOF was reached: the actual length is known and the whole
        // file is already in memory, so the JPEG-tail fast path needs no extra stream read.
        val fileFullyInHeader = header.size < HEADER_SCAN_BYTES
        val effectiveTotalLen = if (fileFullyInHeader) header.size.toLong() else totalLen
        if (effectiveTotalLen < 64) return null
        val headerText = String(header, Charsets.ISO_8859_1)
        val timestampUs = TIMESTAMP_REGEX.find(headerText)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L

        val hasMotionFlagInHeader = MICRO_VIDEO_FLAG_REGEX.containsMatchIn(headerText)
        if (hasMotionFlagInHeader) {
            val xmpSlice = parseContainerDirectoryMotionPhoto(headerText)
            if (xmpSlice != null &&
                xmpSlice.motionLength in 1024L until effectiveTotalLen &&
                xmpSlice.trailingBytes in 0L until (effectiveTotalLen - xmpSlice.motionLength)
            ) {
                val offset = effectiveTotalLen - (xmpSlice.motionLength + xmpSlice.trailingBytes)
                if (isValidMp4BoxAtOffset(openStream, offset)) {
                    return MotionPhotoInfo(offset, xmpSlice.motionLength, timestampUs)
                }
            }

            val microOffset = MICRO_VIDEO_OFFSET_REGEX.find(headerText)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (microOffset != null && microOffset in 1024L until effectiveTotalLen) {
                val offset = effectiveTotalLen - microOffset
                if (isValidMp4BoxAtOffset(openStream, offset)) {
                    return MotionPhotoInfo(offset, microOffset, timestampUs)
                }
            }
        }

        if (!hasMotionFlagInHeader) {
            val endsAtJpegEoi = if (fileFullyInHeader) {
                hasJpegEoiAtTail(header)
            } else {
                hasJpegEoiAtStreamTail(openStream, effectiveTotalLen)
            }
            if (endsAtJpegEoi) return null
        }

        var samsungCandidate: Long? = null
        var samsungDone = false
        var eoiCandidate: Long? = null
        var ftypCandidate: Long? = null
        val input = openStream() ?: return null
        var readTotal = 0L
        input.use { stream ->
            val chunk = ByteArray(SCAN_CHUNK_BYTES)
            var pending = ByteArray(0)
            var samsungFloorAbs = 0L
            var eoiFloorAbs = 0L
            var ftypFloorAbs = 0L
            while (true) {
                var filled = 0
                while (filled < chunk.size) {
                    val readNow = stream.read(chunk, filled, chunk.size - filled)
                    if (readNow <= 0) break
                    filled += readNow
                }
                if (filled == 0) break
                val combined = ByteArray(pending.size + filled)
                pending.copyInto(combined)
                chunk.copyInto(combined, pending.size, 0, filled)
                val combinedStart = readTotal - pending.size
                val combinedEnd = combinedStart + combined.size
                readTotal += filled

                if (!samsungDone && samsungCandidate == null) {
                    val fromIdx = (samsungFloorAbs - combinedStart).toInt().coerceIn(0, combined.size)
                    val idx = indexOfBytes(combined, SAMSUNG_MARKER, fromIdx)
                    if (idx >= 0) {
                        val boxIdx = idx + SAMSUNG_MARKER.size
                        if (boxIdx + 12 <= combined.size) {
                            samsungDone = true
                            val candidateAbs = combinedStart + boxIdx
                            if (candidateAbs < effectiveTotalLen - 16 && isValidMp4BoxAt(combined, boxIdx)) {
                                samsungCandidate = candidateAbs
                            }
                        }
                    }
                    if (!samsungDone) {
                        samsungFloorAbs = maxOf(samsungFloorAbs, combinedEnd - SCAN_TAIL_BYTES)
                    }
                }

                if (eoiCandidate == null) {
                    var i = (eoiFloorAbs - combinedStart).toInt().coerceIn(0, combined.size)
                    var deferred = false
                    while (i < combined.size - 1) {
                        if ((combined[i].toInt() and 0xFF) == 0xFF &&
                            (combined[i + 1].toInt() and 0xFF) == 0xD9
                        ) {
                            val mp4Start = i + 2
                            if (mp4Start + 12 > combined.size) {
                                deferred = true
                                break
                            }
                            val candidateAbs = combinedStart + mp4Start
                            if (candidateAbs < effectiveTotalLen - 14 && isValidMp4BoxAt(combined, mp4Start)) {
                                eoiCandidate = candidateAbs
                                break
                            }
                        }
                        i++
                    }
                    eoiFloorAbs = if (deferred || eoiCandidate != null) {
                        maxOf(eoiFloorAbs, combinedStart + i)
                    } else {
                        maxOf(eoiFloorAbs, combinedEnd - 1)
                    }
                }

                if (ftypCandidate == null) {
                    var idx = (ftypFloorAbs - combinedStart).toInt().coerceIn(0, combined.size)
                    var deferred = false
                    while (idx + 3 < combined.size) {
                        if (combined[idx] == 'f'.code.toByte() &&
                            combined[idx + 1] == 't'.code.toByte() &&
                            combined[idx + 2] == 'y'.code.toByte() &&
                            combined[idx + 3] == 'p'.code.toByte()
                        ) {
                            if (idx + 8 > combined.size) {
                                deferred = true
                                break
                            }
                            val boxIdx = idx - 4
                            val boxStartAbs = combinedStart + boxIdx
                            if (boxIdx >= 0 && boxStartAbs > 32 && isValidMp4BoxAt(combined, boxIdx)) {
                                ftypCandidate = boxStartAbs
                                break
                            }
                        }
                        idx++
                    }
                    ftypFloorAbs = if (deferred || ftypCandidate != null) {
                        maxOf(ftypFloorAbs, combinedStart + idx)
                    } else {
                        maxOf(ftypFloorAbs, combinedEnd - 3)
                    }
                }

                pending = combined.copyOfRange(maxOf(0, combined.size - SCAN_TAIL_BYTES), combined.size)
            }
        }

        // Prefer the bytes actually read over the caller-reported length, which
        // can be stale if the underlying file changed after it was queried.
        val actualTotalLen = if (readTotal > 0L) readTotal else effectiveTotalLen
        if (samsungCandidate != null) {
            return MotionPhotoInfo(samsungCandidate, actualTotalLen - samsungCandidate, timestampUs)
        }
        if (eoiCandidate != null) {
            return MotionPhotoInfo(eoiCandidate, actualTotalLen - eoiCandidate, timestampUs)
        }
        if (ftypCandidate != null) {
            return MotionPhotoInfo(ftypCandidate, actualTotalLen - ftypCandidate, timestampUs)
        }
        return null
    }

    /**
     * True when the file's final non-zero bytes are a JPEG EOI marker (`FF D9`). A standard
     * JPEG ending at EOI (with optional zero padding) cannot carry an appended MP4 payload, so
     * the caller can skip the full-file scan. Returns false conservatively whenever the tail
     * does not prove this, keeping the complete detection path for real motion photos.
     */
    internal fun hasJpegEoiAtTail(bytes: ByteArray): Boolean {
        var end = bytes.size - 1
        var trailingZeros = 0
        while (end > 0 && bytes[end].toInt() == 0 && trailingZeros < MAX_JPEG_EOI_TRAILING_ZEROS) {
            end--
            trailingZeros++
        }
        // Only accept EOI within the tiny zero-padding window; if more bytes follow EOI there is
        // room for a valid MP4 box (>= 16 bytes), so fall back to full detection instead.
        if (end == bytes.size - 1 - MAX_JPEG_EOI_TRAILING_ZEROS && bytes[end].toInt() == 0) {
            return false
        }
        return end >= 1 &&
            (bytes[end].toInt() and 0xFF) == 0xD9 &&
            (bytes[end - 1].toInt() and 0xFF) == 0xFF
    }

    private fun hasJpegEoiAtStreamTail(openStream: () -> InputStream?, totalLen: Long): Boolean {
        if (totalLen < 4L) return false
        val tailLen = minOf(TAIL_SCAN_BYTES.toLong(), totalLen).toInt()
        val tail = openStream()?.use { stream ->
            val targetSkip = totalLen - tailLen
            var skipped = 0L
            while (skipped < targetSkip) {
                val skippedNow = stream.skip(targetSkip - skipped)
                if (skippedNow > 0L) {
                    skipped += skippedNow
                } else {
                    if (stream.read() < 0) return@use null
                    skipped++
                }
            }
            val buffer = ByteArray(tailLen)
            var read = 0
            while (read < tailLen) {
                val n = stream.read(buffer, read, tailLen - read)
                if (n < 0) break
                read += n
            }
            if (read != tailLen) return@use null
            // If the stream has bytes past the reported length, the length is stale: do not
            // shortcut based on a tail that may not actually be the end of the file.
            if (stream.read() != -1) return@use null
            buffer
        } ?: return false
        return hasJpegEoiAtTail(tail)
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 8192))
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size, remaining))
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun isValidMp4BoxAtOffset(openStream: () -> InputStream?, offset: Long): Boolean {
        if (offset < 0) return false
        val input = openStream() ?: return false
        return input.use { stream ->
            var skipped = 0L
            while (skipped < offset) {
                val skippedNow = stream.skip(offset - skipped)
                if (skippedNow <= 0L) {
                    if (stream.read() == -1) return@use false
                    skipped += 1L
                } else {
                    skipped += skippedNow
                }
            }
            val head = ByteArray(12)
            var read = 0
            while (read < head.size) {
                val n = stream.read(head, read, head.size - read)
                if (n < 0) break
                read += n
            }
            read == head.size && isValidMp4BoxAt(head, 0)
        }
    }

    internal fun isValidMp4BoxAt(bytes: ByteArray, offset: Int): Boolean =
        isValidMp4BoxAt(bytes, offset, bytes.size)

    internal fun isValidMp4BoxAt(bytes: ByteArray, offset: Int, limit: Int): Boolean {
        if (offset < 0 || offset + 12 > limit) return false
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
        val knownSize = item.sizeBytes
        if (knownSize > MAX_MOTION_PROBE_BYTES) return@withContext null

        val openStream = {
            runCatching { context.contentResolver.openInputStream(item.contentUri.toUri()) }.getOrNull()
        }
        if (knownSize > 0L) {
            // Streaming probe: bounded header + chunked scan, never whole-file heap.
            MotionPhotoDetector.detectStreaming(openStream, knownSize)
        } else {
            // Unknown size: bounded legacy path that still never buffers past the cap.
            val bytes = openStream()?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                var overflow = false
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_MOTION_PROBE_BYTES) {
                        overflow = true
                        break
                    }
                    out.write(buf, 0, read)
                }
                if (overflow) null else out.toByteArray()
            }
            bytes?.let { MotionPhotoDetector.detect(it) }
        }
    }

    suspend fun extractPreviewVideoFile(item: MediaItem, info: MotionPhotoInfo): File? =
        withContext(dispatchers.io) {
            motionPreviewCacheLock.withLock {
                val cacheDir = File(context.cacheDir, "motion_preview").apply { mkdirs() }
                val outFile = File(cacheDir, "motion_${item.id}_${item.dateModifiedSeconds}.mp4")
                if (outFile.exists() && outFile.length() == info.videoLengthBytes) {
                    // Refresh recency so the bounded cache keeps frequently viewed clips.
                    outFile.setLastModified(System.currentTimeMillis())
                    pruneMotionPreviewCache(cacheDir, keepFile = outFile)
                    return@withLock outFile
                }
                // Write to a sibling temp file and rename only when complete, so a
                // failed or interrupted extraction never leaves a partial preview
                // at the cache path.
                val tempFile = File.createTempFile("${outFile.name}.", ".tmp", cacheDir)
                var renamed = false
                try {
                    val copied = try {
                        val input = context.contentResolver.openInputStream(item.contentUri.toUri())
                            ?: throw IllegalStateException("Source stream unavailable")
                        val written = input.use { stream ->
                            FileOutputStream(tempFile).use { output ->
                                writeMotionSlice(stream, output, info.videoOffsetBytes, info.videoLengthBytes)
                            }
                        }
                        written == info.videoLengthBytes
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (!copied) {
                        return@withLock null
                    }
                    renamed = try {
                        Files.move(
                            tempFile.toPath(),
                            outFile.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE,
                        )
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        try {
                            Files.move(
                                tempFile.toPath(),
                                outFile.toPath(),
                                StandardCopyOption.REPLACE_EXISTING,
                            )
                            true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                    }
                    if (!renamed) {
                        return@withLock null
                    }
                    pruneMotionPreviewCache(cacheDir, keepFile = outFile)
                    outFile
                } finally {
                    if (!renamed) {
                        tempFile.delete()
                    }
                }
            }
        }

    suspend fun exportVideoToGallery(item: MediaItem, info: MotionPhotoInfo): Uri? =
        withContext(dispatchers.io) {
            val baseName = item.displayName.substringBeforeLast('.').ifBlank { "motion_${item.id}" }
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${baseName}_motion.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, MediaStoreExportHelper.QING_EXPORT_RELATIVE_PATH)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            val ok = try {
                val input = resolver.openInputStream(item.contentUri.toUri())
                    ?: throw IllegalStateException("Source stream unavailable")
                // Open the destination inside input.use so a failed/null output
                // stream still closes the source.
                val written = input.use { source ->
                    val output = resolver.openOutputStream(insertedUri)
                        ?: throw IllegalStateException("Destination stream unavailable")
                    output.use { destination ->
                        writeMotionSlice(source, destination, info.videoOffsetBytes, info.videoLengthBytes)
                    }
                }
                if (written != info.videoLengthBytes) {
                    throw IllegalStateException(
                        "Incomplete motion video export: $written/${info.videoLengthBytes} bytes",
                    )
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                val updated = resolver.update(insertedUri, values, null, null)
                if (updated <= 0) {
                    throw IllegalStateException("Failed to publish motion video export")
                }
                true
            } catch (ce: CancellationException) {
                withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
                throw ce
            } catch (_: Exception) {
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
                put(MediaStore.Images.Media.RELATIVE_PATH, MediaStoreExportHelper.QING_EXPORT_RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            var published = false
            try {
                val input = resolver.openInputStream(item.contentUri.toUri())
                    ?: throw IllegalStateException("Source stream unavailable")
                // Open the destination inside input.use so a failed/null output
                // stream still closes the source.
                val written = input.use { source ->
                    val output = resolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Destination stream unavailable")
                    output.use { destination ->
                        writeMotionPrefix(source, destination, info.videoOffsetBytes)
                    }
                }
                if (written != info.videoOffsetBytes) {
                    throw IllegalStateException(
                        "Incomplete still export: $written/${info.videoOffsetBytes} bytes",
                    )
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                val updated = resolver.update(uri, values, null, null)
                if (updated <= 0) {
                    throw IllegalStateException("Failed to publish still export")
                }
                published = true
                return@withContext uri
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                return@withContext null
            } finally {
                if (!published) {
                    withContext(NonCancellable) { runCatching { resolver.delete(uri, null, null) } }
                }
            }
        }

        // Otherwise extract frame from embedded MP4 via MediaMetadataRetriever
        val previewFile = extractPreviewVideoFile(item, info) ?: return@withContext null
        val retriever = MediaMetadataRetriever()
        var bitmap: Bitmap? = null
        var uri: Uri? = null
        var published = false
        try {
            retriever.setDataSource(previewFile.absolutePath)
            val extracted = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            bitmap = extracted

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "${baseName}_frame.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, MediaStoreExportHelper.QING_EXPORT_RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            uri = insertedUri

            val output = resolver.openOutputStream(insertedUri)
                ?: throw IllegalStateException("Destination stream unavailable")
            val counting = CountingOutputStream(output)
            val compressed = counting.use { out ->
                extracted.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (!compressed || counting.bytesWritten <= 0L) {
                throw IllegalStateException("Still frame encoding wrote no bytes")
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            val updated = resolver.update(insertedUri, values, null, null)
            if (updated <= 0) {
                throw IllegalStateException("Failed to publish still frame export")
            }
            published = true
            insertedUri
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            runCatching { retriever.release() }
            bitmap?.let { if (!it.isRecycled) it.recycle() }
            val pendingUri = uri
            if (!published && pendingUri != null) {
                withContext(NonCancellable) { runCatching { resolver.delete(pendingUri, null, null) } }
            }
        }
    }

}

/**
 * Copies the bounded slice `source[offset, offset + length)` through [block].
 */
internal fun copySliceToStream(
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

/**
 * Writes the bounded motion-video slice from [input] to [output], returning the
 * number of bytes written. A null stream or a slice that yields no bytes is a
 * hard failure so callers never publish a zero-byte entry as a success.
 */
internal fun writeMotionSlice(
    input: InputStream?,
    output: OutputStream?,
    offset: Long,
    length: Long,
): Long {
    val source = input ?: throw IllegalStateException("Source stream unavailable")
    val destination = output ?: throw IllegalStateException("Destination stream unavailable")
    var written = 0L
    copySliceToStream(source, offset, length) { slice ->
        written = slice.copyTo(destination)
    }
    if (written <= 0L) throw IllegalStateException("No motion video bytes were written")
    return written
}

/** Copies the first [length] bytes of [input] to [output]; returns the byte count. */
internal fun copyPrefixToStream(input: InputStream, output: OutputStream, length: Long): Long {
    val buf = ByteArray(16 * 1024)
    var remaining = length
    var written = 0L
    while (remaining > 0L) {
        val toRead = minOf(buf.size.toLong(), remaining).toInt()
        val read = input.read(buf, 0, toRead)
        if (read <= 0) break
        output.write(buf, 0, read)
        written += read
        remaining -= read
    }
    return written
}

/**
 * Still-image counterpart of [writeMotionSlice]: null streams and zero-byte
 * outputs throw instead of being treated as a successful export.
 */
internal fun writeMotionPrefix(
    input: InputStream?,
    output: OutputStream?,
    length: Long,
): Long {
    val source = input ?: throw IllegalStateException("Source stream unavailable")
    val destination = output ?: throw IllegalStateException("Destination stream unavailable")
    val written = copyPrefixToStream(source, destination, length)
    if (written <= 0L) throw IllegalStateException("No still image bytes were written")
    return written
}

/** Output stream wrapper counting the bytes that pass through it. */
internal class CountingOutputStream(
    private val delegate: OutputStream,
) : OutputStream() {
    var bytesWritten: Long = 0L
        private set

    override fun write(b: Int) {
        delegate.write(b)
        bytesWritten++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        delegate.write(b, off, len)
        bytesWritten += len
    }

    override fun flush() {
        delegate.flush()
    }

    override fun close() {
        delegate.close()
    }
}

/** Largest JPEG the motion-photo probe will inspect. */
internal const val MAX_MOTION_PROBE_BYTES = 64L * 1024L * 1024L

/** Serializes extraction and eviction on the shared `motion_preview` cache directory. */
private val motionPreviewCacheLock = ReentrantLock()

/** Bounds on the extracted motion-preview cache; see [pruneMotionPreviewCache]. */
internal const val MAX_MOTION_PREVIEW_FILES = 32
internal const val MAX_MOTION_PREVIEW_BYTES = 256L * 1024L * 1024L
internal const val MAX_MOTION_PREVIEW_TMP_AGE_MS = 10L * 60L * 1000L

/**
 * Keeps the motion-preview cache bounded in both count and total bytes, and
 * removes orphaned `.tmp` files older than [maxTmpAgeMs].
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
    nowMs: Long = System.currentTimeMillis(),
    maxTmpAgeMs: Long = MAX_MOTION_PREVIEW_TMP_AGE_MS,
) {
    val allFiles = cacheDir.listFiles() ?: return
    for (file in allFiles) {
        if (file.isFile &&
            file.name.startsWith("motion_") &&
            file.name.endsWith(".tmp", ignoreCase = true)
        ) {
            if (nowMs - file.lastModified() >= maxTmpAgeMs) {
                file.delete()
            }
        }
    }
    val candidates = allFiles
        .filter { file ->
            file.isFile &&
                file.name.startsWith("motion_") &&
                file.name.endsWith(".mp4", ignoreCase = true)
        }
        .sortedByDescending { it.lastModified() }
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
