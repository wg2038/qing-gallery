package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Creates privacy-sanitized temporary share copies with GPS and device-identifying EXIF tags removed,
 * while preserving display orientation. Also builds FileProvider URIs for clipboard copy actions.
 */
object ExifStripper {

    private const val REENCODE_JPEG_QUALITY = 95
    private const val REENCODE_MAX_EDGE_PX = 4096
    private const val DEFAULT_VIDEO_BUFFER_SIZE = 1024 * 1024
    private const val MAX_VIDEO_SAMPLE_BUFFER_BYTES = 32 * 1024 * 1024

    private val REENCODE_MIME_TYPES = setOf(
        "image/heic",
        "image/heif",
        "image/heic-sequence",
        "image/heif-sequence",
        "image/avif",
    )

    private val REENCODE_EXTENSIONS = setOf("heic", "heif", "hif", "avif")

    internal val SENSITIVE_EXIF_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LONGITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_DEST_BEARING,
        ExifInterface.TAG_GPS_DEST_BEARING_REF,
        ExifInterface.TAG_GPS_DEST_DISTANCE,
        ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_GPS_SATELLITES,
        ExifInterface.TAG_GPS_STATUS,
        ExifInterface.TAG_GPS_MEASURE_MODE,
        ExifInterface.TAG_GPS_VERSION_ID,
        ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
        ExifInterface.TAG_GPS_DIFFERENTIAL,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SERIAL_NUMBER,
        ExifInterface.TAG_IMAGE_UNIQUE_ID,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_XMP,
        ExifInterface.TAG_MAKER_NOTE,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    )

    internal fun supportsMetadataStrip(item: MediaItem): Boolean = when (item.mediaType) {
        MediaType.IMAGE -> true
        MediaType.VIDEO -> true
    }

    internal fun requiresReencodeForExifStrip(mimeType: String, displayName: String): Boolean {
        if (mimeType.trim().lowercase() in REENCODE_MIME_TYPES) return true
        val dotIdx = displayName.lastIndexOf('.')
        if (dotIdx >= 0) {
            val ext = displayName.substring(dotIdx + 1).lowercase()
            if (ext in REENCODE_EXTENSIONS) return true
        }
        return false
    }

    internal fun toCleanJpegFileName(mediaId: Long, displayName: String): String {
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dotIdx = safeName.lastIndexOf('.')
        val baseName = if (dotIdx > 0) safeName.substring(0, dotIdx) else safeName
        return "clean_${mediaId}_${baseName}.jpg"
    }

    suspend fun createShareUri(
        context: Context,
        item: MediaItem,
        stripMetadata: Boolean,
        dispatchers: DispatcherProvider,
    ): Uri? = withContext(dispatchers.io) {
        try {
            createShareUriInternal(context, item, stripMetadata, dispatchers)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OutOfMemoryError) {
            // Huge images can exhaust the heap while decoding/re-encoding; fail the
            // share item cleanly instead of crashing the whole process.
            null
        }
    }

    private suspend fun createShareUriInternal(
        context: Context,
        item: MediaItem,
        stripMetadata: Boolean,
        dispatchers: DispatcherProvider,
    ): Uri? = withContext(dispatchers.io) {
        val sourceUri = item.contentUri.toUri()
        if (!stripMetadata) {
            return@withContext sourceUri
        }

        val cleanDir = File(context.cacheDir, "shared_clean").apply {
            mkdirs()
            // Purge stale temp files older than 2 hours
            val cutoff = System.currentTimeMillis() - 7_200_000L
            listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        }

        if (item.mediaType == MediaType.VIDEO) {
            return@withContext stripVideoMetadataToCache(
                context = context,
                cleanDir = cleanDir,
                item = item,
                sourceUri = sourceUri,
            )
        }

        if (item.isAnimatedOrGif) {
            return@withContext stripGifMetadataToCache(
                context = context,
                cleanDir = cleanDir,
                item = item,
                sourceUri = sourceUri,
            )
        }

        if (!supportsMetadataStrip(item)) {
            return@withContext null
        }

        if (item.isRaw || requiresReencodeForExifStrip(item.mimeType, item.displayName)) {
            return@withContext reencodeCleanJpegShareUri(
                context = context,
                cleanDir = cleanDir,
                item = item,
                sourceUri = sourceUri,
                uncleanedTempFile = null,
            )
        }

        val rawExt = item.displayName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
            .filter { it.isLetterOrDigit() }
        val ext = rawExt.ifEmpty {
            when (item.mimeType.trim().lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
        }
        // A fresh temp file per share avoids two concurrent shares of the same
        // photo truncating/overwriting each other's copy mid-flight.
        val destFile = copyUriToTempFile(
            context = context,
            sourceUri = sourceUri,
            cleanDir = cleanDir,
            mediaId = item.id,
            ext = ext,
        ) ?: return@withContext null

        // Lossless, segment-level stripping by container format. ExifInterface
        // saveAttributes() alone only rewrites APP1 EXIF: it leaves behind APP1
        // XMP, APP13 IPTC, COM comments, IFD1 thumbnails (JPEG), tEXt/iTXt/zTXt
        // chunks (PNG) and EXIF/XMP RIFF chunks (WebP), plus any bytes appended
        // after EOI/IEND. Only share the in-place copy when the segment-level
        // pass proves it clean; otherwise fall through to the JPEG re-encode
        // rather than sharing an unproven copy with metadata intact.
        val (containerExt, strippedLosslessly) = when {
            hasJpegMagic(destFile) -> "jpg" to stripJpegNonImageSegments(destFile)
            hasPngMagic(destFile) -> "png" to stripPngMetadataChunks(destFile)
            hasWebpMagic(destFile) -> "webp" to stripWebpMetadataChunks(destFile)
            else -> ext to false
        }
        if (strippedLosslessly) {
            val finalFile = alignCleanFileExtension(
                cleanDir = cleanDir,
                mediaId = item.id,
                sourceFile = destFile,
                currentExt = ext,
                targetExt = containerExt,
            )
            return@withContext fileProviderUriOrDelete(context, finalFile)
        }

        // Segment-level stripping failed or the format cannot be stripped
        // safely (e.g. animated WebP): fall back to clean JPEG re-encoding
        // and purge the uncleaned copy.
        reencodeCleanJpegShareUri(
            context = context,
            cleanDir = cleanDir,
            item = item,
            sourceUri = sourceUri,
            uncleanedTempFile = destFile,
        )
    }

    /** Aligned share payload: mime-adjusted [items] with the exact [uris] to send for them. */
    data class SharePreparation(
        val items: List<MediaItem>,
        val uris: List<Uri>,
    )

    /**
     * Prepares share URIs for a whole selection in one place so every entry
     * point honors the same privacy switch. With stripping enabled, each item
     * goes through [createShareUri] on the IO dispatcher; items whose clean
     * copy cannot be produced are dropped instead of being shared with their
     * metadata intact. HEIC/HEIF items re-encoded to JPEG get an adjusted
     * `image/jpeg` mime type so chooser intents advertise the right type.
     * With stripping disabled the original content URIs pass through.
     */
    suspend fun prepareShareSelection(
        context: Context,
        items: List<MediaItem>,
        stripExifOnShare: Boolean,
        dispatchers: DispatcherProvider,
    ): SharePreparation = withContext(dispatchers.io) {
        if (!stripExifOnShare) {
            return@withContext SharePreparation(
                items = items,
                uris = items.map { it.contentUri.toUri() },
            )
        }
        val preparedItems = mutableListOf<MediaItem>()
        val preparedUris = mutableListOf<Uri>()
        for (item in items) {
            val uri = createShareUri(
                context = context,
                item = item,
                stripMetadata = true,
                dispatchers = dispatchers,
            ) ?: continue
            preparedItems += shareItemWithAdjustedMime(item, uri)
            preparedUris += uri
        }
        SharePreparation(items = preparedItems, uris = preparedUris)
    }

    /**
     * A stripped copy that lands in a `.jpg` file (HEIC/HEIF/RAW re-encode) or
     * `.mp4` file (video remux) must advertise the output container's MIME type.
     */
    internal fun shareItemWithAdjustedMime(item: MediaItem, uri: Uri): MediaItem {
        val segment = uri.lastPathSegment ?: return item
        val targetMime = when {
            segment.endsWith(".jpg", ignoreCase = true) -> "image/jpeg"
            segment.endsWith(".png", ignoreCase = true) -> "image/png"
            segment.endsWith(".webp", ignoreCase = true) -> "image/webp"
            segment.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
            else -> null
        } ?: return item
        return if (!item.mimeType.equals(targetMime, ignoreCase = true)) {
            item.copy(mimeType = targetMime)
        } else {
            item
        }
    }

    private suspend fun reencodeCleanJpegShareUri(
        context: Context,
        cleanDir: File,
        item: MediaItem,
        sourceUri: Uri,
        uncleanedTempFile: File?,
    ): Uri? {
        val bitmap = try {
            decodeOrientedForReencode(context, sourceUri, uncleanedTempFile, item.isRaw)
        } finally {
            // Never retain an unstripped copy on disk regardless of decode outcome.
            uncleanedTempFile?.delete()
        } ?: return null

        val jpegFile = try {
            File.createTempFile("clean_${item.id}_", ".jpg", cleanDir)
        } catch (_: IOException) {
            bitmap.recycle()
            return null
        } catch (_: RuntimeException) {
            bitmap.recycle()
            return null
        }
        val encoded = try {
            FileOutputStream(jpegFile).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, REENCODE_JPEG_QUALITY, out)) {
                    "JPEG re-encode compression failed"
                }
                out.flush()
            }
            jpegFile.exists() && jpegFile.length() > 0L
        } catch (ce: CancellationException) {
            jpegFile.delete()
            throw ce
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        } finally {
            bitmap.recycle()
        }

        if (!encoded) {
            jpegFile.delete()
            return null
        }
        return fileProviderUriOrDelete(context, jpegFile)
    }

    /**
     * Remuxes video and audio tracks from [sourceUri] into a fresh MP4 file in
     * [cleanDir], preserving display orientation while omitting container-level
     * ISO-6709 GPS and metadata atoms. Returns `null` on any failure so callers
     * never leak the unstripped source URI when metadata stripping is enabled.
     */
    private suspend fun stripVideoMetadataToCache(
        context: Context,
        cleanDir: File,
        item: MediaItem,
        sourceUri: Uri,
    ): Uri? {
        val destFile = try {
            File.createTempFile("clean_${item.id}_", ".mp4", cleanDir)
        } catch (_: IOException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }

        val rotation = readVideoRotationDegrees(context, sourceUri)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var remuxed = false
        try {
            extractor.setDataSource(context, sourceUri, null)
            val createdMuxer = MediaMuxer(
                destFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            )
            muxer = createdMuxer
            if (rotation == 90 || rotation == 180 || rotation == 270) {
                createdMuxer.setOrientationHint(rotation)
            }

            val trackIndexMap = HashMap<Int, Int>()
            var hasVideoTrack = false
            var maxInputSize = 0
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                val isVideo = mime.startsWith("video/")
                if (!isVideo && !mime.startsWith("audio/")) continue
                val muxerTrack = runCatching { createdMuxer.addTrack(format) }.getOrNull() ?: continue
                trackIndexMap[index] = muxerTrack
                if (isVideo) hasVideoTrack = true
                extractor.selectTrack(index)
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxInputSize = max(maxInputSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
            }

            if (hasVideoTrack && trackIndexMap.isNotEmpty()) {
                createdMuxer.start()
                muxerStarted = true
                val bufferSize = maxInputSize.coerceIn(DEFAULT_VIDEO_BUFFER_SIZE, MAX_VIDEO_SAMPLE_BUFFER_BYTES)
                var buffer = ByteBuffer.allocate(bufferSize)
                val bufferInfo = MediaCodec.BufferInfo()
                var sampleCount = 0
                var aborted = false
                var ptsOffsetUs: Long? = null
                while (true) {
                    if ((sampleCount++ and 0xFF) == 0) {
                        currentCoroutineContext().ensureActive()
                    }
                    val expectedSampleSize = extractor.sampleSize
                    if (expectedSampleSize > MAX_VIDEO_SAMPLE_BUFFER_BYTES) {
                        aborted = true
                        break
                    }
                    if (expectedSampleSize > buffer.capacity()) {
                        buffer = ByteBuffer.allocate(expectedSampleSize.toInt())
                    }
                    buffer.clear()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    val destTrack = trackIndexMap[extractor.sampleTrackIndex]
                    if (destTrack != null) {
                        val sampleTime = extractor.sampleTime
                        if (ptsOffsetUs == null) {
                            ptsOffsetUs = if (sampleTime < 0L) -sampleTime else 0L
                        }
                        val shiftedPts = (sampleTime + ptsOffsetUs).coerceAtLeast(0L)
                        bufferInfo.offset = 0
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = shiftedPts
                        var flags = 0
                        val sampleFlags = extractor.sampleFlags
                        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                        }
                        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                            flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                        }
                        bufferInfo.flags = flags
                        createdMuxer.writeSampleData(destTrack, buffer, bufferInfo)
                    }
                    if (!extractor.advance()) break
                }
                if (!aborted) {
                    createdMuxer.stop()
                    muxerStarted = false
                    remuxed = destFile.exists() && destFile.length() > 0L
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            remuxed = false
        } catch (_: RuntimeException) {
            remuxed = false
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            if (!remuxed) {
                destFile.delete()
            }
        }

        if (!remuxed) {
            return null
        }
        return fileProviderUriOrDelete(context, destFile)
    }

    private fun readVideoRotationDegrees(context: Context, sourceUri: Uri): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, sourceUri)
            val raw = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
            ((raw % 360) + 360) % 360
        } catch (_: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun decodeOrientedForReencode(
        context: Context,
        sourceUri: Uri,
        tempFile: File?,
        isRaw: Boolean = false,
    ): Bitmap? {
        val imageDecoderBitmap = try {
            val source = if (tempFile != null && tempFile.exists()) {
                ImageDecoder.createSource(tempFile)
            } else {
                ImageDecoder.createSource(context.contentResolver, sourceUri)
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sample = calculateSample(info.size.width, info.size.height, REENCODE_MAX_EDGE_PX)
                if (sample > 1) {
                    decoder.setTargetSampleSize(sample)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        if (imageDecoderBitmap != null) return imageDecoderBitmap

        val exportedBitmap = try {
            MediaStoreExportHelper.loadOrientedBitmap(
                context = context,
                uri = sourceUri,
                maxEdgePx = REENCODE_MAX_EDGE_PX,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        if (exportedBitmap != null || !isRaw) return exportedBitmap

        return decodeRawFallback(context, sourceUri)
    }

    private fun decodeRawFallback(context: Context, sourceUri: Uri): Bitmap? {
        var rotationDegrees = 0
        var isFlipped = false
        val exifThumb = try {
            context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                val exif = ExifInterface(stream)
                rotationDegrees = exif.rotationDegrees
                isFlipped = exif.isFlipped
                exif.thumbnailBitmap
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        if (exifThumb != null) {
            return applyExifOrientation(exifThumb, rotationDegrees, isFlipped)
        }

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateSample(bounds.outWidth, bounds.outHeight, REENCODE_MAX_EDGE_PX)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return null
            applyExifOrientation(decoded, rotationDegrees, isFlipped)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun applyExifOrientation(
        bitmap: Bitmap,
        rotationDegrees: Int,
        isFlipped: Boolean,
    ): Bitmap {
        if (rotationDegrees == 0 && !isFlipped) return bitmap
        val matrix = Matrix().apply {
            if (isFlipped) postScale(-1f, 1f)
            if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
        }
        val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (oriented !== bitmap) bitmap.recycle()
        return oriented
    }

    private fun calculateSample(srcW: Int, srcH: Int, maxEdgePx: Int): Int {
        var sample = 1
        while (max(srcW / sample, srcH / sample) > maxEdgePx) {
            sample *= 2
        }
        return sample
    }

    private fun copyUriToTempFile(
        context: Context,
        sourceUri: Uri,
        cleanDir: File,
        mediaId: Long,
        ext: String,
    ): File? {
        val destFile = try {
            File.createTempFile("clean_${mediaId}_", ".$ext", cleanDir)
        } catch (_: IOException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }

        val copied = try {
            val input = context.contentResolver.openInputStream(sourceUri)
            if (input == null) {
                false
            } else {
                input.use { stream ->
                    FileOutputStream(destFile).use { output ->
                        stream.copyTo(output)
                        output.flush()
                    }
                }
                destFile.exists() && destFile.length() > 0L
            }
        } catch (ce: CancellationException) {
            destFile.delete()
            throw ce
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }

        if (!copied) {
            destFile.delete()
            return null
        }
        return destFile
    }

    private fun stripGifMetadataToCache(
        context: Context,
        cleanDir: File,
        item: MediaItem,
        sourceUri: Uri,
    ): Uri? {
        val destFile = copyUriToTempFile(
            context = context,
            sourceUri = sourceUri,
            cleanDir = cleanDir,
            mediaId = item.id,
            ext = "gif",
        ) ?: return null
        if (!hasGifMagic(destFile) || !stripGifMetadataExtensions(destFile)) {
            destFile.delete()
            return null
        }
        return fileProviderUriOrDelete(context, destFile)
    }

    internal fun hasGifMagic(file: File): Boolean = try {
        file.inputStream().use { input ->
            val header = ByteArray(6)
            if (!readFully(input, header)) return false
            val magic = String(header, Charsets.US_ASCII)
            magic == "GIF87a" || magic == "GIF89a"
        }
    } catch (_: Exception) {
        false
    }

    internal fun hasJpegMagic(file: File): Boolean = try {
        file.inputStream().use { input -> input.read() == 0xFF && input.read() == 0xD8 }
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    internal fun hasPngMagic(file: File): Boolean = try {
        file.inputStream().use { input ->
            val signature = ByteArray(8)
            readFully(input, signature) && signature.contentEquals(
                byteArrayOf(
                    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                ),
            )
        }
    } catch (_: Exception) {
        false
    }

    internal fun hasWebpMagic(file: File): Boolean = try {
        file.inputStream().use { input ->
            val header = ByteArray(12)
            readFully(input, header) &&
                String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 4, Charsets.US_ASCII) == "WEBP"
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Losslessly rewrites [file] keeping only image-bearing JPEG segments.
     *
     * Retained: SOI, SOF*, DHT, DQT, DRI, APP0, APP2 segments that start with
     * `ICC_PROFILE\0`, and SOS entropy data through EOI. Everything else is
     * dropped, including every APP1 segment (EXIF — with any IFD1 thumbnail —
     * XMP and extended XMP), APP13 IPTC/Photoshop, COM comments and any other
     * APPn segment, plus any bytes after EOI (a Motion Photo's appended MP4).
     * When the original carried a non-trivial orientation, a minimal APP1
     * holding only that orientation tag is written back after SOI so the
     * picture still displays correctly. Returns false on any parse failure
     * so the caller can fall back to a clean re-encode.
     */
    internal fun stripJpegNonImageSegments(file: File): Boolean {
        if (!file.isFile) return false
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_UNDEFINED
        }
        val tempFile = try {
            File.createTempFile("strip_jpeg_", ".tmp", file.absoluteFile.parentFile)
        } catch (_: Exception) {
            return false
        }
        val sofMarkers = setOf(
            0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7,
            0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF,
        )
        val jfifPrefix = "JFIF\u0000".toByteArray(Charsets.US_ASCII)
        val iccPrefix = "ICC_PROFILE\u0000".toByteArray(Charsets.US_ASCII)
        val adobePrefix = "Adobe".toByteArray(Charsets.US_ASCII)
        fun shouldKeepSegment(marker: Int, payload: ByteArray): Boolean {
            if (marker in sofMarkers) return true
            return when (marker) {
                0xC4, 0xCC, 0xDB, 0xDD -> true
                0xE0 -> payload.size == 14 &&
                    jfifPrefix.indices.all { index -> payload[index] == jfifPrefix[index] } &&
                    payload[12] == 0.toByte() &&
                    payload[13] == 0.toByte()
                0xE2 -> payload.size >= iccPrefix.size &&
                    iccPrefix.indices.all { index -> payload[index] == iccPrefix[index] }
                0xEE -> payload.size == 12 &&
                    adobePrefix.indices.all { index -> payload[index] == adobePrefix[index] }
                else -> false
            }
        }
        var succeeded = false
        try {
            file.inputStream().buffered().use { input ->
                FileOutputStream(tempFile).buffered(64 * 1024).use { output ->
                    fun readByte(): Int = input.read()
                    fun readMarker(): Int {
                        while (true) {
                            var byte = readByte()
                            while (byte >= 0 && byte != 0xFF) byte = readByte()
                            if (byte < 0) return -1
                            var marker = readByte()
                            while (marker == 0xFF) marker = readByte()
                            if (marker < 0) return -1
                            if (marker != 0x00) return marker
                        }
                    }
                    // Copies entropy bytes verbatim until the next real marker,
                    // honouring FF00 stuffing and FFD0-FFD7 restart markers.
                    // Does NOT emit the terminating 0xFF+marker pair so the
                    // main loop only writes markers for kept segments / EOI.
                    fun scanEntropyToNextMarker(): Int {
                        while (true) {
                            val byte = readByte()
                            if (byte < 0) return -1
                            if (byte != 0xFF) {
                                output.write(byte)
                                continue
                            }
                            var ffCount = 1
                            var marker = readByte()
                            while (marker == 0xFF) {
                                ffCount++
                                marker = readByte()
                            }
                            if (marker < 0) return -1
                            if (marker == 0x00 || marker in 0xD0..0xD7) {
                                repeat(ffCount) { output.write(0xFF) }
                                output.write(marker)
                                continue
                            }
                            return marker
                        }
                    }
                    if (readByte() != 0xFF || readByte() != 0xD8) return@use
                    output.write(0xFF)
                    output.write(0xD8)
                    if (orientation != ExifInterface.ORIENTATION_UNDEFINED &&
                        orientation != ExifInterface.ORIENTATION_NORMAL
                    ) {
                        output.write(minimalExifApp1Segment(orientation))
                    }
                    var pendingMarker = -1
                    var sawSof = false
                    var sawSos = false
                    var failed = false
                    var done = false
                    while (!done && !failed) {
                        val marker = if (pendingMarker >= 0) {
                            val next = pendingMarker
                            pendingMarker = -1
                            next
                        } else {
                            readMarker()
                        }
                        if (marker < 0) {
                            failed = true
                            break
                        }
                        if (marker == 0xD9) {
                            output.write(0xFF)
                            output.write(0xD9)
                            succeeded = sawSof && sawSos
                            done = true
                            break
                        }
                        if (marker == 0x01 || marker == 0xD8 || marker in 0xD0..0xD7) {
                            output.write(0xFF)
                            output.write(marker)
                            continue
                        }
                        val lengthHigh = readByte()
                        val lengthLow = readByte()
                        if (lengthHigh < 0 || lengthLow < 0) {
                            failed = true
                            break
                        }
                        val segmentLength = (lengthHigh shl 8) or lengthLow
                        if (segmentLength < 2) {
                            failed = true
                            break
                        }
                        if (marker == 0xDA) {
                            sawSos = true
                            output.write(0xFF)
                            output.write(marker)
                            output.write(lengthHigh)
                            output.write(lengthLow)
                            if (!copyExactly(input, output, (segmentLength - 2).toLong())) {
                                failed = true
                                break
                            }
                            val nextMarker = scanEntropyToNextMarker()
                            if (nextMarker < 0) {
                                failed = true
                                break
                            }
                            pendingMarker = nextMarker
                            continue
                        }
                        if (marker in sofMarkers) {
                            sawSof = true
                        }
                        val payload = ByteArray(segmentLength - 2)
                        if (!readFully(input, payload)) {
                            failed = true
                            break
                        }
                        if (shouldKeepSegment(marker, payload)) {
                            output.write(0xFF)
                            output.write(marker)
                            output.write(lengthHigh)
                            output.write(lengthLow)
                            output.write(payload)
                        }
                    }
                    if (failed) succeeded = false
                    output.flush()
                }
            }
        } catch (_: Exception) {
            succeeded = false
        }
        if (!succeeded) {
            tempFile.delete()
            return false
        }
        if (!replaceFileWith(tempFile, file)) {
            tempFile.delete()
            return false
        }
        return true
    }

    /**
     * Losslessly rewrites [file] keeping only critical PNG chunks (IHDR, PLTE,
     * IDAT, IEND) and colour/physical chunks (iCCP, sRGB, gAMA, cHRM, pHYs,
     * tRNS). All text/metadata chunks (eXIf, tEXt, iTXt, zTXt, tIME, ...) are
     * dropped, as is every byte after IEND. Returns false on any parse failure
     * so the caller can fall back to a clean re-encode.
     */
    internal fun stripPngMetadataChunks(file: File): Boolean {
        if (!file.isFile) return false
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_UNDEFINED
        }
        if (orientation != ExifInterface.ORIENTATION_UNDEFINED &&
            orientation != ExifInterface.ORIENTATION_NORMAL
        ) {
            return false
        }
        val tempFile = try {
            File.createTempFile("strip_png_", ".tmp", file.absoluteFile.parentFile)
        } catch (_: Exception) {
            return false
        }
        val pngSignature = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        val keepTypes = setOf(
            "IHDR", "PLTE", "IDAT", "IEND",
            "iCCP", "sRGB", "gAMA", "cHRM", "pHYs", "tRNS",
            "cICP", "mDCV", "cLLI",
        )
        val apngTypes = setOf("acTL", "fcTL", "fdAT")
        var succeeded = false
        try {
            file.inputStream().buffered().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val signature = ByteArray(8)
                    if (!readFully(input, signature) || !signature.contentEquals(pngSignature)) {
                        return@use
                    }
                    output.write(signature)
                    var sawIhdr = false
                    var sawIdat = false
                    var sawIend = false
                    var failed = false
                    while (!sawIend && !failed) {
                        val lengthBytes = ByteArray(4)
                        if (!readFully(input, lengthBytes)) {
                            failed = true
                            break
                        }
                        val dataLength =
                            ((lengthBytes[0].toInt() and 0xFF).toLong() shl 24) or
                                ((lengthBytes[1].toInt() and 0xFF).toLong() shl 16) or
                                ((lengthBytes[2].toInt() and 0xFF).toLong() shl 8) or
                                (lengthBytes[3].toInt() and 0xFF).toLong()
                        if (dataLength > Int.MAX_VALUE.toLong()) {
                            failed = true
                            break
                        }
                        val typeBytes = ByteArray(4)
                        if (!readFully(input, typeBytes)) {
                            failed = true
                            break
                        }
                        val type = String(typeBytes, Charsets.US_ASCII)
                        if (type in apngTypes) {
                            failed = true
                            break
                        }
                        if (type == "IHDR") sawIhdr = true
                        if (type == "IDAT") sawIdat = true
                        val crcBytes = ByteArray(4)
                        if (type in keepTypes) {
                            output.write(lengthBytes)
                            output.write(typeBytes)
                            if (!copyExactly(input, output, dataLength) ||
                                !readFully(input, crcBytes)
                            ) {
                                failed = true
                                break
                            }
                            output.write(crcBytes)
                        } else {
                            if (!skipExactly(input, dataLength) || !readFully(input, crcBytes)) {
                                failed = true
                                break
                            }
                        }
                        if (type == "IEND") sawIend = true
                    }
                    succeeded = sawIhdr && sawIdat && sawIend && !failed
                }
            }
        } catch (_: Exception) {
            succeeded = false
        }
        if (!succeeded) {
            tempFile.delete()
            return false
        }
        if (!replaceFileWith(tempFile, file)) {
            tempFile.delete()
            return false
        }
        return true
    }

    /**
     * Losslessly rewrites a static WebP [file] dropping its EXIF and `XMP `
     * RIFF chunks, recomputing the RIFF total length and clearing the
     * EXIF/XMP bits in the VP8X flags byte. Animated WebP (ANIM/ANMF or the
     * VP8X animation bit) is refused so the caller falls back to re-encoding,
     * since frame-level metadata inside ANMF chunks cannot be proven clean
     * by top-level filtering alone.
     */
    internal fun stripWebpMetadataChunks(file: File): Boolean {
        if (!file.isFile) return false
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_UNDEFINED
        }
        if (orientation != ExifInterface.ORIENTATION_UNDEFINED &&
            orientation != ExifInterface.ORIENTATION_NORMAL
        ) {
            return false
        }
        val tempFile = try {
            File.createTempFile("strip_webp_", ".tmp", file.absoluteFile.parentFile)
        } catch (_: Exception) {
            return false
        }
        val keepTypes = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ICCP")
        var succeeded = false
        try {
            file.inputStream().buffered().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val header = ByteArray(12)
                    if (!readFully(input, header) ||
                        String(header, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                        String(header, 8, 4, Charsets.US_ASCII) != "WEBP"
                    ) {
                        return@use
                    }
                    val declaredRiffSize =
                        (header[4].toInt() and 0xFF).toLong() or
                            ((header[5].toInt() and 0xFF).toLong() shl 8) or
                            ((header[6].toInt() and 0xFF).toLong() shl 16) or
                            ((header[7].toInt() and 0xFF).toLong() shl 24)
                    if (declaredRiffSize < 4L) {
                        return@use
                    }
                    val riffEndOffset = minOf(8L + declaredRiffSize, file.length())
                    var bytesRead = 12L
                    // RIFF size is patched to the rewritten length after the copy.
                    output.write(header)
                    var sawImageChunk = false
                    var failed = false
                    while (!failed && bytesRead < riffEndOffset) {
                        if (riffEndOffset - bytesRead < 8L) {
                            failed = true
                            break
                        }
                        val typeBytes = ByteArray(4)
                        val sizeBytes = ByteArray(4)
                        if (!readFully(input, typeBytes) || !readFully(input, sizeBytes)) {
                            failed = true
                            break
                        }
                        bytesRead += 8L
                        val chunkSize =
                            (sizeBytes[0].toInt() and 0xFF).toLong() or
                                ((sizeBytes[1].toInt() and 0xFF).toLong() shl 8) or
                                ((sizeBytes[2].toInt() and 0xFF).toLong() shl 16) or
                                ((sizeBytes[3].toInt() and 0xFF).toLong() shl 24)
                        val paddedSize = chunkSize + (chunkSize and 1L)
                        if (paddedSize > riffEndOffset - bytesRead) {
                            failed = true
                            break
                        }
                        val type = String(typeBytes, Charsets.US_ASCII)
                        when (type) {
                            "ANIM", "ANMF" -> failed = true
                            "VP8X" -> {
                                if (chunkSize != 10L) {
                                    failed = true
                                    break
                                }
                                val payload = ByteArray(10)
                                if (!readFully(input, payload)) {
                                    failed = true
                                    break
                                }
                                // Refuse animated files; clear EXIF/XMP flags.
                                if ((payload[0].toInt() and 0x02) != 0) {
                                    failed = true
                                    break
                                }
                                payload[0] = (payload[0].toInt() and 0xF3).toByte()
                                output.write(typeBytes)
                                output.write(sizeBytes)
                                output.write(payload)
                            }
                            in keepTypes -> {
                                if (type == "VP8 " || type == "VP8L") sawImageChunk = true
                                output.write(typeBytes)
                                output.write(sizeBytes)
                                if (!copyExactly(input, output, paddedSize)) failed = true
                            }
                            else -> {
                                if (!skipExactly(input, paddedSize)) failed = true
                            }
                        }
                        bytesRead += paddedSize
                    }
                    succeeded = !failed && sawImageChunk
                }
            }
            if (succeeded) {
                val riffSize = (tempFile.length() - 8L).toInt()
                RandomAccessFile(tempFile, "rw").use { randomAccess ->
                    randomAccess.seek(4L)
                    randomAccess.write(riffSize)
                    randomAccess.write(riffSize ushr 8)
                    randomAccess.write(riffSize ushr 16)
                    randomAccess.write(riffSize ushr 24)
                }
            }
        } catch (_: Exception) {
            succeeded = false
        }
        if (!succeeded) {
            tempFile.delete()
            return false
        }
        if (!replaceFileWith(tempFile, file)) {
            tempFile.delete()
            return false
        }
        return true
    }

    /**
     * Losslessly rewrites a GIF87a/GIF89a [file], preserving screen descriptors,
     * color tables, animation loop extensions (`NETSCAPE2.0`), graphic control
     * extensions, and all image frames while stripping Comment Extensions
     * (`0x21 0xFE`), XMP Application Extensions (`0x21 0xFF` with `XMP DataXMP`),
     * and any trailing bytes after the GIF Trailer (`0x3B`).
     */
    internal fun stripGifMetadataExtensions(file: File): Boolean {
        if (!file.isFile) return false
        val tempFile = try {
            File.createTempFile("strip_gif_", ".tmp", file.absoluteFile.parentFile)
        } catch (_: Exception) {
            return false
        }
        val xmpAppId = "XMP DataXMP".toByteArray(Charsets.US_ASCII)
        var succeeded = false
        try {
            BufferedInputStream(file.inputStream()).use { input ->
                FileOutputStream(tempFile).buffered(64 * 1024).use { output ->
                    val header = ByteArray(6)
                    if (!readFully(input, header)) return@use
                    val magic = String(header, Charsets.US_ASCII)
                    if (magic != "GIF87a" && magic != "GIF89a") return@use
                    output.write(header)

                    val lsd = ByteArray(7)
                    if (!readFully(input, lsd)) return@use
                    output.write(lsd)
                    val packedLsd = lsd[4].toInt() and 0xFF
                    if ((packedLsd and 0x80) != 0) {
                        val gctSize = 3 * (1 shl ((packedLsd and 0x07) + 1))
                        if (!copyExactly(input, output, gctSize.toLong())) return@use
                    }

                    var sawImageDescriptor = false
                    var sawTrailer = false
                    var failed = false
                    while (!sawTrailer && !failed) {
                        val introducer = input.read()
                        if (introducer < 0) {
                            failed = true
                            break
                        }
                        when (introducer) {
                            0x3B -> {
                                output.write(0x3B)
                                sawTrailer = true
                            }
                            0x2C -> {
                                sawImageDescriptor = true
                                output.write(0x2C)
                                val imageDesc = ByteArray(9)
                                if (!readFully(input, imageDesc)) {
                                    failed = true
                                    break
                                }
                                output.write(imageDesc)
                                val packedImg = imageDesc[8].toInt() and 0xFF
                                if ((packedImg and 0x80) != 0) {
                                    val lctSize = 3 * (1 shl ((packedImg and 0x07) + 1))
                                    if (!copyExactly(input, output, lctSize.toLong())) {
                                        failed = true
                                        break
                                    }
                                }
                                val lzwMinCodeSize = input.read()
                                if (lzwMinCodeSize < 0) {
                                    failed = true
                                    break
                                }
                                output.write(lzwMinCodeSize)
                                if (!copyGifSubBlocks(input, output)) {
                                    failed = true
                                    break
                                }
                            }
                            0x21 -> {
                                val label = input.read()
                                if (label < 0) {
                                    failed = true
                                    break
                                }
                                when (label) {
                                    0xFE -> {
                                        if (!skipGifSubBlocks(input)) {
                                            failed = true
                                            break
                                        }
                                    }
                                    0xFF -> {
                                        val blockSize = input.read()
                                        if (blockSize < 0) {
                                            failed = true
                                            break
                                        }
                                        if (blockSize == 0) {
                                            output.write(0x21)
                                            output.write(0xFF)
                                            output.write(0)
                                        } else {
                                            val appHeader = ByteArray(blockSize)
                                            if (!readFully(input, appHeader)) {
                                                failed = true
                                                break
                                            }
                                            if (blockSize == 11 && appHeader.contentEquals(xmpAppId)) {
                                                if (!skipXmpGifPayload(input)) {
                                                    failed = true
                                                    break
                                                }
                                            } else {
                                                output.write(0x21)
                                                output.write(0xFF)
                                                output.write(blockSize)
                                                output.write(appHeader)
                                                if (!copyGifSubBlocks(input, output)) {
                                                    failed = true
                                                    break
                                                }
                                            }
                                        }
                                    }
                                    else -> {
                                        output.write(0x21)
                                        output.write(label)
                                        if (!copyGifSubBlocks(input, output)) {
                                            failed = true
                                            break
                                        }
                                    }
                                }
                            }
                            else -> {
                                failed = true
                                break
                            }
                        }
                    }
                    output.flush()
                    succeeded = !failed && sawTrailer && sawImageDescriptor
                }
            }
        } catch (_: Exception) {
            succeeded = false
        }
        if (!succeeded) {
            tempFile.delete()
            return false
        }
        if (!replaceFileWith(tempFile, file)) {
            tempFile.delete()
            return false
        }
        return true
    }

    private fun copyGifSubBlocks(input: InputStream, output: OutputStream): Boolean {
        while (true) {
            val size = input.read()
            if (size < 0) return false
            output.write(size)
            if (size == 0) return true
            if (!copyExactly(input, output, size.toLong())) return false
        }
    }

    private fun skipGifSubBlocks(input: InputStream): Boolean {
        while (true) {
            val size = input.read()
            if (size < 0) return false
            if (size == 0) return true
            if (!skipExactly(input, size.toLong())) return false
        }
    }

    private fun skipXmpGifPayload(input: BufferedInputStream): Boolean {
        var prev2 = -1
        var prev1 = -1
        while (true) {
            val size = input.read()
            if (size < 0) return false
            if (size == 0) {
                // Adobe XMP's 258-byte Magic Trailer ends with `0x02, 0x01, 0x00, 0x00`.
                // If sub-block skipping stopped on the first `0x00`, consume the trailing `0x00`.
                if (prev2 == 0x02 && prev1 == 0x01) {
                    input.mark(1)
                    if (input.read() != 0x00) {
                        input.reset()
                    }
                }
                return true
            }
            var remaining = size
            while (remaining > 0) {
                val b = input.read()
                if (b < 0) return false
                prev2 = prev1
                prev1 = b
                remaining--
            }
        }
    }

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun copyExactly(input: InputStream, output: OutputStream, count: Long): Boolean {
        val buffer = ByteArray(8192)
        var remaining = count
        while (remaining > 0L) {
            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read < 0) return false
            if (read == 0) {
                val single = input.read()
                if (single < 0) return false
                output.write(single)
                remaining--
                continue
            }
            output.write(buffer, 0, read)
            remaining -= read
        }
        return true
    }

    private fun skipExactly(input: InputStream, count: Long): Boolean {
        var remaining = count
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) return false
                remaining--
            }
        }
        return true
    }

    private fun replaceFileWith(tempFile: File, target: File): Boolean = try {
        if (tempFile.renameTo(target)) {
            true
        } else {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
            true
        }
    } catch (_: Exception) {
        false
    }

    /** Minimal APP1 EXIF segment carrying only the given orientation tag. */
    private fun minimalExifApp1Segment(orientation: Int): ByteArray {
        val tiff = byteArrayOf(
            0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00,
            0x01, 0x00,
            0x12, 0x01, 0x03, 0x00, 0x01, 0x00, 0x00, 0x00,
            orientation.toByte(), (orientation shr 8).toByte(), 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
        )
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiff
        val length = payload.size + 2
        return byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(),
            (length shr 8).toByte(), length.toByte(),
        ) + payload
    }

    /**
     * Walks the JPEG marker structure (segments are skipped by length, entropy
     * data is scanned honouring `FF00` stuffing and `FFD0`–`FFD7` restart
     * markers, progressive multi-scan files included) and returns the offset
     * just past the EOI marker, or -1 when [file] is not a well-formed JPEG.
     * Streaming: never holds more than the buffered reader's window.
     */
    internal fun findJpegEoiEndOffset(file: File): Long = try {
        file.inputStream().buffered().use { input ->
            var position = 0L

            fun readByte(): Int {
                val value = input.read()
                if (value >= 0) position++
                return value
            }

            fun skipBytes(count: Long): Boolean {
                var remaining = count
                while (remaining > 0L) {
                    val skipped = input.skip(remaining)
                    if (skipped > 0L) {
                        position += skipped
                        remaining -= skipped
                    } else {
                        if (readByte() < 0) return false
                        remaining--
                    }
                }
                return true
            }

            // Reads the marker byte following the next 0xFF prefix (0xFF fill
            // bytes are skipped; a stuffed 0xFF00 outside entropy data is not a
            // marker and the scan continues).
            fun readMarker(): Int {
                while (true) {
                    var byte = readByte()
                    while (byte >= 0 && byte != 0xFF) byte = readByte()
                    if (byte < 0) return -1
                    var marker = readByte()
                    while (marker == 0xFF) marker = readByte()
                    if (marker < 0) return -1
                    if (marker != 0x00) return marker
                }
            }

            // Scans entropy-coded data until the next real marker and returns
            // that marker byte. `FF00` is a stuffed data byte and `FFD0`–`FFD7`
            // are restart markers; neither ends the scan.
            fun scanEntropyToNextMarker(): Int {
                while (true) {
                    var byte = readByte()
                    if (byte < 0) return -1
                    if (byte != 0xFF) continue
                    var marker = readByte()
                    while (marker == 0xFF) marker = readByte()
                    if (marker < 0) return -1
                    if (marker == 0x00 || marker in 0xD0..0xD7) continue
                    return marker
                }
            }

            if (readByte() != 0xFF || readByte() != 0xD8) {
                return@use -1L
            }
            var marker = readMarker()
            while (marker >= 0) {
                when (marker) {
                    0xD9 -> return@use position
                    0x01, 0xD8, in 0xD0..0xD7 -> marker = readMarker()
                    else -> {
                        val lengthHigh = readByte()
                        val lengthLow = readByte()
                        if (lengthHigh < 0 || lengthLow < 0) return@use -1L
                        val segmentLength = (lengthHigh shl 8) or lengthLow
                        if (segmentLength < 2 || !skipBytes((segmentLength - 2).toLong())) {
                            return@use -1L
                        }
                        marker = if (marker == 0xDA) {
                            scanEntropyToNextMarker()
                        } else {
                            readMarker()
                        }
                    }
                }
            }
            -1L
        }
    } catch (_: IOException) {
        -1L
    } catch (_: RuntimeException) {
        -1L
    }

    private fun alignCleanFileExtension(
        cleanDir: File,
        mediaId: Long,
        sourceFile: File,
        currentExt: String,
        targetExt: String,
    ): File {
        if (currentExt.equals(targetExt, ignoreCase = true)) return sourceFile
        val renamed = try {
            File.createTempFile("clean_${mediaId}_", ".$targetExt", cleanDir)
        } catch (_: IOException) {
            return sourceFile
        }
        return if (sourceFile.renameTo(renamed)) {
            renamed
        } else {
            renamed.delete()
            sourceFile
        }
    }

    private fun fileProviderUriOrDelete(context: Context, file: File): Uri? =
        try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: RuntimeException) {
            file.delete()
            null
        }
}
