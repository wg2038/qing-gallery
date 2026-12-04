package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Creates privacy-sanitized temporary share copies with GPS and device-identifying EXIF tags removed,
 * while preserving display orientation. Also builds FileProvider URIs for clipboard copy actions.
 */
object ExifStripper {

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
    )

    suspend fun createShareUri(
        context: Context,
        item: MediaItem,
        stripMetadata: Boolean,
        dispatchers: DispatcherProvider,
    ): Uri = withContext(dispatchers.io) {
        if (!stripMetadata || item.mediaType != MediaType.IMAGE || item.isAnimatedOrGif || item.isRaw) {
            return@withContext item.contentUri.toUri()
        }

        val cleanDir = File(context.cacheDir, "shared_clean").apply {
            mkdirs()
            // Purge stale temp files older than 2 hours
            val cutoff = System.currentTimeMillis() - 7_200_000L
            listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        }
        val safeName = item.displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(cleanDir, "clean_${item.id}_$safeName")

        val copied = runCatching {
            context.contentResolver.openInputStream(item.contentUri.toUri())?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            destFile.exists() && destFile.length() > 0L
        }.getOrDefault(false)

        if (!copied) return@withContext item.contentUri.toUri()

        runCatching {
            val exif = ExifInterface(destFile.absolutePath)
            val orientation = exif.getAttribute(ExifInterface.TAG_ORIENTATION)
            for (tag in SENSITIVE_EXIF_TAGS) {
                exif.setAttribute(tag, null)
            }
            if (orientation != null) {
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation)
            }
            exif.saveAttributes()
        }

        runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
        }.getOrElse { item.contentUri.toUri() }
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
        val copied = runCatching {
            context.contentResolver.openInputStream(item.contentUri.toUri())?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            }
            destFile.exists() && destFile.length() > 0L
        }.getOrDefault(false)
        if (!copied) return@withContext null

        runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
        }.getOrNull()
    }
}
