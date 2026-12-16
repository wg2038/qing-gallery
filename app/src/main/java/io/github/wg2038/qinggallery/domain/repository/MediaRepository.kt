package io.github.wg2038.qinggallery.domain.repository

import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaLocationUpdate
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Source of truth for device media items backed by incremental MediaStore scanning + Room cache.
 */
interface MediaRepository {
    val scanState: StateFlow<MediaScanState>

    fun observeTimelineMedia(): Flow<List<MediaItem>>

    fun observeAllIndexedMedia(): Flow<List<MediaItem>>

    fun observeActiveMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed } }

    fun observeMediaByBucket(bucketId: Long): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed && it.bucketId == bucketId } }

    /** Fast top-K head query for large folders so the first grid screen renders before full hydration. */
    suspend fun getMediaByBucketHead(bucketId: Long, limit: Int): List<MediaItem> = emptyList()

    fun observeFavoritesMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed && it.isFavorite } }

    fun observeTrashedMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { it.isTrashed } }

    fun observeMediaByType(mediaType: MediaType): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed && it.mediaType == mediaType } }

    fun observeScreenshotsMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items ->
            items.filter { !it.isTrashed && AlbumAggregationUseCase.isScreenshot(it) }
        }

    fun observeGifsMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed && it.isAnimatedOrGif } }

    /** Media living in the device Download folder. */
    fun observeDownloadsMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed && AlbumAggregationUseCase.isDownload(it) } }

    fun observeGeotaggedMedia(): Flow<List<MediaItem>> =
        observeAllIndexedMedia().map { items ->
            items.filter { !it.isTrashed && LocationClusterUseCase.resolvePlaceKey(it) != null }
        }

    fun observeAlbumBucketSummaries(): Flow<List<AlbumBucket>> =
        observeAllIndexedMedia().map { items ->
            AlbumAggregationUseCase().aggregate(
                allItems = items,
                pinnedBucketIds = emptySet(),
                hiddenBucketIds = emptySet(),
            ).visibleAlbums
        }

    fun observeQuickCollectionSummaries(): Flow<List<QuickCollectionSummary>> =
        observeAllIndexedMedia().map { items ->
            AlbumAggregationUseCase().aggregate(
                allItems = items,
                pinnedBucketIds = emptySet(),
                hiddenBucketIds = emptySet(),
            ).quickCards
        }

    fun observePlacesCount(): Flow<Int> =
        observeAllIndexedMedia().map { items -> LocationClusterUseCase.countDistinctPlaces(items) }


    fun searchFtsText(rawQuery: String): Flow<List<MediaItem>>

    suspend fun syncWithMediaStore(forceFullScan: Boolean = false)

    /** Clears any cached MediaStore generation so the next sync scans even without OS DB changes. */
    fun invalidateSyncGenerationCache() {}

    suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean)

    suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean)

    suspend fun removeDeletedIds(ids: List<Long>)

    suspend fun updateLocationMetadata(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
    )

    suspend fun getMediaNeedingLocationScan(limit: Int = 120): List<MediaItem>

    suspend fun updateLocationScanResult(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
        geocodeStatus: Int,
    )

    /**
     * Applies many location results in one Room transaction to avoid a full timeline invalidation
     * cascade for every single geocoded photo.
     */
    suspend fun updateLocationScanResults(updates: List<MediaLocationUpdate>) {
        updates.forEach { update ->
            updateLocationScanResult(
                id = update.id,
                latitude = update.latitude,
                longitude = update.longitude,
                locationLabel = update.locationLabel,
                geocodeStatus = update.geocodeStatus,
            )
        }
    }

    suspend fun resetMissingLocationFlags()

    /** Re-queues every stored place name so the next scan re-derives it in the current locale. */
    suspend fun markLocationLabelsStale()

    /** Re-queues resolved place names whose saved locale tag differs from [localeTag]. */
    suspend fun markLocationLabelsStaleForLocale(localeTag: String) {}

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
    val albumGridColumns: Flow<AlbumGridColumns>

    /** Density for media grids opened inside a folder, kept independent from the Photos timeline. */
    val albumDetailGridDensity: Flow<GridDensityMode> get() = flowOf(GridDensityMode.STANDARD_3)

    val hiddenBucketIds: Flow<Set<Long>>
    val pinnedBucketIds: Flow<Set<Long>>
    val videoDefaultMuted: Flow<Boolean>
    val videoAutoPlay: Flow<Boolean>
    val trashRetentionDays: Flow<Int>
    val stripExifOnShare: Flow<Boolean>

    suspend fun setThemeConfig(config: QingThemeConfig)
    suspend fun setGridDensityMode(mode: GridDensityMode)
    suspend fun setAlbumGridColumns(columns: AlbumGridColumns)
    suspend fun setAlbumDetailGridDensity(mode: GridDensityMode) {}
    suspend fun setBucketHidden(bucketId: Long, hidden: Boolean)
    suspend fun setBucketPinned(bucketId: Long, pinned: Boolean)
    suspend fun setVideoDefaultMuted(muted: Boolean)
    suspend fun setVideoAutoPlay(autoPlay: Boolean)
    suspend fun setTrashRetentionDays(days: Int)
    suspend fun setStripExifOnShare(strip: Boolean)
}
