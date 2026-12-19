package io.github.wg2038.qinggallery.data.exif

import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class CapturedDateParserTest {

    @Test
    fun `parses exif date with offset and falls back to default zone`() {
        val utcExpected = LocalDateTime.of(2021, 7, 4, 12, 34, 56)
            .toInstant(ZoneOffset.ofHours(8))
            .toEpochMilli()
        assertEquals(
            utcExpected,
            CapturedDateParser.parseExifDateTime(
                raw = "2021:07:04 12:34:56",
                offsetText = "+08:00",
                defaultZone = ZoneOffset.UTC,
            ),
        )
        assertEquals(
            LocalDateTime.of(2021, 7, 4, 12, 34, 56).toInstant(ZoneOffset.UTC).toEpochMilli(),
            CapturedDateParser.parseExifDateTime(
                raw = "2021:07:04 12:34:56",
                offsetText = null,
                defaultZone = ZoneOffset.UTC,
            ),
        )
        assertNull(
            CapturedDateParser.parseExifDateTime(
                raw = "0000:00:00 00:00:00",
                defaultZone = ZoneOffset.UTC,
            ),
        )
    }

    @Test
    fun `extracts xmp capture dates from attributes and elements`() {
        val expected = LocalDateTime.of(2020, 2, 3, 4, 5, 6)
            .toInstant(ZoneOffset.ofHours(8))
            .toEpochMilli()
        assertEquals(
            expected,
            CapturedDateParser.extractXmpDateMillis(
                xmp = """<rdf:Description exif:DateTimeOriginal="2020-02-03T04:05:06+08:00"/>""",
                defaultZone = ZoneOffset.UTC,
            ),
        )
        assertEquals(
            expected,
            CapturedDateParser.extractXmpDateMillis(
                xmp = """<photoshop:DateCreated>2020-02-03T04:05:06+08:00</photoshop:DateCreated>""",
                defaultZone = ZoneOffset.UTC,
            ),
        )
    }

    @Test
    fun `images prefer embedded capture date while videos trust media store date`() {
        assertEquals(
            1_600_000_000_000L,
            CapturedDateResolver.chooseCaptureDate(
                mediaStoreDateMillis = 1_700_000_000_000L,
                embeddedDateMillis = 1_600_000_000_000L,
                mediaType = MediaType.IMAGE,
            ),
        )
        assertEquals(
            1_700_000_000_000L,
            CapturedDateResolver.chooseCaptureDate(
                mediaStoreDateMillis = 1_700_000_000_000L,
                embeddedDateMillis = 1_600_000_000_000L,
                mediaType = MediaType.VIDEO,
            ),
        )
        assertEquals(
            1_600_000_000_000L,
            CapturedDateResolver.chooseCaptureDate(
                mediaStoreDateMillis = 0L,
                embeddedDateMillis = 1_600_000_000_000L,
                mediaType = MediaType.VIDEO,
            ),
        )
    }

    @Test
    fun `parses compact video metadata dates in utc`() {
        assertEquals(
            LocalDateTime.of(2020, 1, 2, 3, 4, 5).toInstant(ZoneOffset.UTC).toEpochMilli(),
            CapturedDateParser.parseMediaDate("20200102T030405.000Z", ZoneOffset.ofHours(8)),
        )
    }
}
