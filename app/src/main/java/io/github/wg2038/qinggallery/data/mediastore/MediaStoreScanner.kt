package io.github.wg2038.qinggallery.data.mediastore

import android.content.ContentResolver
import android.content.ContentUris
import android.database.Cursor
import android.os.Bundle
import android.provider.MediaStore
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

/**
 * Pure Android 13+ (API 33+) MediaStore scanner querying `MediaStore.Files`
 * for both images and videos (including trashed status for safe Trash management).
 */
class MediaStoreScanner(
    private val contentResolver: ContentResolver,
) {
    fun scanAll(): List<MediaItem> {
        val collectionUri = MediaStore.Files.getContentUri("external")
        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                ),
            )
            putString(
                ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                "${MediaStore.MediaColumns.DATE_TAKEN} DESC, ${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )
        }

        val items = ArrayList<MediaItem>(256)
        contentResolver.query(collectionUri, PROJECTION, queryArgs, null)?.use { cursor ->
            val colIdx = ColumnIndices(cursor)
            while (cursor.moveToNext()) {
                val item = cursor.toMediaItem(colIdx) ?: continue
                items.add(item)
            }
        }
        return items
    }

    private fun Cursor.toMediaItem(idx: ColumnIndices): MediaItem? {
        val id = getLong(idx.id)
        val rawMediaType = getInt(idx.mediaType)
        val mediaType = when (rawMediaType) {
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaType.IMAGE
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaType.VIDEO
            else -> return null
        }

        val baseUri = if (mediaType == MediaType.VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val contentUri = ContentUris.withAppendedId(baseUri, id).toString()

        val displayName = getString(idx.displayName).orEmpty().ifBlank { "media_$id" }
        val mimeType = getString(idx.mimeType).orEmpty().ifBlank {
            if (mediaType == MediaType.VIDEO) "video/*" else "image/*"
        }

        return MediaItem(
            id = id,
            contentUri = contentUri,
            displayName = displayName,
            mimeType = mimeType,
            mediaType = mediaType,
            dateTakenMillis = getLong(idx.dateTaken),
            dateAddedSeconds = getLong(idx.dateAdded),
            dateModifiedSeconds = getLong(idx.dateModified),
            sizeBytes = getLong(idx.size),
            width = getInt(idx.width),
            height = getInt(idx.height),
            durationMillis = getLong(idx.duration),
            bucketId = getLong(idx.bucketId),
            bucketName = getString(idx.bucketName).orEmpty().ifBlank { "Device" },
            relativePath = getString(idx.relativePath).orEmpty(),
            isFavorite = getInt(idx.isFavorite) == 1,
            isTrashed = getInt(idx.isTrashed) == 1,
        )
    }

    private class ColumnIndices(cursor: Cursor) {
        val id = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val displayName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val mimeType = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val mediaType = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
        val dateTaken = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
        val dateAdded = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val dateModified = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
        val size = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val width = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
        val height = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
        val duration = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
        val bucketId = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
        val bucketName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val relativePath = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
        val isFavorite = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
        val isTrashed = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_TRASHED)
    }

    private companion object {
        val PROJECTION = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.MediaColumns.IS_TRASHED,
        )
    }
}
