package io.github.wg2038.qinggallery.ui.moments

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsRediscoverSelectionTest {

    private fun item(id: Long, bucketId: Long) = MediaItem(
        id = id,
        contentUri = "content://media/$id",
        displayName = "$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1000L,
        width = 100,
        height = 100,
        durationMillis = 0L,
        bucketId = bucketId,
        bucketName = "bucket-$bucketId",
        relativePath = "DCIM/bucket-$bucketId",
        isFavorite = false,
        isTrashed = false,
    )

    @Test
    fun `selection is deterministic for a seed and excludes hero items`() {
        val items = (1L..12L).map { item(it, bucketId = it % 3) }
        val first = buildRediscoverSelection(
            items = items,
            excludeIds = setOf(1L, 2L),
            seed = 42L,
            limit = 6,
        )
        val second = buildRediscoverSelection(
            items = items,
            excludeIds = setOf(1L, 2L),
            seed = 42L,
            limit = 6,
        )
        assertEquals(first.map { it.id }, second.map { it.id })
        assertEquals(6, first.size)
        assertTrue(first.none { it.id == 1L || it.id == 2L })
    }

    @Test
    fun `selection diversifies folders and fills remaining slots for single-folder libraries`() {
        val multiBucket = (1L..20L).map { item(it, bucketId = it % 4) }
        val picked = buildRediscoverSelection(
            items = multiBucket,
            excludeIds = emptySet(),
            seed = 7L,
            limit = 6,
        )
        val counts = picked.groupingBy { it.bucketId }.eachCount()
        assertTrue(counts.values.max() <= 2)

        val singleBucket = (1L..10L).map { item(it, bucketId = 99L) }
        val fallback = buildRediscoverSelection(
            items = singleBucket,
            excludeIds = emptySet(),
            seed = 7L,
            limit = 6,
        )
        assertEquals(6, fallback.size)
        assertEquals(6, fallback.map { it.id }.distinct().size)
        assertNotEquals(rediscoverSeed(100, 10), rediscoverSeed(101, 10))
    }
}
