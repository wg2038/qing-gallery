package io.github.wg2038.qinggallery.domain.model

import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig

enum class QuickCollectionType {
    FAVORITES,
    TRASH,
    VIDEOS,
    SCREENSHOTS,
    GIFS,
    DOWNLOADS,
}

/**
 * Column count presets for the Albums grid, switched via two-finger pinch or section toggle.
 */
enum class AlbumGridColumns(val columns: Int) {
    TWO(columns = 2),
    THREE(columns = 3),
    FOUR(columns = 4),
    ;

    fun zoomIn(): AlbumGridColumns = when (this) {
        FOUR -> THREE
        THREE -> TWO
        TWO -> TWO
    }

    fun zoomOut(): AlbumGridColumns = when (this) {
        TWO -> THREE
        THREE -> FOUR
        FOUR -> FOUR
    }

    fun nextCycle(): AlbumGridColumns = when (this) {
        TWO -> THREE
        THREE -> FOUR
        FOUR -> TWO
    }

    companion object {
        fun fromColumns(columns: Int?): AlbumGridColumns =
            entries.firstOrNull { it.columns == columns } ?: TWO
    }
}

/**
 * Aggregated local device folder / album summary.
 */
data class AlbumBucket(
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val itemCount: Int,
    val coverUri: String,
    val latestDateMillis: Long,
    val isPinned: Boolean,
    val isHidden: Boolean,
    /** MediaStore DATE_MODIFIED of the cover item, so cover cache keys match grid tiles. */
    val coverDateModifiedSeconds: Long = 0L,
)

/**
 * Highlight summary for smart collections and Search categories.
 */
data class QuickCollectionSummary(
    val type: QuickCollectionType,
    val count: Int,
    val coverUri: String?,
)

/**
 * Aggregated gallery preferences persisted via Jetpack DataStore.
 */
data class UserGallerySettings(
    val themeConfig: QingThemeConfig = QingThemeConfig(),
    val gridDensityMode: GridDensityMode = GridDensityMode.STANDARD_3,
    val albumGridColumns: AlbumGridColumns = AlbumGridColumns.TWO,
    val albumDetailGridDensity: GridDensityMode = GridDensityMode.STANDARD_3,
    val videoDefaultMuted: Boolean = true,
    val videoAutoPlay: Boolean = true,
    val pinnedBucketIds: Set<Long> = emptySet(),
    val hiddenBucketIds: Set<Long> = emptySet(),
    val trashRetentionDays: Int = 30,
    val stripExifOnShare: Boolean = true,
)
