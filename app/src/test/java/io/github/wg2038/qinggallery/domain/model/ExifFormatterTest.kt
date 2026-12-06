package io.github.wg2038.qinggallery.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

class ExifFormatterTest {

    @Test
    fun `formats compact viewer date omitting current year and seconds in zh and en`() {
        val zone = ZoneOffset.UTC
        val millis = LocalDateTime.of(2025, 12, 2, 1, 54, 38).toInstant(zone).toEpochMilli()

        assertEquals(
            "12月2日 01:54",
            ExifFormatter.formatCompactDateTime(millis, zoneId = zone, locale = Locale.SIMPLIFIED_CHINESE, referenceYear = 2025),
        )
        assertEquals(
            "2025年12月2日 01:54",
            ExifFormatter.formatCompactDateTime(millis, zoneId = zone, locale = Locale.SIMPLIFIED_CHINESE, referenceYear = 2026),
        )
        assertEquals(
            "12月2日 01:54",
            ExifFormatter.formatCompactDateTime(millis, zoneId = zone, locale = Locale.TRADITIONAL_CHINESE, referenceYear = 2025),
        )
        assertEquals(
            "Dec 2 · 01:54",
            ExifFormatter.formatCompactDateTime(millis, zoneId = zone, locale = Locale.US, referenceYear = 2025),
        )
        assertEquals(
            "Dec 2, 2025 · 01:54",
            ExifFormatter.formatCompactDateTime(millis, zoneId = zone, locale = Locale.US, referenceYear = 2026),
        )
        assertEquals(
            "2025年12月2日 01:54:38",
            ExifFormatter.formatDateTime(millis, zoneId = zone, locale = Locale.SIMPLIFIED_CHINESE),
        )
    }

    @Test
    fun `formats aperture shutter iso and focal length cleanly`() {
        assertEquals("f/1.8", ExifFormatter.formatAperture(1.8))
        assertEquals("f/2", ExifFormatter.formatAperture(2.0))
        assertEquals("1/250 s", ExifFormatter.formatExposureTime(0.004))
        assertEquals("0.8 s", ExifFormatter.formatExposureTime(0.8))
        assertEquals("ISO 400", ExifFormatter.formatIso("400"))
        assertEquals("24 mm", ExifFormatter.formatFocalLength(24.0))
        assertNull(ExifFormatter.formatAperture(0.0))
    }

    @Test
    fun `formats file size megapixels coordinates and deduplicates camera brand`() {
        assertEquals("512 KB", ExifFormatter.formatFileSize(512L * 1024L))
        assertEquals("3.5 MB", ExifFormatter.formatFileSize((3.5 * 1024 * 1024).toLong()))
        assertEquals("12.2 MP", ExifFormatter.formatMegapixels(4032, 3024))
        assertEquals("30.2741° N, 120.1551° E", ExifFormatter.formatCoordinates(30.2741, 120.1551))
        assertEquals("Google Pixel 9", ExifFormatter.formatCameraName("Google", "Pixel 9"))
        assertEquals("Xiaomi 15 Ultra", ExifFormatter.formatCameraName("Xiaomi", "Xiaomi 15 Ultra"))
    }

    @Test
    fun `maps mime types and extensions to compact uppercase format badges`() {
        assertEquals("HEIC", ExifFormatter.formatMediaBadge("image/heic"))
        assertEquals("HEIC", ExifFormatter.formatMediaBadge("image/heif", "IMG_001.HEIC"))
        assertEquals("JPEG", ExifFormatter.formatMediaBadge("image/jpeg"))
        assertEquals("PNG", ExifFormatter.formatMediaBadge("image/png"))
        assertEquals("DNG", ExifFormatter.formatMediaBadge("image/x-adobe-dng", "RAW_001.DNG"))
        assertEquals("ARW", ExifFormatter.formatMediaBadge("image/x-sony-arw", "DSC0001.ARW"))
        assertEquals("RAW", ExifFormatter.formatMediaBadge("image/raw", "IMG.RAW"))
        assertEquals("MP4", ExifFormatter.formatMediaBadge("video/mp4"))
        assertEquals("MOV", ExifFormatter.formatMediaBadge("video/quicktime"))
    }

    @Test
    fun `detects raw formats, ultra hdr xmp metadata, and color space labels`() {
        assertTrue(ExifFormatter.isRawFormat("image/x-adobe-dng", "photo.dng"))
        assertTrue(ExifFormatter.isRawFormat("application/octet-stream", "DSC_1001.RAF"))
        assertFalse(ExifFormatter.isRawFormat("image/jpeg", "IMG_1001.JPG"))

        assertTrue(ExifFormatter.hasUltraHdrXmp("<x:xmpmeta hdrgm:Version=\"1.0\"/>"))
        assertTrue(ExifFormatter.hasUltraHdrXmp("<rdf:Description Item:Semantic=\"GainMap\"/>"))
        assertFalse(ExifFormatter.hasUltraHdrXmp("<x:xmpmeta>normal photo</x:xmpmeta>"))
        assertFalse(ExifFormatter.hasUltraHdrXmp(null))

        assertEquals("Display P3", ExifFormatter.formatColorSpaceLabel("Display P3"))
        assertEquals("sRGB", ExifFormatter.formatColorSpaceLabel("sRGB IEC61966-2.1"))
        assertEquals("BT.2020", ExifFormatter.formatColorSpaceLabel("BT2020"))
    }
}
