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
    fun `formats lens names from exif tags, specification fallback, and xmp`() {
        assertEquals(
            "Canon RF24-70mm F2.8 L IS USM",
            ExifFormatter.formatLensName("Canon", "RF24-70mm F2.8 L IS USM", null),
        )
        assertEquals(
            "Canon RF24-70mm F2.8 L IS USM",
            ExifFormatter.formatLensName("Canon", "Canon RF24-70mm F2.8 L IS USM", null),
        )
        assertEquals(
            "24-70mm f/2.8",
            ExifFormatter.formatLensName(null, null, "24/1,70/1,28/10,28/10"),
        )
        assertEquals(
            "70-200mm f/2.8-4",
            ExifFormatter.formatLensSpecification("70,200,2.8,4"),
        )
        assertEquals(
            "SIGMA 35mm F1.4 DG DN Art",
            ExifFormatter.extractLensFromXmp(
                """<rdf:Description aux:Lens="SIGMA 35mm F1.4 DG DN Art"/>""",
            ),
        )
    }

    @Test
    fun `detects lens names that merely repeat the camera name`() {
        assertTrue(
            ExifFormatter.isRedundantLensName(
                "MT2110 (OP5155L1) OnePlus",
                "MT2110 (OP5155L1) OnePlus",
                "OnePlus",
            ),
        )
        assertTrue(
            ExifFormatter.isRedundantLensName(
                "OnePlus MT2110 (OP5155L1)",
                "OnePlus MT2110 (OP5155L1) OnePlus",
                "OnePlus",
            ),
        )
        assertFalse(
            ExifFormatter.isRedundantLensName(
                "Apple iPhone 15 Pro back triple camera 6.765mm f/1.78",
                "Apple iPhone 15 Pro",
                "Apple",
            ),
        )
        assertFalse(
            ExifFormatter.isRedundantLensName(
                "Google Pixel 8 Pro back camera 6.9mm f/1.68",
                "Google Pixel 8 Pro",
                "Google",
            ),
        )
        assertFalse(
            ExifFormatter.isRedundantLensName(
                "Canon RF24-70mm F2.8 L IS USM",
                "Canon EOS R5",
                "Canon",
            ),
        )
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

    @Test
    fun `formats exposure bias with sign and filters negligible or invalid values`() {
        assertEquals("+0.3 EV", ExifFormatter.formatExposureBias(0.3))
        assertEquals("-0.7 EV", ExifFormatter.formatExposureBias(-0.7))
        assertEquals("-1.0 EV", ExifFormatter.formatExposureBias(-1.0))
        assertNull(ExifFormatter.formatExposureBias(0.0))
        assertNull(ExifFormatter.formatExposureBias(0.04))
        assertNull(ExifFormatter.formatExposureBias(-0.049))
        assertNull(ExifFormatter.formatExposureBias(null))
        assertNull(ExifFormatter.formatExposureBias(Double.NaN))
        assertNull(ExifFormatter.formatExposureBias(Double.POSITIVE_INFINITY))
        assertNull(ExifFormatter.formatExposureBias(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `formats altitude and filters out-of-range values`() {
        assertEquals("38 m", ExifFormatter.formatAltitude(38.4))
        assertEquals("-12 m", ExifFormatter.formatAltitude(-12.4))
        assertEquals("-500 m", ExifFormatter.formatAltitude(-500.0))
        assertEquals("15000 m", ExifFormatter.formatAltitude(15000.0))
        assertNull(ExifFormatter.formatAltitude(-500.1))
        assertNull(ExifFormatter.formatAltitude(15000.1))
        assertNull(ExifFormatter.formatAltitude(null))
        assertNull(ExifFormatter.formatAltitude(Double.NaN))
    }

    @Test
    fun `formats ultra hdr gain stops and filters negligible ratios`() {
        assertEquals("+2.0 EV", ExifFormatter.formatUltraHdrGainStops(4.0f))
        assertEquals("+2.3 EV", ExifFormatter.formatUltraHdrGainStops(5.0f))
        assertEquals("+1.0 EV", ExifFormatter.formatUltraHdrGainStops(2.0f))
        assertNull(ExifFormatter.formatUltraHdrGainStops(1.05f))
        assertNull(ExifFormatter.formatUltraHdrGainStops(1.04f))
        assertNull(ExifFormatter.formatUltraHdrGainStops(1.0f))
        assertNull(ExifFormatter.formatUltraHdrGainStops(null))
        assertNull(ExifFormatter.formatUltraHdrGainStops(Float.NaN))
        assertNull(ExifFormatter.formatUltraHdrGainStops(Float.POSITIVE_INFINITY))
    }

    @Test
    fun `formats video durations below and above one hour`() {
        assertEquals("00:42", ExifFormatter.formatDuration(42_000L))
        assertEquals("00:59", ExifFormatter.formatDuration(59_999L))
        assertEquals("01:00", ExifFormatter.formatDuration(60_000L))
        assertEquals("59:59", ExifFormatter.formatDuration(3_599_000L))
        assertEquals("1:00:00", ExifFormatter.formatDuration(3_600_000L))
        assertEquals("1:05:12", ExifFormatter.formatDuration(3_912_000L))
        assertNull(ExifFormatter.formatDuration(0L))
        assertNull(ExifFormatter.formatDuration(-5L))
    }

    @Test
    fun `formats frame rates snapping near integers and keeping fractional rates`() {
        assertEquals("60 fps", ExifFormatter.formatFrameRate(60.0))
        assertEquals("24 fps", ExifFormatter.formatFrameRate(24.02))
        // 29.97 is within 0.05 of 30, so the near-integer rule snaps it to 30.
        assertEquals("30 fps", ExifFormatter.formatFrameRate(29.97))
        assertEquals("59.94 fps", ExifFormatter.formatFrameRate(59.94))
        assertNull(ExifFormatter.formatFrameRate(null))
        assertNull(ExifFormatter.formatFrameRate(0.0))
        assertNull(ExifFormatter.formatFrameRate(-30.0))
        assertNull(ExifFormatter.formatFrameRate(Double.NaN))
        assertNull(ExifFormatter.formatFrameRate(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `formats bitrates in kbps and Mbps`() {
        assertEquals("850 kbps", ExifFormatter.formatBitrate(850_000L))
        assertEquals("1 kbps", ExifFormatter.formatBitrate(1_000L))
        assertEquals("1.0 Mbps", ExifFormatter.formatBitrate(1_000_000L))
        assertEquals("24.5 Mbps", ExifFormatter.formatBitrate(24_500_000L))
        assertNull(ExifFormatter.formatBitrate(null))
        assertNull(ExifFormatter.formatBitrate(0L))
        assertNull(ExifFormatter.formatBitrate(-100L))
    }

    @Test
    fun `maps video codec mimes to compact labels`() {
        assertEquals("HEVC", ExifFormatter.formatVideoCodec("video/hevc"))
        assertEquals("HEVC", ExifFormatter.formatVideoCodec("video/H265"))
        assertEquals("H.264", ExifFormatter.formatVideoCodec("video/avc"))
        assertEquals("H.264", ExifFormatter.formatVideoCodec("video/h264"))
        assertEquals("AV1", ExifFormatter.formatVideoCodec("video/av01"))
        assertEquals("AV1", ExifFormatter.formatVideoCodec("video/av1"))
        assertEquals("VP9", ExifFormatter.formatVideoCodec("video/x-vnd.on2.vp9"))
        assertEquals("VP8", ExifFormatter.formatVideoCodec("video/x-vnd.on2.vp8"))
        assertEquals("MPEG-4", ExifFormatter.formatVideoCodec("video/mp4v-es"))
        assertNull(ExifFormatter.formatVideoCodec(null))
        assertNull(ExifFormatter.formatVideoCodec(""))
        assertNull(ExifFormatter.formatVideoCodec("video/unknown"))
    }

    @Test
    fun `formats audio specs with codec channels and sample rate`() {
        assertEquals(
            "AAC · Stereo · 48 kHz",
            ExifFormatter.formatAudioSpec("audio/mp4a-latm", 2, 48_000),
        )
        assertEquals(
            "Opus · Mono · 44.1 kHz",
            ExifFormatter.formatAudioSpec("audio/opus", 1, 44_100),
        )
        assertEquals("6ch", ExifFormatter.formatAudioSpec(null, 6, null))
        assertEquals("AAC", ExifFormatter.formatAudioSpec("audio/mp4a-latm", null, null))
        assertEquals("E-AC-3 · 6ch", ExifFormatter.formatAudioSpec("audio/eac3", 6, null))
        assertNull(ExifFormatter.formatAudioSpec(null, null, null))
        assertNull(ExifFormatter.formatAudioSpec("audio/unknown", 0, 0))
    }

    @Test
    fun `parses iso6709 locations with and without altitude`() {
        assertEquals(
            Triple(23.0274, 113.9470, null),
            ExifFormatter.parseIso6709Location("+23.0274+113.9470/"),
        )
        assertEquals(
            Triple(23.0274, 113.9470, 38.5),
            ExifFormatter.parseIso6709Location("+23.0274+113.9470+038.5/"),
        )
        assertEquals(
            Triple(-33.8688, 151.2093, null),
            ExifFormatter.parseIso6709Location("-33.8688+151.2093/"),
        )
        assertEquals(
            Triple(-33.4489, -70.6693, -12.0),
            ExifFormatter.parseIso6709Location("-33.4489-70.6693-012.0/"),
        )
        assertNull(ExifFormatter.parseIso6709Location(null))
        assertNull(ExifFormatter.parseIso6709Location(""))
        assertNull(ExifFormatter.parseIso6709Location("not-a-location"))
        assertNull(ExifFormatter.parseIso6709Location("23.0274+113.9470"))
        assertNull(ExifFormatter.parseIso6709Location("prefix +23.0274+113.9470/"))
        assertNull(ExifFormatter.parseIso6709Location("+95.0+113.9470/"))
        assertNull(ExifFormatter.parseIso6709Location("+0.0-0.0/"))
    }

    @Test
    fun `formats standard simplified and decimal aspect ratios`() {
        assertEquals("1:1", ExifFormatter.formatAspectRatio(1080, 1080))
        assertEquals("4:3", ExifFormatter.formatAspectRatio(4032, 3024))
        assertEquals("3:4", ExifFormatter.formatAspectRatio(3024, 4032))
        assertEquals("3:2", ExifFormatter.formatAspectRatio(6000, 4000))
        assertEquals("2:3", ExifFormatter.formatAspectRatio(4000, 6000))
        assertEquals("16:9", ExifFormatter.formatAspectRatio(1920, 1080))
        assertEquals("9:16", ExifFormatter.formatAspectRatio(1080, 1920))
        assertEquals("21:9", ExifFormatter.formatAspectRatio(2560, 1080))
        assertEquals("9:21", ExifFormatter.formatAspectRatio(1080, 2520))
        assertEquals("5:4", ExifFormatter.formatAspectRatio(1280, 1024))
        assertEquals("4:5", ExifFormatter.formatAspectRatio(1024, 1280))
        assertEquals("16:10", ExifFormatter.formatAspectRatio(2560, 1600))
        assertEquals("10:16", ExifFormatter.formatAspectRatio(1600, 2560))

        // Mainstream mobile screen presets take priority over reduced integer ratio (e.g. 1440x3120 -> 9:19.5 instead of 6:13)
        assertEquals("9:19.5", ExifFormatter.formatAspectRatio(1440, 3120))
        assertEquals("19.5:9", ExifFormatter.formatAspectRatio(3120, 1440))
        assertEquals("9:20", ExifFormatter.formatAspectRatio(1080, 2400))
        assertEquals("20:9", ExifFormatter.formatAspectRatio(2400, 1080))
        assertEquals("9:19", ExifFormatter.formatAspectRatio(1080, 2280))
        assertEquals("19:9", ExifFormatter.formatAspectRatio(2280, 1080))

        // Near-standard rounding tolerance
        assertEquals("4:3", ExifFormatter.formatAspectRatio(4000, 3008))
        assertEquals("16:9", ExifFormatter.formatAspectRatio(1366, 768))
        assertEquals("21:9", ExifFormatter.formatAspectRatio(3440, 1440))

        // Simplified integer ratio & one-decimal fallback
        assertEquals("10:17", ExifFormatter.formatAspectRatio(1000, 1700))
        assertEquals("2:1", ExifFormatter.formatAspectRatio(2000, 1000))
        assertEquals("9:15.3", ExifFormatter.formatAspectRatio(1001, 1700))

        assertNull(ExifFormatter.formatAspectRatio(0, 1080))
        assertNull(ExifFormatter.formatAspectRatio(1080, -1))
    }
}
