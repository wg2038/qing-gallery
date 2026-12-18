package io.github.wg2038.qinggallery.ui.photos.components

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DragToSelectAutoScrollTest {

    @Test
    fun `auto scroll speed is zero inside safe center band`() {
        assertEquals(0f, computeDragAutoScrollSpeed(500f, 1000f, 168f, 30f), 0.001f)
        assertEquals(0f, computeDragAutoScrollSpeed(168f, 1000f, 168f, 30f), 0.001f)
        assertEquals(0f, computeDragAutoScrollSpeed(832f, 1000f, 168f, 30f), 0.001f)
    }

    @Test
    fun `auto scroll speed clamps at maxSpeedPx when pointer drags past viewport bounds`() {
        // Far above the top edge: clamped to -maxSpeedPx, never unbounded.
        assertEquals(-30f, computeDragAutoScrollSpeed(-400f, 1000f, 168f, 30f), 0.001f)
        assertEquals(-30f, computeDragAutoScrollSpeed(0f, 1000f, 168f, 30f), 0.001f)

        // Far below the bottom edge: clamped to +maxSpeedPx, never unbounded.
        assertEquals(30f, computeDragAutoScrollSpeed(1500f, 1000f, 168f, 30f), 0.001f)
        assertEquals(30f, computeDragAutoScrollSpeed(1000f, 1000f, 168f, 30f), 0.001f)

        // Halfway into the top/bottom edge zone: half speed.
        assertEquals(-15f, computeDragAutoScrollSpeed(84f, 1000f, 168f, 30f), 0.001f)
        assertEquals(15f, computeDragAutoScrollSpeed(916f, 1000f, 168f, 30f), 0.001f)
    }

    @Test
    fun `short viewports clamp edge zone to half viewport height`() {
        assertEquals(-15f, computeDragAutoScrollSpeed(25f, 100f, 168f, 30f), 0.001f)
        assertEquals(15f, computeDragAutoScrollSpeed(75f, 100f, 168f, 30f), 0.001f)
        assertEquals(0f, computeDragAutoScrollSpeed(50f, 100f, 168f, 30f), 0.001f)
    }

    @Test
    fun `findMediaEntryIndexById resolves shifted anchor index by media id and ignores headers`() {
        fun sampleMedia(id: Long) = MediaItem(
            id = id,
            contentUri = "content://media/$id",
            displayName = "IMG_$id.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = 1_700_000_000_000L + id,
            dateAddedSeconds = 1_700_000_000L + id,
            dateModifiedSeconds = 1_700_000_000L + id,
            sizeBytes = 1024L,
            width = 1080,
            height = 1920,
            durationMillis = 0L,
            bucketId = 1L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )

        val header = TimelineEntry.DateHeader(
            stableKey = "header_1",
            title = "Today",
            itemIds = listOf(10L, 20L),
            itemCount = 2,
            dateEpochDay = 20_000L,
        )
        val initialEntries = listOf(
            header,
            TimelineEntry.MediaTile("m_10", sampleMedia(10L), "g1"),
            TimelineEntry.MediaTile("m_20", sampleMedia(20L), "g1"),
        )
        assertEquals(1, findMediaEntryIndexById(initialEntries, 10L))
        assertEquals(2, findMediaEntryIndexById(initialEntries, 20L))
        assertNull(findMediaEntryIndexById(initialEntries, 999L))

        // After a new photo is inserted at the top, anchorMediaId=20L resolves to its new index (3).
        val shiftedEntries = listOf(
            header,
            TimelineEntry.MediaTile("m_5", sampleMedia(5L), "g1"),
            TimelineEntry.MediaTile("m_10", sampleMedia(10L), "g1"),
            TimelineEntry.MediaTile("m_20", sampleMedia(20L), "g1"),
        )
        assertEquals(3, findMediaEntryIndexById(shiftedEntries, 20L))
    }
}
