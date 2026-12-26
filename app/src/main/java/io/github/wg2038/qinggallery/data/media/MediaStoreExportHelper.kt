package io.github.wg2038.qinggallery.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared MediaStore insertion and EXIF-oriented bitmap loading helper for all
 * Milestone 4 creative & editing tools (zero `MANAGE_EXTERNAL_STORAGE`).
 */
object MediaStoreExportHelper {

    /**
     * Unified Scoped-Storage directory under `Pictures/QingGallery`: both
     * `MediaStore.Images` and `MediaStore.Video` permit `Pictures` without
     * special `MANAGE_EXTERNAL_STORAGE` access.
     */
    val QING_EXPORT_RELATIVE_PATH = "${Environment.DIRECTORY_PICTURES}/QingGallery"

    internal val PRESERVED_EXIF_TAGS = listOf(
        // Camera & Lens
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SPECIFICATION,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_LENS_SERIAL_NUMBER,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        // Shooting & Exposure
        ExifInterface.TAG_APERTURE_VALUE,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_SHUTTER_SPEED_VALUE,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        @Suppress("DEPRECATION")
        ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_SENSITIVITY_TYPE,
        ExifInterface.TAG_STANDARD_OUTPUT_SENSITIVITY,
        ExifInterface.TAG_RECOMMENDED_EXPOSURE_INDEX,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_EXPOSURE_MODE,
        ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_SCENE_CAPTURE_TYPE,
        ExifInterface.TAG_SCENE_TYPE,
        ExifInterface.TAG_SENSING_METHOD,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_LIGHT_SOURCE,
        ExifInterface.TAG_CONTRAST,
        ExifInterface.TAG_SATURATION,
        ExifInterface.TAG_SHARPNESS,
        ExifInterface.TAG_GAIN_CONTROL,
        ExifInterface.TAG_CUSTOM_RENDERED,
        // Date & Time
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        // GPS Location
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
        // Descriptive & Color
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_IMAGE_UNIQUE_ID,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_COLOR_SPACE,
    )

    suspend fun saveBitmapToPictures(
        context: Context,
        bitmap: Bitmap,
        filePrefix: String,
        compressFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 95,
        exifSourceUri: Uri? = null,
    ): Uri? = withContext(Dispatchers.IO) {
        val timestamp = System.currentTimeMillis()
        val (ext, mime) = when (compressFormat) {
            Bitmap.CompressFormat.PNG -> "png" to "image/png"
            Bitmap.CompressFormat.WEBP_LOSSY,
            Bitmap.CompressFormat.WEBP_LOSSLESS,
            -> "webp" to "image/webp"
            else -> "jpg" to "image/jpeg"
        }
        val displayName = "${filePrefix}_$timestamp.$ext"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, QING_EXPORT_RELATIVE_PATH)
            put(MediaStore.Images.Media.DATE_TAKEN, timestamp)
            put(MediaStore.Images.Media.WIDTH, bitmap.width)
            put(MediaStore.Images.Media.HEIGHT, bitmap.height)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        var tempFile: File? = null
        try {
            if (exifSourceUri != null) {
                val stagedFile = File.createTempFile("qing_exif_export_", ".$ext", context.cacheDir)
                tempFile = stagedFile
                FileOutputStream(stagedFile).use { out ->
                    check(bitmap.compress(compressFormat, quality, out)) { "Bitmap compression failed" }
                }
                openOriginalInputStream(context, exifSourceUri)?.use { sourceStream ->
                    copyExifAttributes(
                        sourceStream = sourceStream,
                        destFile = stagedFile,
                        outputWidth = bitmap.width,
                        outputHeight = bitmap.height,
                    )
                }
                resolver.openOutputStream(insertedUri)?.use { out ->
                    stagedFile.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Cannot open output stream for $insertedUri")
            } else {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    check(bitmap.compress(compressFormat, quality, out)) { "Bitmap compression failed" }
                } ?: error("Cannot open output stream for $insertedUri")
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            val updated = resolver.update(insertedUri, publishValues, null, null)
            if (updated <= 0) {
                withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
                return@withContext null
            }
            insertedUri
        } catch (t: Throwable) {
            withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
            if (t is CancellationException || t is OutOfMemoryError) throw t
            null
        } finally {
            tempFile?.delete()
        }
    }

    private fun openOriginalInputStream(context: Context, sourceUri: Uri): InputStream? {
        val targetUri = if (MediaPermissionChecker.hasMediaLocationPermission(context)) {
            try {
                MediaStore.setRequireOriginal(sourceUri)
            } catch (_: SecurityException) {
                sourceUri
            } catch (_: UnsupportedOperationException) {
                sourceUri
            } catch (_: IllegalArgumentException) {
                sourceUri
            }
        } else {
            sourceUri
        }
        return try {
            context.contentResolver.openInputStream(targetUri)
        } catch (_: SecurityException) {
            if (targetUri != sourceUri) {
                runCatching { context.contentResolver.openInputStream(sourceUri) }.getOrNull()
            } else {
                null
            }
        } catch (_: UnsupportedOperationException) {
            if (targetUri != sourceUri) {
                runCatching { context.contentResolver.openInputStream(sourceUri) }.getOrNull()
            } else {
                null
            }
        }
    }

    /**
     * Copies shooting, date, and GPS EXIF attributes from [sourceStream] into [destFile],
     * resetting orientation to normal (since pixels are already rotated/cropped) and updating
     * pixel dimensions so the exported file stays consistent.
     */
    internal fun copyExifAttributes(
        sourceStream: InputStream,
        destFile: File,
        outputWidth: Int,
        outputHeight: Int,
    ): Boolean = runCatching {
        val sourceExif = ExifInterface(sourceStream)
        val destExif = ExifInterface(destFile.absolutePath)
        var copiedAny = false
        for (tag in PRESERVED_EXIF_TAGS) {
            val value = sourceExif.getAttribute(tag)
            if (value != null) {
                destExif.setAttribute(tag, value)
                copiedAny = true
            }
        }
        // Pixels are already decoded upright and transformed; stale orientation or dimensions
        // would rotate or misreport the edited output.
        destExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        if (outputWidth > 0 && outputHeight > 0) {
            destExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, outputWidth.toString())
            destExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, outputHeight.toString())
            destExif.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, outputWidth.toString())
            destExif.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, outputHeight.toString())
        }
        if (copiedAny) {
            destExif.saveAttributes()
        }
        copiedAny
    }.getOrDefault(false)

    suspend fun saveVideoFileToMovies(
        context: Context,
        sourceFile: File,
        filePrefix: String,
    ): Uri? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null
        val timestamp = System.currentTimeMillis()
        val displayName = "${filePrefix}_$timestamp.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, QING_EXPORT_RELATIVE_PATH)
            put(MediaStore.Video.Media.DATE_TAKEN, timestamp)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        try {
            resolver.openOutputStream(insertedUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Cannot open output stream for $insertedUri")

            val publishValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            val updated = resolver.update(insertedUri, publishValues, null, null)
            if (updated <= 0) {
                withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
                return@withContext null
            }
            insertedUri
        } catch (t: Throwable) {
            withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
            if (t is CancellationException || t is OutOfMemoryError) throw t
            null
        }
    }

    suspend fun loadOrientedBitmap(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = 2048,
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                val srcW = info.size.width.coerceAtLeast(1)
                val srcH = info.size.height.coerceAtLeast(1)
                val longest = max(srcW, srcH)
                if (longest > maxEdgePx) {
                    val scale = maxEdgePx.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (srcW * scale).roundToInt().coerceAtLeast(1),
                        (srcH * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }
}
