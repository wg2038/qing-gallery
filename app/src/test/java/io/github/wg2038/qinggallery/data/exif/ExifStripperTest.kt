package io.github.wg2038.qinggallery.data.exif

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExifStripperTest {

    private fun testDispatchers(): DispatcherProvider {
        val d = UnconfinedTestDispatcher()
        return object : DispatcherProvider {
            override val io: CoroutineDispatcher = d
            override val default: CoroutineDispatcher = d
            override val main: CoroutineDispatcher = d
        }
    }

    private fun sampleItem(
        id: Long,
        uri: String,
        displayName: String,
        mimeType: String,
    ) = MediaItem(
        id = id,
        contentUri = uri,
        displayName = displayName,
        mimeType = mimeType,
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = 64,
        height = 64,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera",
        isFavorite = false,
        isTrashed = false,
    )

    @Test
    fun `metadata stripping is only advertised for still photos`() {
        val still = sampleItem(1L, "content://media/1", "IMG_1.jpg", "image/jpeg")
        assertTrue(ExifStripper.supportsMetadataStrip(still))

        assertFalse(
            ExifStripper.supportsMetadataStrip(
                still.copy(id = 2L, mediaType = MediaType.VIDEO, mimeType = "video/mp4"),
            ),
        )
        assertFalse(
            ExifStripper.supportsMetadataStrip(
                still.copy(id = 3L, displayName = "anim.gif", mimeType = "image/gif"),
            ),
        )
        assertFalse(
            ExifStripper.supportsMetadataStrip(
                still.copy(id = 4L, displayName = "RAW_4.dng", mimeType = "image/x-adobe-dng"),
            ),
        )
    }

    private fun registerFileBackedProvider(
        context: Application,
        authority: String,
        filesBySegment: Map<String, File>,
    ) {
        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = 0

            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                val target = filesBySegment[uri.lastPathSegment]
                    ?: throw java.io.FileNotFoundException("Missing $uri")
                return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        provider.attachInfo(
            context,
            ProviderInfo().apply {
                this.authority = authority
                packageName = context.packageName
                name = "FakeExifMediaProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    @Test
    fun `sensitive tag list covers gps, destination, direction, xmp, makernote, subsec without orientation`() {
        val tags = ExifStripper.SENSITIVE_EXIF_TAGS
        assertTrue(ExifInterface.TAG_GPS_LATITUDE in tags)
        assertTrue(ExifInterface.TAG_GPS_LONGITUDE in tags)
        assertTrue(ExifInterface.TAG_GPS_DEST_LATITUDE in tags)
        assertTrue(ExifInterface.TAG_GPS_DEST_LATITUDE_REF in tags)
        assertTrue(ExifInterface.TAG_GPS_DEST_LONGITUDE in tags)
        assertTrue(ExifInterface.TAG_GPS_DEST_LONGITUDE_REF in tags)
        assertTrue(ExifInterface.TAG_GPS_SPEED in tags)
        assertTrue(ExifInterface.TAG_GPS_IMG_DIRECTION in tags)
        assertTrue(ExifInterface.TAG_XMP in tags)
        assertTrue(ExifInterface.TAG_MAKER_NOTE in tags)
        assertTrue(ExifInterface.TAG_SUBSEC_TIME in tags)
        assertTrue(ExifInterface.TAG_MAKE in tags)
        assertTrue(ExifInterface.TAG_MODEL in tags)
        assertTrue(ExifInterface.TAG_BODY_SERIAL_NUMBER in tags)
        assertTrue(ExifInterface.TAG_ORIENTATION !in tags)
    }

    @Test
    fun `requiresReencodeForExifStrip detects heic heif avif by mime or extension`() {
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/heic", "IMG_001.jpg"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/heif", "IMG_001.dat"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/avif", "IMG_001.avif"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("application/octet-stream", "IMG_001.HEIC"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/*", "IMG_001.heif"))
        assertFalse(ExifStripper.requiresReencodeForExifStrip("image/jpeg", "IMG_001.jpg"))
        assertFalse(ExifStripper.requiresReencodeForExifStrip("image/png", "IMG_001.png"))
        assertEquals("clean_42_IMG_001.jpg", ExifStripper.toCleanJpegFileName(42L, "IMG_001.HEIC"))
    }

    @Test
    fun `createShareUri strips jpeg tags, reencodes heic to clean jpeg, and returns null without leaking on failure`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cleanDir = File(context.cacheDir, "shared_clean").apply { deleteRecursively() }
        val jpegSrcFile = File.createTempFile("exif_src_", ".jpg", context.cacheDir)
        val decodableHeicFile = File.createTempFile("exif_heic_decodable_", ".heic", context.cacheDir)
        val corruptHeicFile = File.createTempFile("exif_heic_corrupt_", ".heic", context.cacheDir)
        val corruptJpegFile = File.createTempFile("exif_jpeg_corrupt_", ".jpg", context.cacheDir)
        try {
            val bmpJpeg = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            FileOutputStream(jpegSrcFile).use { out ->
                bmpJpeg.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            bmpJpeg.recycle()

            val jpegExif = ExifInterface(jpegSrcFile.absolutePath)
            jpegExif.setLatLong(31.2304, 121.4737)
            jpegExif.setAttribute(ExifInterface.TAG_MAKE, "TestCam")
            jpegExif.setAttribute(ExifInterface.TAG_MODEL, "ModelX")
            jpegExif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, "123456")
            jpegExif.setAttribute(ExifInterface.TAG_GPS_SPEED, "12/1")
            jpegExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            jpegExif.saveAttributes()

            val bmpHeic = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            FileOutputStream(decodableHeicFile).use { out ->
                bmpHeic.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            bmpHeic.recycle()
            val heicExif = ExifInterface(decodableHeicFile.absolutePath)
            heicExif.setLatLong(39.9042, 116.4074)
            heicExif.setAttribute(ExifInterface.TAG_MAKE, "SecretPhone")
            heicExif.saveAttributes()

            corruptHeicFile.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04))
            corruptJpegFile.writeBytes(byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50))

            val authority = "test.qing.exif.share"
            registerFileBackedProvider(
                context,
                authority,
                mapOf(
                    "photo1" to jpegSrcFile,
                    "goodheic" to decodableHeicFile,
                    "badheic" to corruptHeicFile,
                    "badjpeg" to corruptJpegFile,
                ),
            )

            // 1. Standard JPEG strips sensitive tags in place while preserving orientation
            val jpegItem = sampleItem(
                id = 101L,
                uri = "content://$authority/photo1",
                displayName = "IMG_101.jpg",
                mimeType = "image/jpeg",
            )
            val jpegShareUri = ExifStripper.createShareUri(
                context = context,
                item = jpegItem,
                stripMetadata = true,
                dispatchers = testDispatchers(),
            )
            assertNotNull(jpegShareUri)
            val cleanedJpeg = File(cleanDir, "clean_101_IMG_101.jpg")
            assertTrue(cleanedJpeg.exists())
            val outExif = ExifInterface(cleanedJpeg.absolutePath)
            assertNull(outExif.latLong)
            assertNull(outExif.getAttribute(ExifInterface.TAG_MAKE))
            assertNull(outExif.getAttribute(ExifInterface.TAG_MODEL))
            assertNull(outExif.getAttribute(ExifInterface.TAG_SUBSEC_TIME))
            assertNull(outExif.getAttribute(ExifInterface.TAG_GPS_SPEED))
            assertEquals(
                ExifInterface.ORIENTATION_ROTATE_90.toString(),
                outExif.getAttribute(ExifInterface.TAG_ORIENTATION),
            )

            // 2. HEIC/HEIF/AVIF re-encodes to clean .jpg without GPS/camera EXIF
            val goodHeicItem = sampleItem(
                id = 201L,
                uri = "content://$authority/goodheic",
                displayName = "IMG_201.HEIC",
                mimeType = "image/heic",
            )
            val reencodedUri = ExifStripper.createShareUri(
                context = context,
                item = goodHeicItem,
                stripMetadata = true,
                dispatchers = testDispatchers(),
            )
            assertNotNull(reencodedUri)
            assertTrue(reencodedUri!!.lastPathSegment!!.endsWith(".jpg"))
            val reencodedFile = File(cleanDir, "clean_201_IMG_201.jpg")
            assertTrue(reencodedFile.exists() && reencodedFile.length() > 0L)
            val reencodedExif = ExifInterface(reencodedFile.absolutePath)
            assertNull(reencodedExif.latLong)
            assertNull(reencodedExif.getAttribute(ExifInterface.TAG_MAKE))

            // 3. Corrupt HEIC returns null (never leaks original contentUri) and leaves no temp file
            val badHeicItem = sampleItem(
                id = 202L,
                uri = "content://$authority/badheic",
                displayName = "IMG_202.heic",
                mimeType = "image/heic",
            )
            assertNull(
                ExifStripper.createShareUri(
                    context = context,
                    item = badHeicItem,
                    stripMetadata = true,
                    dispatchers = testDispatchers(),
                ),
            )
            assertFalse(File(cleanDir, "clean_202_IMG_202.jpg").exists())

            // 4. Corrupt JPEG (saveAttributes fails & re-encode fails) cleans up uncleaned copy and returns null
            val badJpegItem = sampleItem(
                id = 203L,
                uri = "content://$authority/badjpeg",
                displayName = "IMG_203.jpg",
                mimeType = "image/jpeg",
            )
            assertNull(
                ExifStripper.createShareUri(
                    context = context,
                    item = badJpegItem,
                    stripMetadata = true,
                    dispatchers = testDispatchers(),
                ),
            )
            assertFalse(File(cleanDir, "clean_203_IMG_203.jpg").exists())

            // 5. Strip disabled returns original contentUri directly
            assertEquals(
                badHeicItem.contentUri.toUri(),
                ExifStripper.createShareUri(
                    context = context,
                    item = badHeicItem,
                    stripMetadata = false,
                    dispatchers = testDispatchers(),
                ),
            )
        } finally {
            jpegSrcFile.delete()
            decodableHeicFile.delete()
            corruptHeicFile.delete()
            corruptJpegFile.delete()
            cleanDir.deleteRecursively()
        }
    }
}
