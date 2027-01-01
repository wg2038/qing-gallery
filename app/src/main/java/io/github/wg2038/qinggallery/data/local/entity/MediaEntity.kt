package io.github.wg2038.qinggallery.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["effectiveDateMillis"]),
        Index(value = ["bucketId"]),
        Index(value = ["isTrashed", "effectiveDateMillis"]),
        Index(value = ["isFavorite", "isTrashed"]),
        Index(value = ["mediaType", "isTrashed"]),
        Index(value = ["bucketId", "isTrashed", "effectiveDateMillis"]),
        Index(value = ["isTrashed", "geocodeStatus"]),
    ],
)
data class MediaEntity(
    @PrimaryKey val id: Long,
    val contentUri: String,
    val displayName: String,
    val mimeType: String,
    val mediaType: String,
    val dateTakenMillis: Long,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val effectiveDateMillis: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMillis: Long,
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String? = null,
    val locationLocale: String? = null,
    val trashedAtMillis: Long? = null,
    /** Legacy perceptual hash column retained for schema compatibility. */
    @Deprecated("Column retained for schema compatibility; no production code reads it.")
    val dHash: Long? = null,
    val geocodeStatus: Int = MediaItem.GEOCODE_UNCHECKED,
    /**
     * True when the row was indexed under fuller media access but is outside the current
     * partial photo grant. Hidden rows keep their local favorite/trash/location metadata while
     * staying out of every user-facing query.
     */
    @ColumnInfo(defaultValue = "0")
    val partialHidden: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val generationModified: Long = 0L,
    @ColumnInfo(defaultValue = "1")
    val dateTakenProbed: Boolean = true,
    @ColumnInfo(defaultValue = "0")
    val hasCameraExif: Boolean = false,
) {
    fun toDomain(): MediaItem = MediaItem(
        id = id,
        contentUri = contentUri,
        displayName = displayName,
        mimeType = mimeType,
        mediaType = if (mediaType == MediaType.VIDEO.name) MediaType.VIDEO else MediaType.IMAGE,
        dateTakenMillis = dateTakenMillis,
        dateAddedSeconds = dateAddedSeconds,
        dateModifiedSeconds = dateModifiedSeconds,
        generationModified = generationModified,
        sizeBytes = sizeBytes,
        width = width,
        height = height,
        durationMillis = durationMillis,
        bucketId = bucketId,
        bucketName = bucketName,
        relativePath = relativePath,
        isFavorite = isFavorite,
        isTrashed = isTrashed,
        latitude = latitude,
        longitude = longitude,
        locationLabel = locationLabel,
        locationLocale = locationLocale,
        trashedAtMillis = trashedAtMillis,
        geocodeStatus = geocodeStatus,
        dateTakenProbed = dateTakenProbed,
        hasCameraExif = hasCameraExif,
    )

    companion object {
        fun fromDomain(item: MediaItem): MediaEntity = MediaEntity(
            id = item.id,
            contentUri = item.contentUri,
            displayName = item.displayName,
            mimeType = item.mimeType,
            mediaType = item.mediaType.name,
            dateTakenMillis = item.dateTakenMillis,
            dateAddedSeconds = item.dateAddedSeconds,
            dateModifiedSeconds = item.dateModifiedSeconds,
            generationModified = item.generationModified,
            effectiveDateMillis = item.effectiveDateMillis,
            sizeBytes = item.sizeBytes,
            width = item.width,
            height = item.height,
            durationMillis = item.durationMillis,
            bucketId = item.bucketId,
            bucketName = item.bucketName,
            relativePath = item.relativePath,
            isFavorite = item.isFavorite,
            isTrashed = item.isTrashed,
            latitude = item.latitude,
            longitude = item.longitude,
            locationLabel = item.locationLabel,
            locationLocale = item.locationLocale,
            trashedAtMillis = item.trashedAtMillis,
            geocodeStatus = item.geocodeStatus,
            dateTakenProbed = item.dateTakenProbed,
            hasCameraExif = item.hasCameraExif,
        )
    }
}

/**
 * Lightweight projection used for fast incremental delta checks during MediaStore sync.
 */
data class MediaSyncStamp(
    val id: Long,
    val dateModifiedSeconds: Long,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val partialHidden: Boolean = false,
    val generationModified: Long = 0L,
    val dateTakenProbed: Boolean = true,
)

/**
 * Local-only enrichments preserved across MediaStore incremental sync upserts.
 */
data class MediaPreservedLocalFields(
    val id: Long,
    val dateModifiedSeconds: Long,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val latitude: Double?,
    val longitude: Double?,
    val locationLabel: String?,
    val locationLocale: String?,
    val trashedAtMillis: Long?,
    val geocodeStatus: Int,
    val partialHidden: Boolean = false,
    val generationModified: Long = 0L,
    val sizeBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val durationMillis: Long = 0L,
    val displayName: String = "",
    val bucketId: Long = 0L,
    val relativePath: String = "",
    val dateTakenProbed: Boolean = true,
    val hasCameraExif: Boolean = false,
) {
    fun toSyncStamp(): MediaSyncStamp = MediaSyncStamp(
        id = id,
        dateModifiedSeconds = dateModifiedSeconds,
        isFavorite = isFavorite,
        isTrashed = isTrashed,
        partialHidden = partialHidden,
        generationModified = generationModified,
        dateTakenProbed = dateTakenProbed,
    )
}

/**
 * Lightweight SQL `GROUP BY bucketId` projection for album cards and hidden album lists.
 */
data class AlbumBucketAggregateRow(
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val itemCount: Int,
    val coverUri: String?,
    val latestDateMillis: Long,
    val coverDateModifiedSeconds: Long = 0L,
)

/**
 * Single-row SQL aggregate projection for quick collection summary cards.
 */
data class QuickCollectionSummaryRow(
    val favoritesCount: Int,
    val favoritesCover: String?,
    val trashCount: Int,
    val trashCover: String?,
    val videosCount: Int,
    val videosCover: String?,
    val screenshotsCount: Int,
    val screenshotsCover: String?,
    val gifsCount: Int,
    val gifsCover: String?,
    val downloadsCount: Int,
    val downloadsCover: String?,
)

/**
 * Narrow projection for computing distinct geotagged places without deserializing full entities.
 */
data class MediaGeotagProjection(
    val latitude: Double?,
    val longitude: Double?,
    val locationLabel: String?,
)
