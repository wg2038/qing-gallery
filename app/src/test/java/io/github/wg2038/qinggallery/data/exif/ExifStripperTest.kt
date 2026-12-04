package io.github.wg2038.qinggallery.data.exif

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifStripperTest {

    @Test
    fun `sensitive tag list covers gps and camera identity without orientation`() {
        val tags = ExifStripper.SENSITIVE_EXIF_TAGS
        assertTrue(ExifInterface.TAG_GPS_LATITUDE in tags)
        assertTrue(ExifInterface.TAG_GPS_LONGITUDE in tags)
        assertTrue(ExifInterface.TAG_MAKE in tags)
        assertTrue(ExifInterface.TAG_MODEL in tags)
        assertTrue(ExifInterface.TAG_BODY_SERIAL_NUMBER in tags)
        assertTrue(ExifInterface.TAG_ORIENTATION !in tags)
    }
}
