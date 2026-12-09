package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.max

/**
 * Creates privacy-sanitized temporary share copies with GPS and device-identifying EXIF tags removed,
 * while preserving display orientation. Also builds FileProvider URIs for clipboard copy actions.
 */
object ExifStripper {

    private const val REENCODE_JPEG_QUALITY = 95
    private const val REENCODE_MAX_EDGE_PX = 4096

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
        ExifInterface.TAG_XMP,
        ExifInterface.TAG_MAKER_NOTE,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    )

    internal fun supportsMetadataStrip(item: MediaItem): Boolean =
        item.mediaType == MediaType.IMAGE && !item.isAnimatedOrGif && !item.isRaw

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
        val sourceUri = item.contentUri.toUri()
        if (!stripMetadata || !supportsMetadataStrip(item)) {
            return@withContext sourceUri
        }

        val cleanDir = File(context.cacheDir, "shared_clean").apply {
            mkdirs()
            // Purge stale temp files older than 2 hours
            val cutoff = System.currentTimeMillis() - 7_200_000L
            listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        }

        if (requiresReencodeForExifStrip(item.mimeType, item.displayName)) {
            return@withContext reencodeCleanJpegShareUri(
                context = context,
                cleanDir = cleanDir,
                item = item,
                sourceUri = sourceUri,
                uncleanedTempFile = null,
            )
        }

        val safeName = item.displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(cleanDir, "clean_${item.id}_$safeName")

        val copied = try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            destFile.exists() && destFile.length() > 0L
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
            return@withContext null
        }

        val strippedInPlace = try {
            val exif = ExifInterface(destFile.absolutePath)
            val orientation = exif.getAttribute(ExifInterface.TAG_ORIENTATION)
            for (tag in SENSITIVE_EXIF_TAGS) {
                exif.setAttribute(tag, null)
            }
            if (orientation != null) {
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation)
            }
            exif.saveAttributes()
            true
        } catch (ce: CancellationException) {
            destFile.delete()
            throw ce
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }

        if (strippedInPlace) {
            // An in-place EXIF rewrite keeps every byte after the JPEG EOI marker,
            // which for a Motion Photo is the embedded MP4 together with its own
            // location metadata — the shared "clean" copy would still leak GPS.
            // Truncate JPEGs right after their EOI instead; if the end of the image
            // data cannot be located, fall through to the clean re-encode below
            // rather than sharing a copy that may carry the embedded video.
            if (!hasJpegMagic(destFile) || truncateJpegAfterEoi(destFile)) {
                return@withContext fileProviderUriOrDelete(context, destFile)
            }
        }

        // In-place EXIF rewrite failed (or the JPEG tail could not be cut safely):
        // fall back to clean JPEG re-encoding and purge the uncleaned copy.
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
     * A stripped copy that lands in a `.jpg` file (the HEIC/HEIF re-encode path)
     * must be advertised as `image/jpeg`, not the source's HEIC mime type.
     */
    internal fun shareItemWithAdjustedMime(item: MediaItem, uri: Uri): MediaItem =
        if (uri.lastPathSegment?.endsWith(".jpg", ignoreCase = true) == true &&
            !item.mimeType.equals("image/jpeg", ignoreCase = true)
        ) {
            item.copy(mimeType = "image/jpeg")
        } else {
            item
        }

    private suspend fun reencodeCleanJpegShareUri(
        context: Context,
        cleanDir: File,
        item: MediaItem,
        sourceUri: Uri,
        uncleanedTempFile: File?,
    ): Uri? {
        val bitmap = try {
            decodeOrientedForReencode(context, sourceUri, uncleanedTempFile)
        } finally {
            // Never retain an unstripped copy on disk regardless of decode outcome.
            uncleanedTempFile?.delete()
        } ?: return null

        val jpegFile = File(cleanDir, toCleanJpegFileName(item.id, item.displayName))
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

    private suspend fun decodeOrientedForReencode(
        context: Context,
        sourceUri: Uri,
        tempFile: File?,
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

        return try {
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
    }

    private fun calculateSample(srcW: Int, srcH: Int, maxEdgePx: Int): Int {
        var sample = 1
        while (max(srcW / sample, srcH / sample) > maxEdgePx) {
            sample *= 2
        }
        return sample
    }

    internal fun hasJpegMagic(file: File): Boolean = try {
        file.inputStream().use { input -> input.read() == 0xFF && input.read() == 0xD8 }
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    /**
     * Truncates [file] immediately after its JPEG EOI marker, dropping anything
     * appended to the still image (Motion Photo video, trailing junk). Returns
     * false when the image data end cannot be located, so the caller can fall
     * back to a clean re-encode instead of sharing an unproven copy.
     */
    private fun truncateJpegAfterEoi(file: File): Boolean {
        val eoiEnd = findJpegEoiEndOffset(file)
        if (eoiEnd < 0L) return false
        if (eoiEnd == file.length()) return true
        return try {
            RandomAccessFile(file, "rw").use { it.setLength(eoiEnd) }
            file.length() == eoiEnd
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }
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

    private fun fileProviderUriOrDelete(context: Context, file: File): Uri? =
        try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: RuntimeException) {
            file.delete()
            null
        }
}
