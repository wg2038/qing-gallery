package io.github.wg2038.qinggallery.data.exif

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.ZoneId

/**
 * Resolves a capture timestamp for MediaStore rows whose `DATE_TAKEN` is missing by reading the
 * file's own EXIF, XMP or video container metadata.
 */
internal object CapturedDateResolver {

    fun resolve(
        contentResolver: ContentResolver,
        contentUri: Uri,
        mediaType: MediaType,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? = when (mediaType) {
        MediaType.IMAGE -> resolveImage(contentResolver, contentUri, defaultZone)
        MediaType.VIDEO -> resolveVideo(contentResolver, contentUri, defaultZone)
    }

    fun resolveFromExif(
        exif: ExifInterface,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val candidates = listOf(
            ExifInterface.TAG_DATETIME_ORIGINAL to ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED to ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_DATETIME to ExifInterface.TAG_OFFSET_TIME,
        )
        for ((dateTag, offsetTag) in candidates) {
            val dateRaw = runCatching { exif.getAttribute(dateTag) }.getOrNull()
            if (dateRaw.isNullOrBlank()) continue
            val offsetRaw = runCatching { exif.getAttribute(offsetTag) }.getOrNull()
            CapturedDateParser.parseExifDateTime(dateRaw, offsetRaw, defaultZone)?.let { return it }
        }
        val xmp = runCatching { exif.getAttribute(ExifInterface.TAG_XMP) }.getOrNull()
        return CapturedDateParser.extractXmpDateMillis(xmp, defaultZone)
    }

    /**
     * Images prefer embedded capture metadata over MediaStore's index, because `DATE_TAKEN` is
     * sometimes filled with the import/copy timestamp. Videos keep trusting MediaStore when it is
     * present and only fall back to container metadata when it is missing.
     */
    fun chooseCaptureDate(
        mediaStoreDateMillis: Long,
        embeddedDateMillis: Long?,
        mediaType: MediaType,
    ): Long {
        val storeDate = mediaStoreDateMillis.takeIf { it > 0L }
        val embeddedDate = embeddedDateMillis?.takeIf { it > 0L }
        return if (mediaType == MediaType.IMAGE) {
            embeddedDate ?: storeDate ?: 0L
        } else {
            storeDate ?: embeddedDate ?: 0L
        }
    }

    fun resolveFromVideoMetadata(
        retriever: MediaMetadataRetriever,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val raw = runCatching {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
        }.getOrNull()
        return CapturedDateParser.parseMediaDate(raw, defaultZone)
    }

    private fun resolveImage(
        contentResolver: ContentResolver,
        contentUri: Uri,
        defaultZone: ZoneId,
    ): Long? = runCatching {
        contentResolver.openInputStream(contentUri)?.use { stream ->
            resolveFromExif(ExifInterface(stream), defaultZone)
        }
    }.getOrNull()

    private fun resolveVideo(
        contentResolver: ContentResolver,
        contentUri: Uri,
        defaultZone: ZoneId,
    ): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            val descriptor = runCatching {
                contentResolver.openAssetFileDescriptor(contentUri, "r")
            }.getOrNull() ?: return null
            descriptor.use { afd ->
                if (afd.declaredLength == AssetFileDescriptor.UNKNOWN_LENGTH) {
                    retriever.setDataSource(afd.fileDescriptor)
                } else {
                    retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.declaredLength)
                }
            }
            resolveFromVideoMetadata(retriever, defaultZone)
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }
}
