package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.MemoryCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class MemoriesClusterUseCaseTest {

    private val useCase = MemoriesClusterUseCase()
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 5) // Saturday

    @Test
    fun `computes on this day, last weekend, recent highlights, and flashback excluding trashed`() {
        val lastSunday = LocalDate.of(2026, 11, 29)
        val lastSaturday = LocalDate.of(2026, 11, 28)

        val items = listOf(
            // On this day (2024-12-05)
            item(1L, LocalDate.of(2024, 12, 5), isFavorite = false),
            // Trashed on this day should be excluded
            item(2L, LocalDate.of(2023, 12, 5), isTrashed = true),
            // Last weekend
            item(3L, lastSaturday, isFavorite = false),
            item(4L, lastSunday, isFavorite = true),
            // Recent highlight (within 14 days)
            item(5L, LocalDate.of(2026, 12, 3), isFavorite = true),
            // Flashback (> 45 days ago, 3 items in 2025-05)
            item(6L, LocalDate.of(2025, 5, 10)),
            item(7L, LocalDate.of(2025, 5, 11)),
            item(8L, LocalDate.of(2025, 5, 12)),
        )

        val clusters = useCase.computeMemories(items = items, today = today, zoneId = zone)

        val categories = clusters.map { it.category }.toSet()
        assertTrue(MemoryCategory.ON_THIS_DAY in categories)
        assertTrue(MemoryCategory.LAST_WEEKEND in categories)
        assertTrue(MemoryCategory.RECENT_HIGHLIGHTS in categories)
        assertTrue(MemoryCategory.FLASHBACK in categories)

        val onThisDay = clusters.first { it.category == MemoryCategory.ON_THIS_DAY }
        assertEquals(listOf(1L), onThisDay.items.map { it.id })
        assertFalse(onThisDay.items.any { it.isTrashed })

        val recent = clusters.first { it.category == MemoryCategory.RECENT_HIGHLIGHTS }
        // Favorites prioritized first
        assertTrue(recent.items.first().isFavorite)
    }

    private fun item(
        id: Long,
        date: LocalDate,
        isFavorite: Boolean = false,
        isTrashed: Boolean = false,
    ): MediaItem {
        val millis = date.atTime(12, 0).toInstant(zone).toEpochMilli()
        return MediaItem(
            id = id,
            contentUri = "content://media/external/images/media/$id",
            displayName = "IMG_$id.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = millis,
            dateAddedSeconds = millis / 1000L,
            dateModifiedSeconds = millis / 1000L,
            sizeBytes = 2048L,
            width = 1080,
            height = 1440,
            durationMillis = 0L,
            bucketId = 1L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = isFavorite,
            isTrashed = isTrashed,
        )
    }
}
