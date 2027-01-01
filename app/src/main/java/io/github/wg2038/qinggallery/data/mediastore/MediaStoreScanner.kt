package io.github.wg2038.qinggallery.data.mediastore

import android.content.ContentResolver
import android.content.ContentUris
import android.database.Cursor
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.MediaStore
import io.github.wg2038.qinggallery.data.exif.CapturedDateResolver
import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

/**
 * Pure Android 13+ (API 33+) MediaStore scanner querying `MediaStore.Files`
 * for both images and videos (including trashed status for safe Trash management).
 *
 * Syncing runs in two phases so a library of tens of thousands of rows is never fully
 * re-hydrated on every change: [scanStamps] walks a narrow `_ID/DATE_MODIFIED` projection
 * to detect new, modified and deleted rows, then [scanItems] hydrates only the changed ids.
 */
class MediaStoreScanner(
    private val contentResolver: ContentResolver,
) {
    /**
     * Cheap full-library pass returning only the fields required to detect changes.
     *
     * Returns `null` when MediaStore could not be queried at all: an empty diff would otherwise
     * look like "every indexed item was deleted" and wipe the local index (trash state, location
     * labels, hashes) on a transient resolver failure or a revoked grant.
     */
    fun scanStamps(): List<MediaSyncStamp>? {
        val stamps = ArrayList<MediaSyncStamp>(256)
        val read = forEachCursor(STAMP_PROJECTION) { cursor, colIdx ->
            val id = cursor.safeLong(colIdx.id)
            if (id > 0L) {
                stamps.add(
                    MediaSyncStamp(
                        id = id,
                        dateModifiedSeconds = cursor.safeLong(colIdx.dateModified),
                        isFavorite = cursor.safeInt(colIdx.isFavorite) == 1,
                        isTrashed = cursor.safeInt(colIdx.isTrashed) == 1,
                        generationModified = cursor.safeLong(colIdx.generationModified),
                        dateTakenProbed = true,
                    ),
                )
            }
        }
        return if (read) stamps else null
    }

    /**
     * Hydrates full rows for [ids] only, chunked to keep the SQL selection list bounded.
     *
     * Returns `null` when any chunk's query fails: applying a partial hydration
     * would silently drop the unqueried ids from the local index.
     */
    fun scanItems(ids: Collection<Long>): List<MediaItem>? {
        if (ids.isEmpty()) return emptyList()
        val items = ArrayList<MediaItem>(ids.size)
        val distinctIds = ids.asSequence().filter { it > 0L }.distinct().toList()
        for (chunk in distinctIds.chunked(ID_CHUNK_SIZE)) {
            val read = forEachCursor(PROJECTION, idFilter = chunk) { cursor, colIdx ->
                val item = cursor.toMediaItem(colIdx)
                if (item != null) {
                    items.add(item)
                }
            }
            if (!read) return null
        }
        return items
    }

    /**
     * @return false when the trashed-inclusive query could not be opened; the
     * caller must then abort the sync pass rather than diff a partial
     * non-trashed inventory as if it were complete.
     */
    private inline fun forEachCursor(
        projection: Array<String>,
        idFilter: Collection<Long>? = null,
        onRow: (Cursor, ColumnIndices) -> Unit,
    ): Boolean {
        val collectionUri = MediaStore.Files.getContentUri("external")

        val primaryCursor = runCatching {
            contentResolver.query(
                collectionUri,
                projection,
                buildQueryArgs(ids = idFilter),
                null,
            )
        }.getOrNull()

        // minSdk is 33, so the trashed-inclusive query is always available. A
        // failed query (transient provider error, revoked grant) aborts this
        // pass rather than diffing a partial non-trashed inventory.
        val cursorToRead = primaryCursor ?: return false

        cursorToRead.use { cursor ->
            val colIdx = ColumnIndices(cursor)
            if (colIdx.id >= 0) {
                while (cursor.moveToNext()) {
                    onRow(cursor, colIdx)
                }
            }
        }
        return true
    }

    private fun buildQueryArgs(
        ids: Collection<Long>? = null,
    ): Bundle = Bundle().apply {
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        val selection = StringBuilder(
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
        )
        val selectionArgs = mutableListOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        if (!ids.isNullOrEmpty()) {
            selection.append(" AND ${MediaStore.MediaColumns._ID} IN (")
            ids.forEachIndexed { index, id ->
                if (index > 0) selection.append(',')
                selection.append('?')
                selectionArgs.add(id.toString())
            }
            selection.append(')')
        }
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection.toString())
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs.toTypedArray())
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

        val rawWidth = safeInt(idx.width)
        val rawHeight = safeInt(idx.height)
        val orientation = safeInt(idx.orientation)
        val swapDimensions = ((orientation % 180) + 180) % 180 != 0
        val displayWidth = if (swapDimensions) rawHeight else rawWidth
        val displayHeight = if (swapDimensions) rawWidth else rawHeight

        val isTrashed = safeInt(idx.isTrashed) == 1
        val mediaStoreDateTaken = safeLong(idx.dateTaken)
        var hasCameraExif = false
        var dateTakenProbed = true
        val embeddedDateTaken = if (mediaType == MediaType.IMAGE) {
            val probeResult = runCatching {
                CapturedDateResolver.probeImage(
                    contentResolver = contentResolver,
                    contentUri = contentUri.toUri(),
                )
            }
            val probe = probeResult.getOrNull()
            // A null probe means the EXIF read itself failed (transient I/O, revoked grant,
            // malformed stream). Keep dateTakenProbed=false so the next sync retries instead of
            // permanently recording hasCameraExif=false for a real camera photo.
            dateTakenProbed = probe != null
            hasCameraExif = probe?.hasCameraExif == true
            probe?.capturedDateMillis
        } else if (mediaStoreDateTaken <= 0L) {
            runCatching {
                CapturedDateResolver.resolve(
                    contentResolver = contentResolver,
                    contentUri = contentUri.toUri(),
                    mediaType = mediaType,
                )
            }.getOrNull()
        } else {
            null
        }
        val dateTakenMillis = CapturedDateResolver.chooseCaptureDate(
            mediaStoreDateMillis = mediaStoreDateTaken,
            embeddedDateMillis = embeddedDateTaken,
            mediaType = mediaType,
        )
        val dateExpiresSeconds = safeLong(idx.dateExpires)
        val trashedAtMillis = if (isTrashed && dateExpiresSeconds > 0L) {
            (dateExpiresSeconds * 1000L - MEDIASTORE_TRASH_RETENTION_MILLIS)
                .takeIf { it > 0L }
        } else {
            null
        }

        return MediaItem(
            id = id,
            contentUri = contentUri,
            displayName = displayName,
            mimeType = mimeType,
            mediaType = mediaType,
            dateTakenMillis = dateTakenMillis,
            dateTakenProbed = dateTakenProbed,
            hasCameraExif = hasCameraExif,
            dateAddedSeconds = safeLong(idx.dateAdded),
            dateModifiedSeconds = safeLong(idx.dateModified),
            generationModified = safeLong(idx.generationModified),
            sizeBytes = safeLong(idx.size),
            width = displayWidth,
            height = displayHeight,
            durationMillis = safeLong(idx.duration),
            bucketId = safeLong(idx.bucketId),
            bucketName = safeString(idx.bucketName).ifBlank { "Device" },
            relativePath = safeString(idx.relativePath),
            isFavorite = safeInt(idx.isFavorite) == 1,
            isTrashed = isTrashed,
            trashedAtMillis = trashedAtMillis,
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
        val orientation = cursor.getColumnIndex(MediaStore.MediaColumns.ORIENTATION)
        val duration = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
        val bucketId = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
        val bucketName = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val relativePath = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        val isFavorite = cursor.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE)
        val isTrashed = cursor.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
        val dateExpires = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_EXPIRES)
        val generationModified = cursor.getColumnIndex(MediaStore.MediaColumns.GENERATION_MODIFIED)
    }

    companion object {
        internal const val ID_CHUNK_SIZE = 400
        internal const val MEDIASTORE_TRASH_RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L

        internal val STAMP_PROJECTION = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.MediaColumns.IS_TRASHED,
            MediaStore.MediaColumns.GENERATION_MODIFIED,
        )

        internal val PROJECTION = arrayOf(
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
            MediaStore.MediaColumns.ORIENTATION,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.MediaColumns.IS_TRASHED,
            MediaStore.MediaColumns.DATE_EXPIRES,
            MediaStore.MediaColumns.GENERATION_MODIFIED,
        )
    }
}
