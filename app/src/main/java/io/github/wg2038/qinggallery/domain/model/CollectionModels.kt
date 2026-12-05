package io.github.wg2038.qinggallery.domain.model

import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig

enum class AlbumSortOrder {
    RECENT,
    COUNT_DESC,
    NAME_ASC,
}

/**
 * M3E expressive cover shapes supported by custom virtual albums.
 */
enum class AlbumCoverShape {
    ROUNDED_RECT,
    CIRCLE,
    CLOVER,
    DIAMOND,
    STAR,
    ;

    companion object {
        fun fromStorage(raw: String?): AlbumCoverShape =
            entries.firstOrNull { it.name == raw } ?: ROUNDED_RECT
    }
}

enum class QuickCollectionType {
    FAVORITES,
    TRASH,
    VIDEOS,
    SCREENSHOTS,
    GIFS,
    DOCUMENTS,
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
)

/**
 * User-created virtual album stored in Room with non-destructive cross-references
 * and customizable M3E cover shapes.
 */
data class CustomAlbum(
    val id: Long,
    val name: String,
    val itemCount: Int,
    val coverUri: String?,
    val customCoverMediaId: Long?,
    val shapeStyle: AlbumCoverShape,
    val isPinned: Boolean,
    val sortOrder: Int,
    val updatedAtMillis: Long,
)

/**
 * Highlight summary for the 2x2 Collections quick cards and Search categories.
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
    val videoDefaultMuted: Boolean = true,
    val videoAutoPlay: Boolean = true,
    val albumSortOrder: AlbumSortOrder = AlbumSortOrder.RECENT,
    val pinnedBucketIds: Set<Long> = emptySet(),
    val hiddenBucketIds: Set<Long> = emptySet(),
    val trashRetentionDays: Int = 30,
    val stripExifOnShare: Boolean = false,
    val stackSimilarPhotos: Boolean = true,
    val pendingExpiredTrashCount: Int = 0,
    val onlineMapTilesEnabled: Boolean = true,
    val localAiIndexingEnabled: Boolean = true,
    val aiRequireCharging: Boolean = false,
    val autoCheckUpdates: Boolean = true,
)
