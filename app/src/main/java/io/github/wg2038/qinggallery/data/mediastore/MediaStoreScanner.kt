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
        val items = ArrayList<MediaItem>(256)

        val primaryCursor = runCatching {
            contentResolver.query(collectionUri, PROJECTION, buildQueryArgs(includeTrashed = true), null)
        }.getOrNull()

        val cursorToRead = primaryCursor ?: runCatching {
            contentResolver.query(collectionUri, PROJECTION, buildQueryArgs(includeTrashed = false), null)
        }.getOrNull()

        cursorToRead?.use { cursor ->
            val colIdx = ColumnIndices(cursor)
            if (colIdx.id < 0 || colIdx.mediaType < 0) return emptyList()
            while (cursor.moveToNext()) {
                val item = cursor.toMediaItem(colIdx) ?: continue
                items.add(item)
            }
        }
        return items
    }

    private fun buildQueryArgs(includeTrashed: Boolean): Bundle = Bundle().apply {
        if (includeTrashed) {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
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

    private fun Cursor.toMediaItem(idx: ColumnIndices): MediaItem? {
        val id = safeLong(idx.id)
        if (id <= 0L) return null
        val rawMediaType = safeInt(idx.mediaType)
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

        val displayName = safeString(idx.displayName).ifBlank { "media_$id" }
        val mimeType = safeString(idx.mimeType).ifBlank {
            if (mediaType == MediaType.VIDEO) "video/*" else "image/*"
        }

        return MediaItem(
            id = id,
            contentUri = contentUri,
            displayName = displayName,
            mimeType = mimeType,
            mediaType = mediaType,
            dateTakenMillis = safeLong(idx.dateTaken),
            dateAddedSeconds = safeLong(idx.dateAdded),
            dateModifiedSeconds = safeLong(idx.dateModified),
            sizeBytes = safeLong(idx.size),
            width = safeInt(idx.width),
            height = safeInt(idx.height),
            durationMillis = safeLong(idx.duration),
            bucketId = safeLong(idx.bucketId),
            bucketName = safeString(idx.bucketName).ifBlank { "Device" },
            relativePath = safeString(idx.relativePath),
            isFavorite = safeInt(idx.isFavorite) == 1,
            isTrashed = safeInt(idx.isTrashed) == 1,
        )
    }

    private fun Cursor.safeLong(colIndex: Int): Long =
        if (colIndex >= 0) getLong(colIndex) else 0L

    private fun Cursor.safeInt(colIndex: Int): Int =
        if (colIndex >= 0) getInt(colIndex) else 0

    private fun Cursor.safeString(colIndex: Int): String =
        if (colIndex >= 0) getString(colIndex).orEmpty() else ""

    private class ColumnIndices(cursor: Cursor) {
        val id = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
        val displayName = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
        val mimeType = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
        val mediaType = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
        val dateTaken = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
        val dateAdded = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
        val dateModified = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
        val size = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
        val width = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
        val height = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
        val duration = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
        val bucketId = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
        val bucketName = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val relativePath = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        val isFavorite = cursor.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE)
        val isTrashed = cursor.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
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
