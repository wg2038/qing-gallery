package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

data class CollectionsSnapshot(
    val quickCards: List<QuickCollectionSummary> = emptyList(),
    val visibleAlbums: List<AlbumBucket> = emptyList(),
    val hiddenAlbums: List<AlbumBucket> = emptyList(),
    val placesCount: Int = 0,
)

/**
 * Pure aggregation engine building smart collection summaries, device album grid,
 * pinned-first ordering, and in-app hidden folder separation (without creating `.nomedia`).
 */
class AlbumAggregationUseCase {

    fun aggregate(
        allItems: List<MediaItem>,
        pinnedBucketIds: Set<Long>,
        hiddenBucketIds: Set<Long>,
    ): CollectionsSnapshot {
        val activeItems = allItems.filter { !it.isTrashed }
        val trashedItems = allItems.filter { it.isTrashed }

        val favorites = activeItems.filter { it.isFavorite }
        val videos = activeItems.filter { it.mediaType == MediaType.VIDEO }
        val screenshots = activeItems.filter(::isScreenshot)
        val gifs = activeItems.filter { it.isAnimatedOrGif }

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
            QuickCollectionSummary(
                type = QuickCollectionType.GIFS,
                count = gifs.size,
                coverUri = gifs.firstOrNull()?.contentUri,
            ),
        )

        val rawAlbums = activeItems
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
                    coverDateModifiedSeconds = latest.dateModifiedSeconds,
                )
            }

        val (visibleAlbums, hiddenAlbums) = sortAndSplitBuckets(
            buckets = rawAlbums,
            pinnedBucketIds = pinnedBucketIds,
            hiddenBucketIds = hiddenBucketIds,
        )
        return CollectionsSnapshot(
            quickCards = quickCards,
            visibleAlbums = visibleAlbums,
            hiddenAlbums = hiddenAlbums,
            placesCount = LocationClusterUseCase.countDistinctPlaces(activeItems),
        )
    }

    fun sortAndSplitBuckets(
        buckets: List<AlbumBucket>,
        pinnedBucketIds: Set<Long>,
        hiddenBucketIds: Set<Long>,
    ): Pair<List<AlbumBucket>, List<AlbumBucket>> {
        val annotated = buckets.map { album ->
            album.copy(
                isPinned = album.bucketId in pinnedBucketIds,
                isHidden = album.bucketId in hiddenBucketIds,
            )
        }
        val sortedAlbums = annotated.sortedWith(ALBUM_BUCKET_COMPARATOR)
        return sortedAlbums.filterNot { it.isHidden } to sortedAlbums.filter { it.isHidden }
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
        QuickCollectionType.DOWNLOADS -> allItems.filter { !it.isTrashed && isDownload(it) }
    }

    companion object {
        private val ALBUM_BUCKET_COMPARATOR = compareByDescending<AlbumBucket> { it.isPinned }
            .thenByDescending { !it.isPinned && isDefaultCameraBucket(it) }
            .thenByDescending { it.latestDateMillis }
            .thenBy { it.bucketName.lowercase() }

        fun isDownload(item: MediaItem): Boolean {
            val path = item.relativePath.lowercase()
            val bucket = item.bucketName.lowercase()
            return path.startsWith("download/") || path.contains("/download/") ||
                bucket == "download" || bucket.contains("下載") || bucket.contains("下载")
        }

        fun isDefaultCameraBucket(album: AlbumBucket): Boolean =
            album.bucketName.equals("Camera", ignoreCase = true) ||
                album.relativePath.trimEnd('/').equals("DCIM/Camera", ignoreCase = true)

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
    }
}
