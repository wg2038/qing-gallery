package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsCurationUseCaseTest {

    private val useCase = MomentsCurationUseCase()
    private val zone = ZoneOffset.UTC

    private fun media(
        id: Long,
        date: LocalDate,
        bucketId: Long = 10L,
        bucketName: String = "Camera",
        relativePath: String = "DCIM/Camera/",
        displayName: String = "IMG_$id.jpg",
        mimeType: String = "image/jpeg",
        mediaType: MediaType = MediaType.IMAGE,
        isFavorite: Boolean = false,
        width: Int = 4000,
        height: Int = 3000,
        latitude: Double? = null,
        longitude: Double? = null,
        locationLabel: String? = null,
        isTrashed: Boolean = false,
        hasCameraExif: Boolean = true,
    ): MediaItem {
        val millis = date.atTime(12, 0).toInstant(zone).toEpochMilli()
        return MediaItem(
            id = id,
            contentUri = "content://media/$id",
            displayName = displayName,
            mimeType = mimeType,
            mediaType = mediaType,
            dateTakenMillis = millis,
            dateAddedSeconds = millis / 1000L,
            dateModifiedSeconds = millis / 1000L,
            sizeBytes = 1_000L,
            width = width,
            height = height,
            durationMillis = if (mediaType == MediaType.VIDEO) 5_000L else 0L,
            bucketId = bucketId,
            bucketName = bucketName,
            relativePath = relativePath,
            isFavorite = isFavorite,
            isTrashed = isTrashed,
            latitude = latitude,
            longitude = longitude,
            locationLabel = locationLabel,
            hasCameraExif = hasCameraExif,
        )
    }

    @Test
    fun `keeps every image with camera exif regardless of folder or mime`() {
        val items = listOf(
            media(1L, LocalDate.of(2026, 5, 1)),
            media(
                2L,
                LocalDate.of(2026, 5, 1),
                bucketId = 20L,
                bucketName = "Screenshots",
                relativePath = "Pictures/Screenshots/",
                displayName = "Screenshot_2.png",
            ),
            media(
                4L,
                LocalDate.of(2026, 5, 1),
                bucketId = 30L,
                bucketName = "Download",
                relativePath = "Download/",
            ),
            media(8L, LocalDate.of(2026, 5, 1), isTrashed = true),
            media(9L, LocalDate.of(2026, 5, 1), hasCameraExif = false),
        )

        assertEquals(
            setOf(1L, 2L, 4L),
            useCase.filterMemoryCandidates(items).map { it.id }.toSet(),
        )
        assertTrue(useCase.filterMemoryCandidates(items.filter { it.id == 9L }).isEmpty())
    }

    @Test
    fun `keeps tiny images when they carry camera exif`() {
        val date = LocalDate.of(2026, 5, 1)
        val items = listOf(
            media(1L, date, width = 1024, height = 768),
            media(2L, date, width = 511, height = 1000),
            media(3L, date, width = 0, height = 0),
            media(4L, date, width = 300, height = 300, hasCameraExif = false),
        )

        assertEquals(setOf(1L, 2L, 3L), useCase.filterMemoryCandidates(items).map { it.id }.toSet())
    }

    @Test
    fun `filters files without explicit camera exif and videos`() {
        val date = LocalDate.of(2026, 5, 1)
        val items = listOf(
            media(1L, date),
            media(2L, date, hasCameraExif = false),
            media(3L, date, mediaType = MediaType.VIDEO, hasCameraExif = true),
        )

        assertEquals(listOf(1L), useCase.filterMemoryCandidates(items).map { it.id })
    }

    @Test
    fun `date diverse batch prefers one photo per day and relaxes only when dates are scarce`() {
        val multiDate = (0..5).flatMap { offset ->
            val date = LocalDate.of(2026, 3, 1).plusDays(offset.toLong())
            listOf(media(offset * 10L + 1L, date), media(offset * 10L + 2L, date))
        }
        val spread = useCase.pickDateDiverseBatch(multiDate, limit = 6, zone = zone)
        assertEquals(6, spread.size)
        assertEquals(
            6,
            spread.map { Instant.ofEpochMilli(it.effectiveDateMillis).atZone(zone).toLocalDate() }
                .distinct()
                .size,
        )

        val scarceDates = listOf(
            media(101L, LocalDate.of(2026, 4, 1)),
            media(102L, LocalDate.of(2026, 4, 1)),
            media(103L, LocalDate.of(2026, 4, 1)),
            media(104L, LocalDate.of(2026, 4, 2)),
            media(105L, LocalDate.of(2026, 4, 2)),
            media(106L, LocalDate.of(2026, 4, 2)),
            media(107L, LocalDate.of(2026, 4, 3)),
            media(108L, LocalDate.of(2026, 4, 3)),
        )
        val relaxed = useCase.pickDateDiverseBatch(scarceDates, limit = 6, zone = zone)
        assertEquals(6, relaxed.size)
        assertEquals(6, relaxed.map { it.id }.distinct().size)
        assertTrue(
            relaxed.map { Instant.ofEpochMilli(it.effectiveDateMillis).atZone(zone).toLocalDate() }
                .distinct()
                .size <= 3,
        )
    }

    @Test
    fun `on this day matches exact dates from previous years and lists spans`() {
        val today = LocalDate.of(2026, 5, 15)
        val items = listOf(
            media(1L, LocalDate.of(2024, 5, 15)),
            media(2L, LocalDate.of(2023, 5, 15)),
            media(3L, LocalDate.of(2026, 5, 15)),
        )

        val story = useCase.buildMemoryStories(items, today, zone, "Unknown")
            .first { it.kind == MemoryStoryKind.ON_THIS_DAY }

        assertEquals(setOf(1L, 2L), story.items.map { it.id }.toSet())
        assertEquals(listOf(2023, 2024), story.years)
        assertEquals(2, story.count)
    }

    @Test
    fun `falls back from on this day to same week then last year month then recent`() {
        val today = LocalDate.of(2026, 5, 15)

        val sameWeek = useCase.buildMemoryStories(
            listOf(
                media(1L, LocalDate.of(2024, 5, 13)),
                media(2L, LocalDate.of(2025, 5, 18)),
            ),
            today,
            zone,
            "Unknown",
        ).first()
        assertEquals(MemoryStoryKind.THIS_WEEK_YEARS_AGO, sameWeek.kind)
        assertEquals(setOf(1L, 2L), sameWeek.items.map { it.id }.toSet())

        val lastYearMonth = useCase.buildMemoryStories(
            listOf(media(3L, LocalDate.of(2025, 5, 1))),
            today,
            zone,
            "Unknown",
        ).first()
        assertEquals(MemoryStoryKind.LAST_YEAR_THIS_MONTH, lastYearMonth.kind)
        assertEquals(listOf(3L), lastYearMonth.items.map { it.id })

        val recent = useCase.buildMemoryStories(
            listOf(media(4L, LocalDate.of(2026, 5, 1))),
            today,
            zone,
            "Unknown",
        ).first()
        assertEquals(MemoryStoryKind.RECENT_HIGHLIGHT, recent.kind)
        assertEquals(listOf(4L), recent.items.map { it.id })
    }

    @Test
    fun `infers home city and clusters away trips within 48 hours with at least three photos`() {
        val today = LocalDate.of(2026, 6, 1)
        val home = (1L..8L).map { id ->
            media(
                id,
                LocalDate.of(2026, 1, 1).plusDays(id),
                latitude = 31.23,
                longitude = 121.47,
                locationLabel = "Shanghai · China",
            )
        }
        val trip = listOf(
            media(
                101L,
                LocalDate.of(2026, 3, 1),
                latitude = 30.27,
                longitude = 120.15,
                locationLabel = "Hangzhou · China",
            ),
            media(
                102L,
                LocalDate.of(2026, 3, 2),
                latitude = 30.27,
                longitude = 120.15,
                locationLabel = "Hangzhou · China",
            ),
            media(
                103L,
                LocalDate.of(2026, 3, 3),
                latitude = 30.27,
                longitude = 120.15,
                locationLabel = "Hangzhou · China",
            ),
            media(
                104L,
                LocalDate.of(2026, 3, 3),
                latitude = 30.27,
                longitude = 120.15,
                locationLabel = "Hangzhou · China",
            ),
        )
        val shortStop = listOf(
            media(
                201L,
                LocalDate.of(2026, 4, 1),
                latitude = 32.06,
                longitude = 118.79,
                locationLabel = "Nanjing · China",
            ),
            media(
                202L,
                LocalDate.of(2026, 4, 1),
                latitude = 32.06,
                longitude = 118.79,
                locationLabel = "Nanjing · China",
            ),
        )

        val trips = useCase.buildMemoryStories(home + trip + shortStop, today, zone, "Unknown")
            .filter { it.kind == MemoryStoryKind.TRIP }

        assertEquals(1, trips.size)
        val hangzhou = trips.first()
        assertEquals("Hangzhou", hangzhou.cityName)
        assertEquals(setOf(101L, 102L, 103L, 104L), hangzhou.items.map { it.id }.toSet())
        assertEquals(3, hangzhou.dayCount)
    }

    @Test
    fun `splits away visits with more than 48 hours between photos`() {
        val today = LocalDate.of(2026, 6, 1)
        val home = (1L..8L).map { id ->
            media(
                id,
                LocalDate.of(2026, 1, 1).plusDays(id),
                locationLabel = "Shanghai · China",
            )
        }
        val firstVisit = listOf(101L, 102L, 103L).map { id ->
            media(id, LocalDate.of(2026, 3, 1), locationLabel = "Hangzhou · China")
        }
        val secondVisit = listOf(201L, 202L, 203L).map { id ->
            media(id, LocalDate.of(2026, 3, 8), locationLabel = "Hangzhou · China")
        }

        val trips = useCase.buildMemoryStories(home + firstVisit + secondVisit, today, zone, "Unknown")
            .filter { it.kind == MemoryStoryKind.TRIP }

        assertEquals(2, trips.size)
        assertEquals(setOf(3, 3), trips.map { it.count }.toSet())
    }

    @Test
    fun `event burst requires at least twelve camera photos on one local day`() {
        val today = LocalDate.of(2026, 6, 1)
        val burstDay = LocalDate.of(2026, 5, 10)
        val quietDay = LocalDate.of(2026, 5, 11)
        val items = (1L..12L).map { id -> media(id, burstDay) } +
            (13L..23L).map { id -> media(id, quietDay) }

        val stories = useCase.buildMemoryStories(items, today, zone, "Unknown")
        val bursts = stories.filter { it.kind == MemoryStoryKind.EVENT_BURST }

        assertEquals(1, bursts.size)
        assertEquals(12, bursts.first().count)
        assertTrue(bursts.first().items.all { it.effectiveDateMillis in burstDayRange(burstDay) })
    }

    private fun burstDayRange(date: LocalDate): LongRange {
        val start = date.atStartOfDay().toInstant(zone).toEpochMilli()
        val end = date.plusDays(1).atStartOfDay().toInstant(zone).toEpochMilli() - 1
        return start..end
    }

    @Test
    fun `favorites spotlight appears for four favorites and rotates cover by date`() {
        val today = LocalDate.of(2026, 5, 15)
        val favorites = (1L..5L).map { id ->
            media(id, LocalDate.of(2025, 1, 1).plusDays(id), isFavorite = true)
        }
        val stories = useCase.buildMemoryStories(favorites, today, zone, "Unknown")
        val spotlight = stories.first { it.kind == MemoryStoryKind.FAVORITES }
        assertEquals(5, spotlight.count)
        assertTrue(spotlight.cover.id in 1L..5L)
        val nextDay = useCase.buildMemoryStories(favorites, today.plusDays(1), zone, "Unknown")
            .first { it.kind == MemoryStoryKind.FAVORITES }
        assertNotEquals(spotlight.cover.id, nextDay.cover.id)
    }

    @Test
    fun `year capsules aggregate by year with count cover and timestamp bounds`() {
        val items = listOf(
            media(1L, LocalDate.of(2022, 3, 1)),
            media(2L, LocalDate.of(2024, 5, 1)),
            media(3L, LocalDate.of(2024, 6, 1), isFavorite = true),
            media(4L, LocalDate.of(2025, 7, 1)),
            media(5L, LocalDate.of(2025, 7, 10)),
            media(6L, LocalDate.of(2025, 7, 20)),
        )

        val capsules = useCase.buildYearCapsules(items, zone)

        assertEquals(listOf(2025, 2024, 2022), capsules.map { it.year })
        assertEquals(listOf(3, 2, 1), capsules.map { it.count })
        val capsule2024 = capsules[1]
        assertEquals(3L, capsule2024.cover.id)
        assertEquals(
            media(2L, LocalDate.of(2024, 5, 1)).effectiveDateMillis,
            capsule2024.startMillis,
        )
        assertEquals(
            media(3L, LocalDate.of(2024, 6, 1)).effectiveDateMillis,
            capsule2024.endMillis,
        )
    }

    @Test
    fun `rediscover deck is deterministic unique across a round and next round excludes last batch`() {
        val candidates = (1L..12L).map { id ->
            media(
                id,
                LocalDate.of(2026, 1, 1).plusDays(id % 6),
                width = 4000,
                height = 3000,
            )
        } + media(
            99L,
            LocalDate.of(2026, 2, 1),
            bucketName = "Screenshots",
            relativePath = "Pictures/Screenshots/",
            displayName = "Screenshot_99.png",
            hasCameraExif = false,
        )

        val deck = useCase.buildRediscoverDeck(candidates, seed = 42L, limit = 6, zone = zone)
        val repeated = useCase.buildRediscoverDeck(candidates, seed = 42L, limit = 6, zone = zone)

        assertEquals(deck.map { it.id }, repeated.map { it.id })
        assertEquals(12, deck.size)
        assertEquals(12, deck.map { it.id }.distinct().size)
        assertTrue(deck.none { it.id == 99L })

        val firstBatch = deck.take(6)
        val secondBatch = deck.drop(6).take(6)
        assertEquals(
            6,
            firstBatch.map { Instant.ofEpochMilli(it.effectiveDateMillis).atZone(zone).toLocalDate() }
                .distinct()
                .size,
        )
        assertTrue(firstBatch.map { it.id }.toSet().intersect(secondBatch.map { it.id }.toSet()).isEmpty())

        val lastBatchIds = secondBatch.map { it.id }.toSet()
        val nextRound = useCase.buildRediscoverDeck(
            candidates = candidates,
            seed = 43L,
            limit = 6,
            zone = zone,
            firstBatchExcludeIds = lastBatchIds,
        )
        assertTrue(nextRound.take(6).none { it.id in lastBatchIds })
    }

    @Test
    fun `year capsules include every photo with camera exif including downloads`() {
        val items = listOf(
            media(1L, LocalDate.of(2024, 5, 15)),
            media(
                2L,
                LocalDate.of(2023, 6, 1),
                bucketName = "Downloads",
                relativePath = "Download/",
                displayName = "downloaded.jpg",
            ),
        )

        val curation = useCase.curate(
            visibleItems = items,
            today = LocalDate.of(2026, 5, 15),
            zone = zone,
            coordinateFallbackTitle = "Unknown",
        )

        assertEquals(listOf(2024, 2023), curation.yearCapsules.map { it.year })
        assertEquals(listOf(1, 1), curation.yearCapsules.map { it.count })
    }

    @Test
    fun `curate combines stories and capsules within story cap`() {
        val today = LocalDate.of(2026, 5, 15)
        val items = (1L..18L).map { id ->
            media(
                id,
                LocalDate.of(2024, 5, 15).minusDays(id % 4),
                locationLabel = if (id <= 12) "Shanghai · China" else "Hangzhou · China",
                isFavorite = id % 5 == 0L,
            )
        }

        val curation = useCase.curate(
            visibleItems = items,
            today = today,
            zone = zone,
            coordinateFallbackTitle = "Unknown",
        )

        assertTrue(curation.stories.isNotEmpty())
        assertTrue(curation.stories.size <= 6)
        assertTrue(curation.yearCapsules.isNotEmpty())
        assertTrue(curation.candidatePool.isNotEmpty())
    }

    @Test
    fun `buildRediscoverDeck scales to large libraries with date diversity and supports alreadyFiltered`() {
        val start = LocalDate.of(2024, 1, 1)
        val candidates = (1L..5_000L).map { id ->
            media(
                id = id,
                date = start.plusDays(id % 365L),
                width = 4000,
                height = 3000,
            )
        }
        val filtered = useCase.filterMemoryCandidates(candidates)

        val startNanos = System.nanoTime()
        val deck = useCase.buildRediscoverDeck(
            candidates = filtered,
            seed = 12345L,
            limit = 6,
            zone = zone,
            alreadyFiltered = true,
        )
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertEquals(5_000, deck.size)
        assertEquals(5_000, deck.map { it.id }.distinct().size)
        assertTrue("Expected O(N log N) deck build under 2000ms, took ${elapsedMs}ms", elapsedMs < 2_000L)

        // First 20 consecutive 6-item batches should each span 6 distinct calendar days.
        for (batchIndex in 0 until 20) {
            val slice = deck.subList(batchIndex * 6, batchIndex * 6 + 6)
            val distinctDays = slice
                .map { Instant.ofEpochMilli(it.effectiveDateMillis).atZone(zone).toLocalDate() }
                .distinct()
                .size
            assertEquals("Batch $batchIndex should have 6 distinct dates", 6, distinctDays)
        }

        // Skipping filterMemoryCandidates on an already-filtered pool produces the exact same deck.
        val deckWithFilter = useCase.buildRediscoverDeck(
            candidates = filtered,
            seed = 12345L,
            limit = 6,
            zone = zone,
            alreadyFiltered = false,
        )
        assertEquals(deckWithFilter.map { it.id }, deck.map { it.id })
    }


    @Test
    fun `splits away cities within 48 hours into separate trip cards`() {
        val today = LocalDate.of(2026, 6, 1)
        val home = (1L..8L).map { id ->
            media(id, LocalDate.of(2026, 1, 1).plusDays(id), locationLabel = "Shanghai · China")
        }
        val hangzhou = (101L..103L).map { id ->
            media(id, LocalDate.of(2026, 3, 1), locationLabel = "Hangzhou · China")
        }
        val tokyo = (201L..203L).map { id ->
            media(id, LocalDate.of(2026, 3, 2), locationLabel = "Tokyo · Japan")
        }

        val trips = useCase.buildMemoryStories(home + hangzhou + tokyo, today, zone, "Unknown")
            .filter { it.kind == MemoryStoryKind.TRIP }

        assertEquals(2, trips.size)
        assertEquals(setOf("Hangzhou", "Tokyo"), trips.mapNotNull { it.cityName }.toSet())
        assertTrue(trips.all { trip -> trip.items.all { it.locationLabel == trip.items.first().locationLabel } })
    }

    @Test
    fun `session burst groups continuous shots without mixing places`() {
        val today = LocalDate.of(2026, 6, 1)
        val base = LocalDate.of(2026, 5, 10).atTime(10, 0).toInstant(zone).toEpochMilli()
        val burst = (1L..10L).map { id ->
            media(id, LocalDate.of(2026, 5, 10), locationLabel = "Shanghai · China").copy(
                dateTakenMillis = base + id * 60_000L,
                dateAddedSeconds = (base + id * 60_000L) / 1000L,
            )
        }
        val otherCity = media(11L, LocalDate.of(2026, 5, 10), locationLabel = "Hangzhou · China").copy(
            dateTakenMillis = base + 11 * 60_000L,
            dateAddedSeconds = (base + 11 * 60_000L) / 1000L,
        )

        val sessions = useCase.buildMemoryStories(burst + otherCity, today, zone, "Unknown")
            .filter { it.kind == MemoryStoryKind.SESSION_BURST }

        assertEquals(1, sessions.size)
        assertEquals(10, sessions.first().count)
        assertTrue(sessions.first().items.all { it.locationLabel == "Shanghai · China" })
    }
}
