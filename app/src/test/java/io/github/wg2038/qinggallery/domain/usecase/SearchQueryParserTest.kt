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
        assertEquals(MediaType.VIDEO, parsed.requiredMediaType)
        assertEquals("mp4", parsed.requiredMimeExtension)
        assertEquals(listOf("杭州"), parsed.textTerms)
    }

    @Test
    fun `parses iso year-month and standalone month or year`() {
        val ym = SearchQueryParser.parse("2026-04")
        assertEquals(2026, ym.year)
        assertEquals(4, ym.month)
        assertTrue(ym.textTerms.isEmpty())

        val yOnly = SearchQueryParser.parse("2024年")
        assertEquals(2024, yOnly.year)
        assertNull(yOnly.month)

        val mOnly = SearchQueryParser.parse("12月")
        assertNull(mOnly.year)
        assertEquals(12, mOnly.month)
    }

    @Test
    fun `parses traditional chinese category keywords`() {
        assertEquals(MediaType.VIDEO, SearchQueryParser.parse("影片").requiredMediaType)
        assertTrue(SearchQueryParser.parse("截圖").onlyScreenshots)
        assertTrue(SearchQueryParser.parse("動圖").onlyGifs)
        assertTrue(SearchQueryParser.parse("我的最愛").onlyFavorites)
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

        val places = SearchMediaMatcher.extractLocationClusters(listOf(hangzhouVideo, gifItem, trashedItem))
        assertEquals(1, places.size)
        assertEquals("杭州市 · 西湖区", places.first().label)
        assertFalse(places.first().coverUri.isBlank())
    }
}
