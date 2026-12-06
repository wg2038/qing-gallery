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
        if (!stripMetadata || item.mediaType != MediaType.IMAGE || item.isAnimatedOrGif || item.isRaw) {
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
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
            false
        }

        if (strippedInPlace) {
            return@withContext fileProviderUriOrDelete(context, destFile)
        }

        // In-place EXIF rewrite failed: fall back to clean JPEG re-encoding and purge uncleaned copy.
        reencodeCleanJpegShareUri(
            context = context,
            cleanDir = cleanDir,
            item = item,
            sourceUri = sourceUri,
            uncleanedTempFile = destFile,
        )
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
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
            null
        }
    }

    private fun calculateSample(srcW: Int, srcH: Int, maxEdgePx: Int): Int {
        var sample = 1
        while (max(srcW / (sample * 2), srcH / (sample * 2)) >= maxEdgePx) {
            sample *= 2
        }
        return sample
    }

    private fun fileProviderUriOrDelete(context: Context, file: File): Uri? =
        try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (ce: CancellationException) {
            file.delete()
            throw ce
        } catch (_: Throwable) {
            file.delete()
            null
        }

    suspend fun createClipboardImageUri(
        context: Context,
        item: MediaItem,
        dispatchers: DispatcherProvider,
    ): Uri? = withContext(dispatchers.io) {
        val clipDir = File(context.cacheDir, "clipboard_media").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val safeName = item.displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(clipDir, "clip_${item.id}_$safeName")
        val copied = try {
            context.contentResolver.openInputStream(item.contentUri.toUri())?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            }
            destFile.exists() && destFile.length() > 0L
        } catch (ce: CancellationException) {
            destFile.delete()
            throw ce
        } catch (_: Throwable) {
            false
        }
        if (!copied) {
            destFile.delete()
            return@withContext null
        }

        try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
        } catch (ce: CancellationException) {
            destFile.delete()
            throw ce
        } catch (_: Throwable) {
            destFile.delete()
            null
        }
    }
}
