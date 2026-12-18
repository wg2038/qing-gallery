package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class SearchQueryParserTest {

    private val zone = ZoneOffset.UTC

    @Test
    fun `parses chinese year-month plus location and extension tokens`() {
        val parsed = SearchQueryParser.parse("2025年10月 杭州 mp4")

        assertEquals(2025, parsed.year)
        assertEquals(10, parsed.month)
        assertNull(parsed.day)
        assertEquals(MediaType.VIDEO, parsed.requiredMediaType)
        assertEquals("mp4", parsed.requiredMimeExtension)
        assertEquals(listOf("杭州"), parsed.textTerms)
    }

    @Test
    fun `parses iso year-month and standalone month or year`() {
        val ym = SearchQueryParser.parse("2026-04")
        assertEquals(2026, ym.year)
        assertEquals(4, ym.month)
        assertNull(ym.day)
        assertTrue(ym.textTerms.isEmpty())

        val yOnly = SearchQueryParser.parse("2024年")
        assertEquals(2024, yOnly.year)
        assertNull(yOnly.month)
        assertNull(yOnly.day)

        val mOnly = SearchQueryParser.parse("12月")
        assertNull(mOnly.year)
        assertEquals(12, mOnly.month)
        assertNull(mOnly.day)
    }

    @Test
    fun `parses traditional chinese category keywords`() {
        assertEquals(MediaType.VIDEO, SearchQueryParser.parse("影片").requiredMediaType)
        assertTrue(SearchQueryParser.parse("截圖").onlyScreenshots)
        assertTrue(SearchQueryParser.parse("動圖").onlyGifs)
        assertTrue(SearchQueryParser.parse("我的最愛").onlyFavorites)
    }

    @Test
    fun `parses raw query and matches all RAW image formats`() {
        val parsed = SearchQueryParser.parse("raw")
        assertTrue(parsed.onlyRaw)
        assertEquals(MediaType.IMAGE, parsed.requiredMediaType)
        assertNull(parsed.requiredMimeExtension)
        assertFalse(parsed.isEmpty)

        val baseTime = LocalDate.of(2025, 10, 15).atTime(12, 0).toInstant(zone).toEpochMilli()
        val dngPhoto = MediaItem(
            id = 10L,
            contentUri = "content://media/external/images/media/10",
            displayName = "IMG_001.dng",
            mimeType = "image/x-adobe-dng",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = baseTime,
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            sizeBytes = 24_000_000L,
            width = 4000,
            height = 3000,
            durationMillis = 0L,
            bucketId = 1L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )
        val cr2Photo = dngPhoto.copy(
            id = 11L,
            displayName = "EOS_002.CR2",
            mimeType = "image/x-canon-cr2",
        )
        val jpegPhoto = dngPhoto.copy(
            id = 12L,
            displayName = "IMG_003.jpg",
            mimeType = "image/jpeg",
        )
        val videoItem = dngPhoto.copy(
            id = 13L,
            displayName = "VID_004.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
        )

        val matches = SearchMediaMatcher.filter(
            items = listOf(dngPhoto, cr2Photo, jpegPhoto, videoItem),
            parsed = parsed,
            zoneId = zone,
        )
        assertEquals(listOf(10L, 11L), matches.map { it.id })
    }

    @Test
    fun `parses full-date queries in iso slash dot and chinese formats and filters by day`() {
        for (input in listOf("2025-10-15", "2025/10/15", "2025.10.15", "2025年10月15日", "2025年10月15号")) {
            val parsed = SearchQueryParser.parse(input)
            assertEquals("year for $input", 2025, parsed.year)
            assertEquals("month for $input", 10, parsed.month)
            assertEquals("day for $input", 15, parsed.day)
            assertTrue("textTerms empty for $input", parsed.textTerms.isEmpty())
            assertFalse("not empty for $input", parsed.isEmpty)
        }

        val withPlace = SearchQueryParser.parse("2025年10月15日 杭州")
        assertEquals(2025, withPlace.year)
        assertEquals(10, withPlace.month)
        assertEquals(15, withPlace.day)
        assertEquals(listOf("杭州"), withPlace.textTerms)

        val oct14 = MediaItem(
            id = 20L,
            contentUri = "content://media/external/images/media/20",
            displayName = "IMG_14.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = LocalDate.of(2025, 10, 14).atTime(10, 0).toInstant(zone).toEpochMilli(),
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            sizeBytes = 5000L,
            width = 1920,
            height = 1080,
            durationMillis = 0L,
            bucketId = 10L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
            locationLabel = "杭州市",
        )
        val oct15 = oct14.copy(
            id = 21L,
            displayName = "IMG_15.jpg",
            dateTakenMillis = LocalDate.of(2025, 10, 15).atTime(16, 30).toInstant(zone).toEpochMilli(),
        )

        val matches = SearchMediaMatcher.filter(
            items = listOf(oct14, oct15),
            parsed = SearchQueryParser.parse("2025-10-15"),
            zoneId = zone,
        )
        assertEquals(listOf(21L), matches.map { it.id })
    }

    @Test
    fun `parses special category keywords and filters media accurately`() {
        val hangzhouVideo = MediaItem(
            id = 1L,
            contentUri = "content://media/external/video/media/1",
            displayName = "VID_HZ.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
            dateTakenMillis = LocalDate.of(2025, 10, 14).atTime(10, 0).toInstant(zone).toEpochMilli(),
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            sizeBytes = 5000L,
            width = 1920,
            height = 1080,
            durationMillis = 8000L,
            bucketId = 10L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = true,
            isTrashed = false,
            locationLabel = "杭州市 · 西湖区",
        )
        val gifItem = hangzhouVideo.copy(
            id = 2L,
            displayName = "funny.gif",
            mimeType = "image/gif",
            mediaType = MediaType.IMAGE,
            locationLabel = null,
            isFavorite = false,
        )
        val trashedItem = hangzhouVideo.copy(id = 3L, isTrashed = true)

        val query1 = SearchQueryParser.parse("2025年10月 杭州 mp4")
        val matches1 = SearchMediaMatcher.filter(listOf(hangzhouVideo, gifItem, trashedItem), query1, zone)
        assertEquals(listOf(1L), matches1.map { it.id })

        val queryGif = SearchQueryParser.parse("动图")
        assertTrue(queryGif.onlyGifs)
        val matchesGif = SearchMediaMatcher.filter(listOf(hangzhouVideo, gifItem), queryGif, zone)
        assertEquals(listOf(2L), matchesGif.map { it.id })
    }

    @Test
    fun `does not strip dates embedded inside filenames and matches full filename`() {
        for (filename in listOf(
            "IMG_2025-10-15.jpg",
            "2025-10-15.jpg",
            "IMG_2025-10.jpg",
            "IMG_2024.jpg",
            "Screenshot_2025-10-15_120000.png",
        )) {
            val parsed = SearchQueryParser.parse(filename)
            assertNull("year should stay null for $filename", parsed.year)
            assertNull("month should stay null for $filename", parsed.month)
            assertNull("day should stay null for $filename", parsed.day)
            assertEquals(listOf(filename), parsed.textTerms)
        }

        val itemSavedDifferentDay = MediaItem(
            id = 55L,
            contentUri = "content://media/external/images/media/55",
            displayName = "IMG_2025-10-15.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = LocalDate.of(2025, 10, 14).atTime(10, 0).toInstant(zone).toEpochMilli(),
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            sizeBytes = 5000L,
            width = 1920,
            height = 1080,
            durationMillis = 0L,
            bucketId = 10L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )
        val matches = SearchMediaMatcher.filter(
            items = listOf(itemSavedDifferentDay),
            parsed = SearchQueryParser.parse("IMG_2025-10-15.jpg"),
            zoneId = zone,
        )
        assertEquals(listOf(55L), matches.map { it.id })

        val combined = SearchQueryParser.parse("2025-10-14 IMG_2025-10-15.jpg")
        assertEquals(2025, combined.year)
        assertEquals(10, combined.month)
        assertEquals(14, combined.day)
        assertEquals(listOf("IMG_2025-10-15.jpg"), combined.textTerms)
        assertEquals(
            listOf(55L),
            SearchMediaMatcher.filter(listOf(itemSavedDifferentDay), combined, zone).map { it.id },
        )
    }

    @Test
    fun `parses yearless month-day queries without leaving trailing day token`() {
        for (input in listOf("10月15日", "10月15号", "10月15號", "10/15", "10-15", "10.15")) {
            val parsed = SearchQueryParser.parse(input)
            assertNull("year should be null for $input", parsed.year)
            assertEquals("month for $input", 10, parsed.month)
            assertEquals("day for $input", 15, parsed.day)
            assertTrue("textTerms should be empty for $input", parsed.textTerms.isEmpty())
            assertFalse("not empty for $input", parsed.isEmpty)
        }

        val withCity = SearchQueryParser.parse("10月15日 杭州")
        assertNull(withCity.year)
        assertEquals(10, withCity.month)
        assertEquals(15, withCity.day)
        assertEquals(listOf("杭州"), withCity.textTerms)

        val filename = SearchQueryParser.parse("IMG_10-15.jpg")
        assertNull(filename.month)
        assertNull(filename.day)
        assertEquals(listOf("IMG_10-15.jpg"), filename.textTerms)

        val oct15Y2024 = MediaItem(
            id = 101L,
            contentUri = "content://media/101",
            displayName = "A.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = LocalDate.of(2024, 10, 15).atTime(9, 0).toInstant(zone).toEpochMilli(),
            dateAddedSeconds = 1L,
            dateModifiedSeconds = 1L,
            sizeBytes = 100L,
            width = 100,
            height = 100,
            durationMillis = 0L,
            bucketId = 1L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )
        val oct15Y2025 = oct15Y2024.copy(
            id = 102L,
            dateTakenMillis = LocalDate.of(2025, 10, 15).atTime(18, 0).toInstant(zone).toEpochMilli(),
        )
        val oct16Y2025 = oct15Y2024.copy(
            id = 103L,
            dateTakenMillis = LocalDate.of(2025, 10, 16).atTime(18, 0).toInstant(zone).toEpochMilli(),
        )
        val matches = SearchMediaMatcher.filter(
            items = listOf(oct15Y2024, oct15Y2025, oct16Y2025),
            parsed = SearchQueryParser.parse("10月15日"),
            zoneId = zone,
        )
        assertEquals(listOf(101L, 102L), matches.map { it.id })
    }

    @Test
    fun `detects mutually exclusive media type and extension constraints`() {
        val photo = MediaItem(
            id = 1L,
            contentUri = "content://media/1",
            displayName = "IMG_1.png",
            mimeType = "image/png",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = LocalDate.of(2025, 10, 15).atTime(12, 0).toInstant(zone).toEpochMilli(),
            dateAddedSeconds = 1L,
            dateModifiedSeconds = 1L,
            sizeBytes = 100L,
            width = 100,
            height = 100,
            durationMillis = 0L,
            bucketId = 1L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )
        val video = photo.copy(
            id = 2L,
            displayName = "VID_2.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
        )

        for (conflicting in listOf("视频 照片", "mp4 png", "jpg png", "视频 raw", "视频 gif")) {
            val parsed = SearchQueryParser.parse(conflicting)
            assertTrue("Expected conflict for '$conflicting'", parsed.hasConflictingConstraints)
            assertFalse(parsed.isEmpty)
            assertTrue(
                "Expected empty filter result for '$conflicting'",
                SearchMediaMatcher.filter(listOf(photo, video), parsed, zone).isEmpty(),
            )
            assertFalse(SearchMediaMatcher.matchesItem(photo, parsed, zone))
            assertFalse(SearchMediaMatcher.matchesItem(video, parsed, zone))
        }

        for (compatible in listOf("视频 mp4", "jpg jpeg", "照片 png")) {
            val parsed = SearchQueryParser.parse(compatible)
            assertFalse("Expected no conflict for '$compatible'", parsed.hasConflictingConstraints)
        }
    }

}
