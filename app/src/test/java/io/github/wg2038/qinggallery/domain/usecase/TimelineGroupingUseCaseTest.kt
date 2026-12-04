package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class TimelineGroupingUseCaseTest {

    private val useCase = TimelineGroupingUseCase()
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 5)

    @Test
    fun `standard 3-col mode groups by day with Today and Yesterday headers`() {
        val items = listOf(
            sampleItem(id = 1L, day = today, hour = 11),
            sampleItem(id = 2L, day = today, hour = 9),
            sampleItem(id = 3L, day = today.minusDays(1), hour = 15),
            sampleItem(id = 4L, day = today.minusDays(5), hour = 18),
        )

        val feed = useCase.buildTimeline(
            items = items,
            densityMode = GridDensityMode.STANDARD_3,
            today = today,
            zoneId = zone,
        )

        val headers = feed.entries.filterIsInstance<TimelineEntry.DateHeader>()
        assertEquals(3, headers.size)
        assertEquals("Today", headers[0].title)
        assertEquals(listOf(1L, 2L), headers[0].itemIds)
        assertEquals("Yesterday", headers[1].title)
        assertEquals(listOf(3L), headers[1].itemIds)
        assertEquals(3, feed.sections.size)
        assertEquals(0, feed.sections[0].entryIndex)
        assertEquals(3, feed.sections[1].entryIndex)
    }

    @Test
    fun `monthly 5-col mode merges multiple days in same month under one header`() {
        val items = listOf(
            sampleItem(id = 10L, day = LocalDate.of(2026, 12, 5), hour = 10),
            sampleItem(id = 11L, day = LocalDate.of(2026, 12, 2), hour = 14),
            sampleItem(id = 12L, day = LocalDate.of(2026, 11, 20), hour = 8),
        )

        val feed = useCase.buildTimeline(
            items = items,
            densityMode = GridDensityMode.MONTHLY_5,
            today = today,
            zoneId = zone,
        )

        val headers = feed.entries.filterIsInstance<TimelineEntry.DateHeader>()
        assertEquals(2, headers.size)
        assertEquals(listOf(10L, 11L), headers[0].itemIds)
        assertEquals(listOf(12L), headers[1].itemIds)
        assertEquals(5, feed.entries.size)
    }

    @Test
    fun `empty input yields empty timeline feed`() {
        val feed = useCase.buildTimeline(
            items = emptyList(),
            densityMode = GridDensityMode.COMPACT_4,
            today = today,
            zoneId = zone,
        )

        assertTrue(feed.isEmpty)
        assertTrue(feed.sections.isEmpty())
    }

    private fun sampleItem(id: Long, day: LocalDate, hour: Int): MediaItem {
        val millis = day.atTime(hour, 0).toInstant(zone).toEpochMilli()
        return MediaItem(
            id = id,
            contentUri = "content://media/external/images/media/$id",
            displayName = "IMG_$id.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = millis,
            dateAddedSeconds = millis / 1000L,
            dateModifiedSeconds = millis / 1000L,
            sizeBytes = 1024L,
            width = 1080,
            height = 1920,
            durationMillis = 0L,
            bucketId = 100L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )
    }
}
