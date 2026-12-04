package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSyncDiffCalculatorTest {

    @Test
    fun `detects new, modified, favorite-toggled, and removed media items`() {
        val scanned = listOf(
            sampleItem(id = 1L, modified = 100L, favorite = false), // unchanged
            sampleItem(id = 2L, modified = 250L, favorite = false), // modified timestamp
            sampleItem(id = 3L, modified = 100L, favorite = true),  // favorite flipped
            sampleItem(id = 4L, modified = 300L, favorite = false), // brand new
        )
        val existing = listOf(
            MediaSyncStamp(id = 1L, dateModifiedSeconds = 100L, isFavorite = false, isTrashed = false),
            MediaSyncStamp(id = 2L, dateModifiedSeconds = 200L, isFavorite = false, isTrashed = false),
            MediaSyncStamp(id = 3L, dateModifiedSeconds = 100L, isFavorite = false, isTrashed = false),
            MediaSyncStamp(id = 99L, dateModifiedSeconds = 100L, isFavorite = false, isTrashed = false),
        )

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertTrue(delta.hasChanges)
        assertEquals(listOf(2L, 3L, 4L), delta.upserts.map { it.id })
        assertEquals(listOf(99L), delta.removedIds)
    }

    @Test
    fun `reports no changes when scanned snapshot matches existing stamps`() {
        val scanned = listOf(sampleItem(id = 1L, modified = 500L, favorite = true))
        val existing = listOf(
            MediaSyncStamp(id = 1L, dateModifiedSeconds = 500L, isFavorite = true, isTrashed = false),
        )

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertFalse(delta.hasChanges)
        assertTrue(delta.upserts.isEmpty())
        assertTrue(delta.removedIds.isEmpty())
    }

    private fun sampleItem(id: Long, modified: Long, favorite: Boolean): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = modified * 1000L,
        dateAddedSeconds = modified,
        dateModifiedSeconds = modified,
        sizeBytes = 1000L,
        width = 800,
        height = 600,
        durationMillis = 0L,
        bucketId = 10L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = favorite,
        isTrashed = false,
    )
}
