package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSyncDiffCalculatorTest {

    @Test
    fun `detects new, modified, favorite-toggled, and removed media items`() {
        val scanned = listOf(
            stamp(id = 1L, modified = 100L), // unchanged
            stamp(id = 2L, modified = 250L), // modified timestamp
            stamp(id = 3L, modified = 100L, favorite = true), // favorite flipped
            stamp(id = 4L, modified = 300L), // brand new
        )
        val existing = listOf(
            stamp(id = 1L, modified = 100L),
            stamp(id = 2L, modified = 200L),
            stamp(id = 3L, modified = 100L),
            stamp(id = 99L, modified = 100L),
        )

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertTrue(delta.hasChanges)
        assertEquals(listOf(2L, 3L, 4L), delta.upsertIds)
        assertEquals(listOf(99L), delta.removedIds)
    }

    @Test
    fun `reports no changes when scanned snapshot matches existing stamps`() {
        val scanned = listOf(stamp(id = 1L, modified = 500L, favorite = true))
        val existing = listOf(stamp(id = 1L, modified = 500L, favorite = true))

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertFalse(delta.hasChanges)
        assertTrue(delta.upsertIds.isEmpty())
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `detects trash state flips and keeps ids unique`() {
        val scanned = listOf(
            stamp(id = 7L, modified = 10L, trashed = true),
            stamp(id = 7L, modified = 10L, trashed = true),
            stamp(id = 8L, modified = 10L, trashed = true),
        )
        val existing = listOf(stamp(id = 7L, modified = 10L), stamp(id = 8L, modified = 10L))

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertEquals(listOf(7L, 8L), delta.upsertIds)
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `force full replace upserts every scanned id`() {
        val scanned = listOf(stamp(id = 1L, modified = 1L), stamp(id = 2L, modified = 2L))
        val existing = listOf(stamp(id = 1L, modified = 1L), stamp(id = 2L, modified = 2L))

        val delta = MediaSyncDiffCalculator.calculate(
            scannedStamps = scanned,
            existingStamps = existing,
            forceFullReplace = true,
        )

        assertEquals(listOf(1L, 2L), delta.upsertIds)
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `empty snapshot removes every cached id`() {
        val existing = listOf(stamp(id = 5L, modified = 1L), stamp(id = 6L, modified = 1L))

        val delta = MediaSyncDiffCalculator.calculate(emptyList(), existing)

        assertTrue(delta.upsertIds.isEmpty())
        assertEquals(listOf(5L, 6L), delta.removedIds)
    }

    private fun stamp(
        id: Long,
        modified: Long,
        favorite: Boolean = false,
        trashed: Boolean = false,
    ): MediaSyncStamp = MediaSyncStamp(
        id = id,
        dateModifiedSeconds = modified,
        isFavorite = favorite,
        isTrashed = trashed,
    )
}
