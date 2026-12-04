package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

data class CollectionsSnapshot(
    val quickCards: List<QuickCollectionSummary> = emptyList(),
    val visibleAlbums: List<AlbumBucket> = emptyList(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
)

/**
 * Pure aggregation engine building the Collections 2x2 shortcut cards, device album grid,
 * pinned-first sorting, and in-app hidden folder separation (without creating `.nomedia`).
 */
class AlbumAggregationUseCase {

    fun aggregate(
        allItems: List<MediaItem>,
        sortOrder: AlbumSortOrder,
        pinnedBucketIds: Set<Long>,
        hiddenBucketIds: Set<Long>,
    ): CollectionsSnapshot {
        val activeItems = allItems.filter { !it.isTrashed }
        val trashedItems = allItems.filter { it.isTrashed }

        val favorites = activeItems.filter { it.isFavorite }
        val videos = activeItems.filter { it.mediaType == MediaType.VIDEO }
        val screenshots = activeItems.filter(::isScreenshot)

        val quickCards = listOf(
            QuickCollectionSummary(
                type = QuickCollectionType.FAVORITES,
                count = favorites.size,
                coverUri = favorites.firstOrNull()?.contentUri,
            ),
            QuickCollectionSummary(
                type = QuickCollectionType.TRASH,
                count = trashedItems.size,
                coverUri = trashedItems.firstOrNull()?.contentUri,
            ),
            QuickCollectionSummary(
                type = QuickCollectionType.VIDEOS,
                count = videos.size,
                coverUri = videos.firstOrNull()?.contentUri,
            ),
            QuickCollectionSummary(
                type = QuickCollectionType.SCREENSHOTS,
                count = screenshots.size,
                coverUri = screenshots.firstOrNull()?.contentUri,
            ),
        )

        val albums = activeItems
            .groupBy { it.bucketId }
            .map { (bucketId, bucketItems) ->
                val sorted = bucketItems.sortedByDescending { it.effectiveDateMillis }
                val latest = sorted.first()
                AlbumBucket(
                    bucketId = bucketId,
                    bucketName = latest.bucketName,
                    relativePath = latest.relativePath,
                    itemCount = sorted.size,
                    coverUri = latest.contentUri,
                    latestDateMillis = latest.effectiveDateMillis,
                    isPinned = bucketId in pinnedBucketIds,
                    isHidden = bucketId in hiddenBucketIds,
                )
            }

        val comparator = when (sortOrder) {
            AlbumSortOrder.RECENT -> compareByDescending<AlbumBucket> { it.isPinned }
                .thenByDescending { it.latestDateMillis }
                .thenBy { it.bucketName.lowercase() }

            AlbumSortOrder.COUNT_DESC -> compareByDescending<AlbumBucket> { it.isPinned }
                .thenByDescending { it.itemCount }
                .thenByDescending { it.latestDateMillis }

            AlbumSortOrder.NAME_ASC -> compareByDescending<AlbumBucket> { it.isPinned }
                .thenBy { it.bucketName.lowercase() }
        }

        val sortedAlbums = albums.sortedWith(comparator)
        return CollectionsSnapshot(
            quickCards = quickCards,
            visibleAlbums = sortedAlbums.filterNot { it.isHidden },
            hiddenAlbums = sortedAlbums.filter { it.isHidden },
        )
    }

    fun filterForQuickCollection(
        allItems: List<MediaItem>,
        type: QuickCollectionType,
    ): List<MediaItem> = when (type) {
        QuickCollectionType.FAVORITES -> allItems.filter { !it.isTrashed && it.isFavorite }
        QuickCollectionType.TRASH -> allItems.filter { it.isTrashed }
        QuickCollectionType.VIDEOS -> allItems.filter { !it.isTrashed && it.mediaType == MediaType.VIDEO }
        QuickCollectionType.SCREENSHOTS -> allItems.filter { !it.isTrashed && isScreenshot(it) }
        QuickCollectionType.GIFS -> allItems.filter { !it.isTrashed && it.isAnimatedOrGif }
        QuickCollectionType.DOCUMENTS -> allItems.filter { !it.isTrashed && isDocumentLike(it) }
    }

    companion object {
        fun isScreenshot(item: MediaItem): Boolean {
            val path = item.relativePath.lowercase()
            val bucket = item.bucketName.lowercase()
            val name = item.displayName.lowercase()
            return path.contains("screenshots") ||
                bucket == "screenshots" ||
                bucket.contains("截屏") ||
                bucket.contains("截图") ||
                name.startsWith("screenshot")
        }

        fun isDocumentLike(item: MediaItem): Boolean {
            if (item.mediaType != MediaType.IMAGE) return false
            val path = item.relativePath.lowercase()
            val bucket = item.bucketName.lowercase()
            val name = item.displayName.lowercase()
            return path.contains("documents") ||
                path.contains("scan") ||
                bucket.contains("doc") ||
                bucket.contains("scan") ||
                bucket.contains("文档") ||
                bucket.contains("扫描") ||
                name.contains("scan") ||
                name.contains("doc") ||
                name.contains("receipt") ||
                name.contains("ticket")
        }
    }
}
