package io.github.wg2038.qinggallery.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.wg2038.qinggallery.data.local.entity.AlbumEntity
import io.github.wg2038.qinggallery.data.local.entity.AlbumMediaCrossRef
import io.github.wg2038.qinggallery.data.local.entity.CustomAlbumSummaryRow
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomAlbumDao {

    @Query(
        """
        SELECT
            a.id,
            a.name,
            a.customCoverMediaId,
            a.shapeStyle,
            a.isPinned,
            a.sortOrder,
            a.updatedAtMillis,
            (
                SELECT COUNT(*)
                FROM album_media_cross_ref r
                INNER JOIN media_items m ON m.id = r.mediaId
                WHERE r.albumId = a.id AND m.isTrashed = 0
            ) AS itemCount,
            COALESCE(
                (
                    SELECT m1.contentUri
                    FROM media_items m1
                    WHERE m1.id = a.customCoverMediaId AND m1.isTrashed = 0
                    LIMIT 1
                ),
                (
                    SELECT m2.contentUri
                    FROM album_media_cross_ref r2
                    INNER JOIN media_items m2 ON m2.id = r2.mediaId
                    WHERE r2.albumId = a.id AND m2.isTrashed = 0
                    ORDER BY m2.effectiveDateMillis DESC, m2.id DESC
                    LIMIT 1
                )
            ) AS coverUri
        FROM custom_albums a
        ORDER BY a.isPinned DESC, a.sortOrder ASC, a.updatedAtMillis DESC
        """,
    )
    fun observeCustomAlbums(): Flow<List<CustomAlbumSummaryRow>>

    @Query(
        """
        SELECT
            a.id,
            a.name,
            a.customCoverMediaId,
            a.shapeStyle,
            a.isPinned,
            a.sortOrder,
            a.updatedAtMillis,
            (
                SELECT COUNT(*)
                FROM album_media_cross_ref r
                INNER JOIN media_items m ON m.id = r.mediaId
                WHERE r.albumId = a.id AND m.isTrashed = 0
            ) AS itemCount,
            COALESCE(
                (
                    SELECT m1.contentUri
                    FROM media_items m1
                    WHERE m1.id = a.customCoverMediaId AND m1.isTrashed = 0
                    LIMIT 1
                ),
                (
                    SELECT m2.contentUri
                    FROM album_media_cross_ref r2
                    INNER JOIN media_items m2 ON m2.id = r2.mediaId
                    WHERE r2.albumId = a.id AND m2.isTrashed = 0
                    ORDER BY m2.effectiveDateMillis DESC, m2.id DESC
                    LIMIT 1
                )
            ) AS coverUri
        FROM custom_albums a
        WHERE a.id = :albumId
        LIMIT 1
        """,
    )
    fun observeCustomAlbumById(albumId: Long): Flow<CustomAlbumSummaryRow?>

    @Query(
        """
        SELECT m.*
        FROM media_items m
        INNER JOIN album_media_cross_ref r ON r.mediaId = m.id
        WHERE r.albumId = :albumId AND m.isTrashed = 0
        ORDER BY m.effectiveDateMillis DESC, m.id DESC
        """,
    )
    fun observeAlbumMedia(albumId: Long): Flow<List<MediaEntity>>

    @Query("SELECT albumId FROM album_media_cross_ref WHERE mediaId = :mediaId")
    fun observeAlbumIdsForMedia(mediaId: Long): Flow<List<Long>>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM custom_albums")
    suspend fun nextSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAlbum(album: AlbumEntity): Long

    @Query("UPDATE custom_albums SET name = :name, updatedAtMillis = :updatedAtMillis WHERE id = :albumId")
    suspend fun renameAlbum(albumId: Long, name: String, updatedAtMillis: Long)

    @Query("UPDATE custom_albums SET customCoverMediaId = :mediaId, updatedAtMillis = :updatedAtMillis WHERE id = :albumId")
    suspend fun updateCoverMedia(albumId: Long, mediaId: Long?, updatedAtMillis: Long)

    @Query("UPDATE custom_albums SET shapeStyle = :shapeStyle, updatedAtMillis = :updatedAtMillis WHERE id = :albumId")
    suspend fun updateCoverShape(albumId: Long, shapeStyle: String, updatedAtMillis: Long)

    @Query("UPDATE custom_albums SET isPinned = :isPinned, updatedAtMillis = :updatedAtMillis WHERE id = :albumId")
    suspend fun updatePinned(albumId: Long, isPinned: Boolean, updatedAtMillis: Long)

    @Query("UPDATE custom_albums SET sortOrder = :sortOrder WHERE id = :albumId")
    suspend fun updateSortOrder(albumId: Long, sortOrder: Int)

    @Query("DELETE FROM custom_albums WHERE id = :albumId")
    suspend fun deleteAlbumById(albumId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefs(refs: List<AlbumMediaCrossRef>)

    @Query("DELETE FROM album_media_cross_ref WHERE albumId = :albumId AND mediaId IN (:mediaIds)")
    suspend fun removeCrossRefs(albumId: Long, mediaIds: List<Long>)

    @Query("UPDATE custom_albums SET updatedAtMillis = :updatedAtMillis WHERE id = :albumId")
    suspend fun touchAlbum(albumId: Long, updatedAtMillis: Long)

    @Transaction
    suspend fun reorderAlbums(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id, index)
        }
    }

    @Transaction
    suspend fun addMediaToAlbum(albumId: Long, mediaIds: List<Long>, nowMillis: Long) {
        if (mediaIds.isEmpty()) return
        val refs = mediaIds.distinct().map { mediaId ->
            AlbumMediaCrossRef(albumId = albumId, mediaId = mediaId, addedAtMillis = nowMillis)
        }
        refs.chunked(400).forEach { chunk -> insertCrossRefs(chunk) }
        touchAlbum(albumId, nowMillis)
    }

    @Transaction
    suspend fun removeMediaFromAlbum(albumId: Long, mediaIds: List<Long>, nowMillis: Long) {
        if (mediaIds.isEmpty()) return
        mediaIds.chunked(400).forEach { chunk ->
            removeCrossRefs(albumId, chunk)
        }
        touchAlbum(albumId, nowMillis)
    }
}
