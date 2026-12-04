package io.github.wg2038.qinggallery.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExifFormatterTest {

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
}
