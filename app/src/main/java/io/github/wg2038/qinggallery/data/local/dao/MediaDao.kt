package io.github.wg2038.qinggallery.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import io.github.wg2038.qinggallery.data.local.entity.AlbumBucketAggregateRow
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.local.entity.MediaGeotagProjection
import io.github.wg2038.qinggallery.data.local.entity.MediaPreservedLocalFields
import io.github.wg2038.qinggallery.data.local.entity.QuickCollectionSummaryRow
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.MediaLocationUpdate
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {

    @Query(
        """
        SELECT * FROM media_items
        WHERE partialHidden = 0
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeAllIndexedMedia(): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeActiveMedia(): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND bucketId = :bucketId
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeMediaByBucket(bucketId: Long): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND bucketId = :bucketId
        ORDER BY effectiveDateMillis DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun getMediaByBucketHead(bucketId: Long, limit: Int): List<MediaEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND isFavorite = 1
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeFavoritesMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 1 AND partialHidden = 0
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeTrashedMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND mediaType = :mediaType
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeMediaByType(
        mediaType: String,
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND (
            LOWER(relativePath) LIKE '%screenshots%'
            OR LOWER(bucketName) = 'screenshots'
            OR bucketName LIKE '%截屏%'
            OR bucketName LIKE '%截图%'
            OR LOWER(displayName) LIKE 'screenshot%'
        )
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeScreenshotsMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND (
            LOWER(mimeType) = 'image/gif'
            OR (mediaType = 'IMAGE' AND LOWER(displayName) LIKE '%.gif')
        )
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeGifsMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND (
            LOWER(relativePath) LIKE 'download/%'
            OR LOWER(relativePath) LIKE '%/download/%'
            OR LOWER(bucketName) = 'download'
            OR bucketName LIKE '%下载%'
            OR bucketName LIKE '%下載%'
        )
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeDownloadsMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND (
            (locationLabel IS NOT NULL AND TRIM(locationLabel) != '')
            OR (latitude IS NOT NULL AND longitude IS NOT NULL)
        )
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeGeotaggedMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT bucketId, bucketName, relativePath,
               COUNT(*) AS itemCount,
               contentUri AS coverUri,
               MAX(effectiveDateMillis) AS latestDateMillis,
               dateModifiedSeconds AS coverDateModifiedSeconds
        FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0
        GROUP BY bucketId
        """,
    )
    fun observeAlbumBucketRows(): Flow<List<AlbumBucketAggregateRow>>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND isFavorite = 1 THEN 1 ELSE 0 END), 0) AS favoritesCount,
            substr(MAX(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND isFavorite = 1 THEN printf('%020d:%020d:%s', CASE WHEN effectiveDateMillis > 0 THEN effectiveDateMillis ELSE 0 END, id, contentUri) END), 43) AS favoritesCover,
            COALESCE(SUM(CASE WHEN isTrashed = 1 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) THEN 1 ELSE 0 END), 0) AS trashCount,
            substr(MAX(CASE WHEN isTrashed = 1 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) THEN printf('%020d:%020d:%s', CASE WHEN effectiveDateMillis > 0 THEN effectiveDateMillis ELSE 0 END, id, contentUri) END), 43) AS trashCover,
            COALESCE(SUM(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND mediaType = 'VIDEO' THEN 1 ELSE 0 END), 0) AS videosCount,
            substr(MAX(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND mediaType = 'VIDEO' THEN printf('%020d:%020d:%s', CASE WHEN effectiveDateMillis > 0 THEN effectiveDateMillis ELSE 0 END, id, contentUri) END), 43) AS videosCover,
            COALESCE(SUM(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND (
                LOWER(relativePath) LIKE '%screenshots%'
                OR LOWER(bucketName) = 'screenshots'
                OR bucketName LIKE '%截屏%'
                OR bucketName LIKE '%截图%'
                OR LOWER(displayName) LIKE 'screenshot%'
            ) THEN 1 ELSE 0 END), 0) AS screenshotsCount,
            substr(MAX(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND (
                LOWER(relativePath) LIKE '%screenshots%'
                OR LOWER(bucketName) = 'screenshots'
                OR bucketName LIKE '%截屏%'
                OR bucketName LIKE '%截图%'
                OR LOWER(displayName) LIKE 'screenshot%'
            ) THEN printf('%020d:%020d:%s', CASE WHEN effectiveDateMillis > 0 THEN effectiveDateMillis ELSE 0 END, id, contentUri) END), 43) AS screenshotsCover,
            COALESCE(SUM(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND (
                LOWER(mimeType) = 'image/gif'
                OR (mediaType = 'IMAGE' AND LOWER(displayName) LIKE '%.gif')
            ) THEN 1 ELSE 0 END), 0) AS gifsCount,
            substr(MAX(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND (
                LOWER(mimeType) = 'image/gif'
                OR (mediaType = 'IMAGE' AND LOWER(displayName) LIKE '%.gif')
            ) THEN printf('%020d:%020d:%s', CASE WHEN effectiveDateMillis > 0 THEN effectiveDateMillis ELSE 0 END, id, contentUri) END), 43) AS gifsCover,
            COALESCE(SUM(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND (
                LOWER(relativePath) LIKE 'download/%'
                OR LOWER(relativePath) LIKE '%/download/%'
                OR LOWER(bucketName) = 'download'
                OR bucketName LIKE '%下载%'
                OR bucketName LIKE '%下載%'
            ) THEN 1 ELSE 0 END), 0) AS downloadsCount,
            substr(MAX(CASE WHEN isTrashed = 0 AND partialHidden = 0 AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds)) AND (
                LOWER(relativePath) LIKE 'download/%'
                OR LOWER(relativePath) LIKE '%/download/%'
                OR LOWER(bucketName) = 'download'
                OR bucketName LIKE '%下载%'
                OR bucketName LIKE '%下載%'
            ) THEN printf('%020d:%020d:%s', CASE WHEN effectiveDateMillis > 0 THEN effectiveDateMillis ELSE 0 END, id, contentUri) END), 43) AS downloadsCover
        FROM media_items
        """,
    )
    fun observeQuickCollectionSummary(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<QuickCollectionSummaryRow>

    @Query(
        """
        SELECT latitude, longitude, locationLabel
        FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND (
            (locationLabel IS NOT NULL AND TRIM(locationLabel) != '')
            OR (latitude IS NOT NULL AND longitude IS NOT NULL)
        )
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        """,
    )
    fun observeGeotagProjections(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaGeotagProjection>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0
          AND (:hasHidden = 0 OR bucketId NOT IN (:hiddenBucketIds))
        ORDER BY effectiveDateMillis DESC, id DESC
        """,
    )
    fun observeTimelineMedia(
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT id, dateModifiedSeconds, generationModified, isFavorite, isTrashed,
               latitude, longitude, locationLabel, locationLocale, trashedAtMillis, geocodeStatus,
               partialHidden, sizeBytes, width, height, durationMillis, displayName, bucketId,
               relativePath, dateTakenProbed, hasCameraExif
        FROM media_items
        """,
    )
    suspend fun getAllPreservedLocalFields(): List<MediaPreservedLocalFields>

    @Query(
        """
        SELECT id, dateModifiedSeconds, generationModified, isFavorite, isTrashed,
               latitude, longitude, locationLabel, locationLocale, trashedAtMillis, geocodeStatus,
               partialHidden, sizeBytes, width, height, durationMillis, displayName, bucketId,
               relativePath, dateTakenProbed, hasCameraExif
        FROM media_items
        WHERE id IN (:ids)
        """,
    )
    suspend fun getPreservedLocalFieldsByIds(ids: List<Long>): List<MediaPreservedLocalFields>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isTrashed = 0 AND partialHidden = 0 AND geocodeStatus IN (0, 3)
        ORDER BY geocodeStatus ASC, effectiveDateMillis DESC
        LIMIT :limit
        """,
    )
    suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaEntity>

    @Query("UPDATE media_items SET geocodeStatus = 0 WHERE isTrashed = 0 AND partialHidden = 0 AND geocodeStatus = 2")
    suspend fun resetMissingLocationFlags()

    @Query(
        """
        UPDATE media_items
        SET geocodeStatus = 0
        WHERE isTrashed = 0 AND partialHidden = 0 AND locationLabel IS NOT NULL
        """,
    )
    suspend fun markLocationLabelsStale()

    @Query(
        """
        UPDATE media_items
        SET geocodeStatus = 0
        WHERE isTrashed = 0 AND partialHidden = 0
          AND geocodeStatus = 1
          AND locationLabel IS NOT NULL
          AND (locationLocale IS NULL OR locationLocale != :localeTag)
        """,
    )
    suspend fun markLocationLabelsStaleForLocale(localeTag: String)

    @Query(
        """
        UPDATE media_items
        SET latitude = :latitude, longitude = :longitude, locationLabel = :locationLabel,
            locationLocale = :locationLocale, geocodeStatus = :geocodeStatus
        WHERE id = :id
        """,
    )
    suspend fun updateLocationScanResult(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
        geocodeStatus: Int,
        locationLocale: String? = null,
    )

    /**
     * Applies a whole geocoding chunk inside a single transaction so Room emits one invalidation
     * for the batch instead of re-running every observed timeline Flow once per photo.
     */
    @Transaction
    suspend fun updateLocationScanResultsBatch(updates: List<MediaLocationUpdate>) {
        for (update in updates) {
            updateLocationScanResult(
                id = update.id,
                latitude = update.latitude,
                longitude = update.longitude,
                locationLabel = update.locationLabel,
                geocodeStatus = update.geocodeStatus,
                locationLocale = update.locationLocale,
            )
        }
    }

    @Query("SELECT * FROM media_items WHERE isTrashed = 1 AND partialHidden = 0 ORDER BY effectiveDateMillis DESC")
    suspend fun getTrashedMedia(): List<MediaEntity>

    @Query("SELECT * FROM media_items WHERE id IN (:ids) AND partialHidden = 0")
    suspend fun getMediaByIds(ids: List<Long>): List<MediaEntity>

    @Query("SELECT COUNT(*) FROM media_items WHERE isTrashed = 0 AND partialHidden = 0")
    suspend fun countActiveMedia(): Int

    @Upsert
    suspend fun upsertAll(items: List<MediaEntity>)

    @Query("DELETE FROM media_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE media_items SET partialHidden = 1 WHERE id IN (:ids)")
    suspend fun markPartialHiddenByIds(ids: List<Long>)

    @Query("UPDATE media_items SET isFavorite = :isFavorite WHERE id IN (:ids)")
    suspend fun updateFavoriteByIds(ids: List<Long>, isFavorite: Boolean)

    @Query("UPDATE media_items SET isTrashed = :isTrashed, trashedAtMillis = :trashedAtMillis WHERE id IN (:ids)")
    suspend fun updateTrashedByIds(ids: List<Long>, isTrashed: Boolean, trashedAtMillis: Long?)

    @Query(
        """
        UPDATE media_items
        SET latitude = :latitude, longitude = :longitude, locationLabel = :locationLabel, locationLocale = :locationLocale
        WHERE id = :id
        """,
    )
    suspend fun updateLocationMetadata(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
        locationLocale: String? = null,
    )

    /**
     * Atomically re-reads the preserved local fields for [upserts] inside the
     * same transaction that applies them, so location/trash writes that landed
     * while MediaStore was being scanned (e.g. ReverseGeocodeWorker) are never
     * overwritten by values captured before the scan.
     *
     * A changed `dateModifiedSeconds` means the underlying file was edited:
     * the stale location is dropped and geocoding restarts from unchecked.
     * Otherwise the previous location and geocode status are preserved.
     */
    @Transaction
    suspend fun mergeAndApplySyncDelta(
        upserts: List<MediaItem>,
        removedIds: List<Long>,
        nowMillis: Long,
        hiddenIds: List<Long> = emptyList(),
    ) {
        if (upserts.isNotEmpty()) {
            val preservedById = upserts.map { it.id }.chunked(400)
                .flatMap { chunk -> getPreservedLocalFieldsByIds(chunk) }
                .associateBy { it.id }
            val entities = upserts.map { item ->
                val prev = preservedById[item.id]
                val fileModified = if (prev == null) {
                    false
                } else if (item.dateModifiedSeconds != prev.dateModifiedSeconds) {
                    true
                } else if (item.generationModified != prev.generationModified) {
                    val contentMetricsChanged =
                        item.sizeBytes != prev.sizeBytes ||
                            item.width != prev.width ||
                            item.height != prev.height ||
                            item.durationMillis != prev.durationMillis
                    val metadataOnlyChanged =
                        item.displayName != prev.displayName ||
                            item.bucketId != prev.bucketId ||
                            item.relativePath != prev.relativePath ||
                            item.isFavorite != prev.isFavorite ||
                            item.isTrashed != prev.isTrashed
                    contentMetricsChanged || !metadataOnlyChanged
                } else {
                    false
                }
                val resolvedTrashedAt = when {
                    !item.isTrashed -> null
                    prev?.trashedAtMillis != null -> prev.trashedAtMillis
                    item.trashedAtMillis != null && item.trashedAtMillis > 0L ->
                        item.trashedAtMillis.coerceAtMost(nowMillis)
                    else -> nowMillis
                }
                MediaEntity.fromDomain(
                    item.copy(
                        latitude = if (fileModified) null else item.latitude ?: prev?.latitude,
                        longitude = if (fileModified) null else item.longitude ?: prev?.longitude,
                        locationLabel = if (fileModified) null else item.locationLabel ?: prev?.locationLabel,
                        locationLocale = if (fileModified) null else item.locationLocale ?: prev?.locationLocale,
                        trashedAtMillis = resolvedTrashedAt,
                        geocodeStatus = if (fileModified) {
                            MediaItem.GEOCODE_UNCHECKED
                        } else {
                            prev?.geocodeStatus ?: item.geocodeStatus
                        },
                        dateTakenProbed = if (item.mediaType == MediaType.IMAGE) {
                            item.dateTakenProbed
                        } else {
                            true
                        },
                        hasCameraExif = when {
                            item.mediaType != MediaType.IMAGE -> false
                            item.dateTakenProbed -> item.hasCameraExif
                            else -> prev?.hasCameraExif == true
                        },
                    ),
                ).copy(partialHidden = false)
            }
            entities.chunked(400).forEach { chunk -> upsertAll(chunk) }
        }
        if (removedIds.isNotEmpty()) {
            removedIds.chunked(400).forEach { chunk -> deleteByIds(chunk) }
        }
        if (hiddenIds.isNotEmpty()) {
            hiddenIds.chunked(400).forEach { chunk -> markPartialHiddenByIds(chunk) }
        }
    }

    /**
     * Executes SQLite FTS5 search queries against `media_fts` joined with `media_items`.
     */
    @RawQuery(observedEntities = [MediaEntity::class])
    fun searchFts(query: SupportSQLiteQuery): Flow<List<MediaEntity>>
}
