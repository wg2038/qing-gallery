package io.github.wg2038.qinggallery.domain.repository

import androidx.paging.PagingData
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of truth for device media items backed by incremental MediaStore scanning + Room cache.
 */
interface MediaRepository {
    val scanState: StateFlow<MediaScanState>

    fun observeTimelineMedia(): Flow<List<MediaItem>>

    fun observePagedTimelineMedia(): Flow<PagingData<MediaItem>>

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
}

/**
 * Persistent user preferences stored in Jetpack DataStore Preferences.
 */
interface PreferencesRepository {
    val themeConfig: Flow<QingThemeConfig>
    val gridDensityMode: Flow<GridDensityMode>
    val hiddenBucketIds: Flow<Set<Long>>

    suspend fun setThemeConfig(config: QingThemeConfig)
    suspend fun setGridDensityMode(mode: GridDensityMode)
    suspend fun setBucketHidden(bucketId: Long, hidden: Boolean)
}
