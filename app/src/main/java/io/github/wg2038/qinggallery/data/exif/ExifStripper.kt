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
import java.io.InputStream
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
        val destFile = File.createTempFile("clean_${item.id}_", ".$ext", cleanDir)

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
            return@withContext null
        }

        // Lossless, segment-level stripping by container format. ExifInterface
        // saveAttributes() alone only rewrites APP1 EXIF: it leaves behind APP1
        // XMP, APP13 IPTC, COM comments, IFD1 thumbnails (JPEG), tEXt/iTXt/zTXt
        // chunks (PNG) and EXIF/XMP RIFF chunks (WebP), plus any bytes appended
        // after EOI/IEND. Only share the in-place copy when the segment-level
        // pass proves it clean; otherwise fall through to the JPEG re-encode
        // rather than sharing an unproven copy with metadata intact.
        val strippedLosslessly = when {
            hasJpegMagic(destFile) -> stripJpegNonImageSegments(destFile)
            hasPngMagic(destFile) -> stripPngMetadataChunks(destFile)
            hasWebpMagic(destFile) -> stripWebpMetadataChunks(destFile)
            else -> false
        }
        if (strippedLosslessly) {
            return@withContext fileProviderUriOrDelete(context, destFile)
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
        val iccPrefix = "ICC_PROFILE\u0000".toByteArray(Charsets.US_ASCII)
        fun shouldKeepSegment(marker: Int, payload: ByteArray): Boolean {
            if (marker in sofMarkers) return true
            return when (marker) {
                0xE0, 0xC4, 0xDB, 0xDD -> true
                0xE2 -> payload.size >= iccPrefix.size &&
                    iccPrefix.indices.all { index -> payload[index] == iccPrefix[index] }
                else -> false
            }
        }
        var succeeded = false
        try {
            file.inputStream().buffered().use { input ->
                FileOutputStream(tempFile).use { output ->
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
                    // The terminating FF+marker pair is already written.
                    fun scanEntropyToNextMarker(): Int {
                        while (true) {
                            var byte = readByte()
                            if (byte < 0) return -1
                            output.write(byte)
                            if (byte != 0xFF) continue
                            var marker = readByte()
                            if (marker < 0) return -1
                            output.write(marker)
                            while (marker == 0xFF) {
                                marker = readByte()
                                if (marker < 0) return -1
                                output.write(marker)
                            }
                            if (marker == 0x00 || marker in 0xD0..0xD7) continue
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
                    var failed = false
                    var done = false
                    while (!done && !failed) {
                        val marker: Int
                        val alreadyWritten: Boolean
                        if (pendingMarker >= 0) {
                            marker = pendingMarker
                            alreadyWritten = true
                            pendingMarker = -1
                        } else {
                            marker = readMarker()
                            alreadyWritten = false
                        }
                        if (marker < 0) {
                            failed = true
                            break
                        }
                        if (marker == 0xD9) {
                            if (!alreadyWritten) {
                                output.write(0xFF)
                                output.write(0xD9)
                            }
                            succeeded = true
                            done = true
                            break
                        }
                        if (marker == 0x01 || marker == 0xD8 || marker in 0xD0..0xD7) {
                            if (!alreadyWritten) {
                                output.write(0xFF)
                                output.write(marker)
                            }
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
                            if (!alreadyWritten) {
                                output.write(0xFF)
                                output.write(marker)
                            }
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
                        val payload = ByteArray(segmentLength - 2)
                        if (!readFully(input, payload)) {
                            failed = true
                            break
                        }
                        if (shouldKeepSegment(marker, payload)) {
                            if (!alreadyWritten) {
                                output.write(0xFF)
                                output.write(marker)
                            }
                            output.write(lengthHigh)
                            output.write(lengthLow)
                            output.write(payload)
                        }
                    }
                    if (failed) succeeded = false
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
        )
        var succeeded = false
        try {
            file.inputStream().buffered().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val signature = ByteArray(8)
                    if (!readFully(input, signature) || !signature.contentEquals(pngSignature)) {
                        return@use
                    }
                    output.write(signature)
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
                    succeeded = sawIend && !failed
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
        val tempFile = try {
            File.createTempFile("strip_webp_", ".tmp", file.absoluteFile.parentFile)
        } catch (_: Exception) {
            return false
        }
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
                    // RIFF size is patched to the rewritten length after the copy.
                    output.write(header)
                    var sawImageChunk = false
                    var failed = false
                    while (!failed) {
                        val typeBytes = ByteArray(4)
                        var headerBytesRead = 0
                        while (headerBytesRead < 4) {
                            val read = input.read(typeBytes, headerBytesRead, 4 - headerBytesRead)
                            if (read < 0) break
                            headerBytesRead += read
                        }
                        if (headerBytesRead == 0) break
                        if (headerBytesRead < 4) {
                            failed = true
                            break
                        }
                        val sizeBytes = ByteArray(4)
                        if (!readFully(input, sizeBytes)) {
                            failed = true
                            break
                        }
                        val chunkSize =
                            (sizeBytes[0].toInt() and 0xFF).toLong() or
                                ((sizeBytes[1].toInt() and 0xFF).toLong() shl 8) or
                                ((sizeBytes[2].toInt() and 0xFF).toLong() shl 16) or
                                ((sizeBytes[3].toInt() and 0xFF).toLong() shl 24)
                        val paddedSize = chunkSize + (chunkSize and 1L)
                        val type = String(typeBytes, Charsets.US_ASCII)
                        when (type) {
                            "EXIF", "XMP " -> {
                                if (!skipExactly(input, paddedSize)) failed = true
                            }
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
                            else -> {
                                if (type == "VP8 " || type == "VP8L") sawImageChunk = true
                                output.write(typeBytes)
                                output.write(sizeBytes)
                                if (!copyExactly(input, output, paddedSize)) failed = true
                            }
                        }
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

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun copyExactly(input: InputStream, output: FileOutputStream, count: Long): Boolean {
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

    private fun fileProviderUriOrDelete(context: Context, file: File): Uri? =
        try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: RuntimeException) {
            file.delete()
            null
        }
}
