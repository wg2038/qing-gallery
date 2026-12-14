package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Environment
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaStoreExportHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `unified export path targets Pictures QingGallery`() {
        assertEquals("${Environment.DIRECTORY_PICTURES}/QingGallery", MediaStoreExportHelper.QING_EXPORT_RELATIVE_PATH)
    }

    @Test
    fun `copyExifAttributes preserves shooting and GPS metadata while normalizing orientation and size`() {
        val sourceFile = tempFolder.newFile("source.jpg")
        val destFile = tempFolder.newFile("dest.jpg")

        val srcBitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        srcBitmap.eraseColor(Color.BLUE)
        FileOutputStream(sourceFile).use { out ->
            srcBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        srcBitmap.recycle()

        ExifInterface(sourceFile.absolutePath).apply {
            setAttribute(ExifInterface.TAG_MAKE, "QingCam")
            setAttribute(ExifInterface.TAG_MODEL, "QC-1")
            setAttribute(ExifInterface.TAG_F_NUMBER, "1.8")
            setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.01")
            setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "400")
            setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "24/1")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2025:05:01 12:34:56")
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            setAttribute(ExifInterface.TAG_XMP, "<x:xmpmeta/>")
            setLatLong(31.2304, 121.4737)
            saveAttributes()
        }

        val editedBitmap = Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888)
        editedBitmap.eraseColor(Color.RED)
        FileOutputStream(destFile).use { out ->
            editedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        editedBitmap.recycle()

        val copied = sourceFile.inputStream().use { input ->
            MediaStoreExportHelper.copyExifAttributes(
                sourceStream = input,
                destFile = destFile,
                outputWidth = 16,
                outputHeight = 12,
            )
        }
        assertTrue(copied)

        val resultExif = ExifInterface(destFile.absolutePath)
        assertEquals("QingCam", resultExif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("QC-1", resultExif.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals(1.8, resultExif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0), 0.01)
        assertEquals(0.01, resultExif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0), 0.001)
        assertEquals("400", resultExif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY))
        assertEquals(24.0, resultExif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0), 0.01)
        assertEquals("2025:05:01 12:34:56", resultExif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, resultExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        assertEquals(16, resultExif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, -1))
        assertEquals(12, resultExif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, -1))
        assertNull(resultExif.getAttribute(ExifInterface.TAG_XMP))
        val latLong = resultExif.latLong
        assertEquals(31.2304, latLong!![0], 0.001)
        assertEquals(121.4737, latLong[1], 0.001)
    }
}
