package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumAggregationUseCaseTest {

    private val useCase = AlbumAggregationUseCase()

    @Test
    fun `aggregates quick summaries and separates hidden and pinned buckets`() {
        val items = listOf(
            media(id = 1L, bucketId = 10L, bucket = "Camera", dateMs = 1000L, fav = true),
            media(id = 2L, bucketId = 10L, bucket = "Camera", dateMs = 2000L, type = MediaType.VIDEO),
            media(
                id = 3L,
                bucketId = 20L,
                bucket = "Screenshots",
                path = "Pictures/Screenshots/",
                dateMs = 3000L,
            ),
            media(id = 4L, bucketId = 30L, bucket = "PrivateDocs", dateMs = 5000L),
            media(
                id = 5L,
                bucketId = 10L,
                bucket = "Camera",
                dateMs = 6000L,
                mimeType = "image/gif",
                locationLabel = "Hangzhou · China",
            ),
            media(
                id = 6L,
                bucketId = 10L,
                bucket = "Camera",
                dateMs = 7000L,
                mimeType = "image/gif",
                trashed = true,
            ),
            media(id = 7L, bucketId = 10L, bucket = "Camera", dateMs = 9000L, trashed = true),
        )

        val snapshot = useCase.aggregate(
            allItems = items,
            pinnedBucketIds = setOf(10L),
            hiddenBucketIds = setOf(30L),
        )

        val countByType = snapshot.quickCards.associate { it.type to it.count }
        assertEquals(5, snapshot.quickCards.size)
        assertEquals(1, countByType[QuickCollectionType.FAVORITES])
        assertEquals(2, countByType[QuickCollectionType.TRASH])
        assertEquals(1, countByType[QuickCollectionType.VIDEOS])
        assertEquals(1, countByType[QuickCollectionType.SCREENSHOTS])
        assertEquals(1, countByType[QuickCollectionType.GIFS])
        assertEquals(1, snapshot.placesCount)

        // Hidden bucket 30 is separated cleanly
        assertEquals(listOf(30L), snapshot.hiddenAlbums.map { it.bucketId })
        // Pinned bucket 10 sorts first even though bucket 20 has newer dateMs
        assertEquals(listOf(10L, 20L), snapshot.visibleAlbums.map { it.bucketId })
        assertTrue(snapshot.visibleAlbums.first().isPinned)
    }

    @Test
    fun `sorts visible albums by pinned first then latest update descending`() {
        val items = listOf(
            media(id = 1L, bucketId = 1L, bucket = "Zeta", dateMs = 100L),
            media(id = 2L, bucketId = 2L, bucket = "Alpha", dateMs = 200L),
            media(id = 3L, bucketId = 2L, bucket = "Alpha", dateMs = 300L),
        )

        val pinnedFirst = useCase.aggregate(
            allItems = items,
            pinnedBucketIds = setOf(1L),
            hiddenBucketIds = emptySet(),
        )
        assertEquals(listOf("Zeta", "Alpha"), pinnedFirst.visibleAlbums.map { it.bucketName })

        val recentFirst = useCase.aggregate(
            allItems = items,
            pinnedBucketIds = emptySet(),
            hiddenBucketIds = emptySet(),
        )
        assertEquals(listOf("Alpha", "Zeta"), recentFirst.visibleAlbums.map { it.bucketName })
    }

    private fun media(
        id: Long,
        bucketId: Long,
        bucket: String,
        dateMs: Long,
        type: MediaType = MediaType.IMAGE,
        mimeType: String? = null,
        path: String = "DCIM/$bucket/",
        fav: Boolean = false,
        trashed: Boolean = false,
        locationLabel: String? = null,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "ITEM_$id",
        mimeType = mimeType ?: if (type == MediaType.VIDEO) "video/mp4" else "image/jpeg",
        mediaType = type,
        dateTakenMillis = dateMs,
        dateAddedSeconds = dateMs / 1000L,
        dateModifiedSeconds = dateMs / 1000L,
        sizeBytes = 1024L,
        width = 1080,
        height = 1080,
        durationMillis = if (type == MediaType.VIDEO) 5000L else 0L,
        bucketId = bucketId,
        bucketName = bucket,
        relativePath = path,
        isFavorite = fav,
        isTrashed = trashed,
        locationLabel = locationLabel,
    )
}
