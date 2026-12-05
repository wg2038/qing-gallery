package io.github.wg2038.qinggallery.domain.repository

import androidx.paging.PagingData
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of truth for device media items backed by incremental MediaStore scanning + Room cache.
 */
interface MediaRepository {
    val scanState: StateFlow<MediaScanState>

    fun observeTimelineMedia(): Flow<List<MediaItem>>

    fun observeAllIndexedMedia(): Flow<List<MediaItem>>

    fun observePagedTimelineMedia(): Flow<PagingData<MediaItem>>

    fun searchFtsText(rawQuery: String): Flow<List<MediaItem>>

    suspend fun syncWithMediaStore(forceFullScan: Boolean = false)

    suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean)

    suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean)

    suspend fun removeDeletedIds(ids: List<Long>)

    suspend fun updateLocationMetadata(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
    )

    suspend fun updateDHash(id: Long, dHash: Long)

    suspend fun getImagesMissingDHash(limit: Int = 120): List<MediaItem>

    suspend fun getMediaNeedingLocationScan(limit: Int = 120): List<MediaItem>

    suspend fun updateLocationScanResult(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
        geocodeStatus: Int,
    )

    suspend fun resetMissingLocationFlags()

    suspend fun getTrashedMedia(): List<MediaItem>

    suspend fun getMediaByIds(ids: List<Long>): List<MediaItem>
}

/**
 * Persistent user preferences stored in Jetpack DataStore Preferences.
 */
interface PreferencesRepository {
    val settings: Flow<UserGallerySettings>
    val themeConfig: Flow<QingThemeConfig>
    val gridDensityMode: Flow<GridDensityMode>
    val hiddenBucketIds: Flow<Set<Long>>
    val pinnedBucketIds: Flow<Set<Long>>
    val albumSortOrder: Flow<AlbumSortOrder>
    val videoDefaultMuted: Flow<Boolean>
    val videoAutoPlay: Flow<Boolean>
    val trashRetentionDays: Flow<Int>
    val stripExifOnShare: Flow<Boolean>
    val stackSimilarPhotos: Flow<Boolean>
    val onlineMapTilesEnabled: Flow<Boolean>
    val localAiIndexingEnabled: Flow<Boolean>
    val aiRequireCharging: Flow<Boolean>
    val autoCheckUpdates: Flow<Boolean>

    suspend fun setThemeConfig(config: QingThemeConfig)
    suspend fun setGridDensityMode(mode: GridDensityMode)
    suspend fun setBucketHidden(bucketId: Long, hidden: Boolean)
    suspend fun setBucketPinned(bucketId: Long, pinned: Boolean)
    suspend fun setAlbumSortOrder(order: AlbumSortOrder)
    suspend fun setVideoDefaultMuted(muted: Boolean)
    suspend fun setVideoAutoPlay(autoPlay: Boolean)
    suspend fun setTrashRetentionDays(days: Int)
    suspend fun setStripExifOnShare(strip: Boolean)
    suspend fun setStackSimilarPhotos(stack: Boolean)
    suspend fun setPendingExpiredTrashCount(count: Int)
    suspend fun setOnlineMapTilesEnabled(enabled: Boolean)
    suspend fun setLocalAiIndexingEnabled(enabled: Boolean)
    suspend fun setAiRequireCharging(requireCharging: Boolean)
    suspend fun setAutoCheckUpdates(enabled: Boolean)
}
