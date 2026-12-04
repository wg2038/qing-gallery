package io.github.wg2038.qinggallery.domain.model

import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig

enum class AlbumSortOrder {
    RECENT,
    COUNT_DESC,
    NAME_ASC,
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
)
