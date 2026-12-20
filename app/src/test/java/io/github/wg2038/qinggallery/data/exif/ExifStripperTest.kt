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
import io.github.wg2038.qinggallery.data.media.MotionPhotoDetector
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
import java.util.zip.CRC32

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
    fun `metadata stripping is advertised for still photos, RAW images, GIFs, and videos`() {
        val still = sampleItem(1L, "content://media/1", "IMG_1.jpg", "image/jpeg")
        assertTrue(ExifStripper.supportsMetadataStrip(still))

        assertTrue(
            ExifStripper.supportsMetadataStrip(
                still.copy(id = 2L, mediaType = MediaType.VIDEO, mimeType = "video/mp4"),
            ),
        )
        assertTrue(
            ExifStripper.supportsMetadataStrip(
                still.copy(id = 3L, displayName = "anim.gif", mimeType = "image/gif"),
            ),
        )
        assertTrue(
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
    fun `requiresReencodeForExifStrip detects heic heif avif by mime or extension`() {
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/heic", "IMG_001.jpg"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/heif", "IMG_001.dat"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/avif", "IMG_001.avif"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("application/octet-stream", "IMG_001.HEIC"))
        assertTrue(ExifStripper.requiresReencodeForExifStrip("image/*", "IMG_001.heif"))
        assertFalse(ExifStripper.requiresReencodeForExifStrip("image/jpeg", "IMG_001.jpg"))
        assertFalse(ExifStripper.requiresReencodeForExifStrip("image/png", "IMG_001.png"))
    }

    @Test
    fun `createShareUri strips jpeg tags, reencodes heic to clean jpeg, and returns null without leaking on failure`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cleanDir = File(context.cacheDir, "shared_clean").apply { deleteRecursively() }
        val jpegSrcFile = File.createTempFile("exif_src_", ".jpg", context.cacheDir)
        val decodableHeicFile = File.createTempFile("exif_heic_decodable_", ".heic", context.cacheDir)
        val corruptHeicFile = File.createTempFile("exif_heic_corrupt_", ".heic", context.cacheDir)
        val corruptJpegFile = File.createTempFile("exif_jpeg_corrupt_", ".jpg", context.cacheDir)
        val motionSrcFile = File.createTempFile("exif_motion_src_", ".jpg", context.cacheDir)
        val gifSrcFile = File.createTempFile("exif_gif_src_", ".gif", context.cacheDir)
        val corruptGifFile = File.createTempFile("exif_gif_corrupt_", ".gif", context.cacheDir)
        val misnamedPngFile = File.createTempFile("exif_misnamed_png_", ".jpg", context.cacheDir)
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

            val bmpMotion = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            FileOutputStream(motionSrcFile).use { out ->
                bmpMotion.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            bmpMotion.recycle()
            val motionExif = ExifInterface(motionSrcFile.absolutePath)
            motionExif.setLatLong(31.2304, 121.4737)
            motionExif.setAttribute(ExifInterface.TAG_MAKE, "TestCam")
            motionExif.saveAttributes()
            // Simulate the MP4 a Motion Photo appends after the JPEG EOI.
            val motionSecret = "SECRET_GPS_MARKER".toByteArray(Charsets.US_ASCII)
            val fakeMp4 = byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray(Charsets.US_ASCII) +
                ByteArray(8) + motionSecret
            motionSrcFile.appendBytes(fakeMp4)

            val gifNetscape = ints(0x21, 0xFF, 0x0B) + ascii("NETSCAPE2.0") + ints(0x03, 0x01, 0x00, 0x00, 0x00)
            val gifGce = ints(0x21, 0xF9, 0x04, 0x00, 0x0A, 0x00, 0x00, 0x00)
            val gifFrame = ints(0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44, 0x01, 0x00)
            val gifComment = ints(0x21, 0xFE, 0x0E) + ascii("SECRET_COMMENT") + ints(0x00)
            val gifXmp = ints(0x21, 0xFF, 0x0B) + ascii("XMP DataXMP") +
                ints(0x0D) + ascii("SECRET_XMP_ID") + ints(0x00)
            gifSrcFile.writeBytes(
                ascii("GIF89a") +
                    ints(0x01, 0x00, 0x01, 0x00, 0x80, 0x00, 0x00) +
                    ints(0x00, 0x00, 0x00, 0xFF, 0xFF, 0xFF) +
                    gifNetscape +
                    gifComment +
                    gifXmp +
                    gifGce + gifFrame +
                    gifGce + gifFrame +
                    ints(0x3B),
            )
            corruptGifFile.writeBytes(ascii("GIF89a") + ints(0x01, 0x00, 0x99))
            misnamedPngFile.writeBytes(
                ints(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
                    pngChunk("IHDR", ints(0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0)) +
                    pngChunk("tEXt", ascii("Comment\u0000SECRET_PNG_GPS")) +
                    pngChunk("IDAT", ints(0x78, 0x9C, 0x63, 0x60, 0x60, 0x60, 0, 0, 0, 4, 0, 1)) +
                    pngChunk("IEND", ByteArray(0)),
            )

            val authority = "test.qing.exif.share"
            registerFileBackedProvider(
                context,
                authority,
                mapOf(
                    "photo1" to jpegSrcFile,
                    "goodheic" to decodableHeicFile,
                    "badheic" to corruptHeicFile,
                    "badjpeg" to corruptJpegFile,
                    "motion1" to motionSrcFile,
                    "goodgif" to gifSrcFile,
                    "badgif" to corruptGifFile,
                    "misnamedpng" to misnamedPngFile,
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
            // Share copies now use a per-call temp file name; locate the copy via the returned Uri.
            val cleanedJpeg = File(cleanDir, jpegShareUri!!.lastPathSegment!!)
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
            val reencodedFile = File(cleanDir, reencodedUri.lastPathSegment!!)
            assertTrue(reencodedFile.exists() && reencodedFile.length() > 0L)
            val reencodedExif = ExifInterface(reencodedFile.absolutePath)
            assertNull(reencodedExif.latLong)
            assertNull(reencodedExif.getAttribute(ExifInterface.TAG_MAKE))

            // 2b. RAW image re-encodes to clean .jpg without leaking GPS/camera EXIF
            val rawItem = sampleItem(
                id = 204L,
                uri = "content://$authority/goodheic",
                displayName = "RAW_204.dng",
                mimeType = "image/x-adobe-dng",
            )
            val rawShareUri = ExifStripper.createShareUri(
                context = context,
                item = rawItem,
                stripMetadata = true,
                dispatchers = testDispatchers(),
            )
            assertNotNull(rawShareUri)
            assertTrue(rawShareUri!!.lastPathSegment!!.endsWith(".jpg"))
            val cleanedRawFile = File(cleanDir, rawShareUri.lastPathSegment!!)
            assertTrue(cleanedRawFile.exists() && cleanedRawFile.length() > 0L)
            val cleanedRawExif = ExifInterface(cleanedRawFile.absolutePath)
            assertNull(cleanedRawExif.latLong)
            assertNull(cleanedRawExif.getAttribute(ExifInterface.TAG_MAKE))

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
            assertTrue(cleanDir.listFiles { _, name -> name.startsWith("clean_202_") }.isNullOrEmpty())

            // 3b. Corrupt video returns null when stripMetadata=true (never leaks sourceUri)
            val badVideoItem = sampleItem(
                id = 205L,
                uri = "content://$authority/badheic",
                displayName = "VID_205.mp4",
                mimeType = "video/mp4",
            ).copy(mediaType = MediaType.VIDEO)
            assertNull(
                ExifStripper.createShareUri(
                    context = context,
                    item = badVideoItem,
                    stripMetadata = true,
                    dispatchers = testDispatchers(),
                ),
            )
            assertTrue(cleanDir.listFiles { _, name -> name.startsWith("clean_205_") }.isNullOrEmpty())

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
            assertTrue(cleanDir.listFiles { _, name -> name.startsWith("clean_203_") }.isNullOrEmpty())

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

            // 6. Motion Photo JPEG: stripping must also drop the MP4 appended after EOI,
            // otherwise the embedded video (and its own GPS metadata) leaks into the share.
            // Kept in this method: a second FileProvider-using method in this class fails
            // under Robolectric because provider roots from the first method leak over.
            val motionItem = sampleItem(
                id = 104L,
                uri = "content://$authority/motion1",
                displayName = "IMG_104.jpg",
                mimeType = "image/jpeg",
            )
            val motionUri = ExifStripper.createShareUri(
                context = context,
                item = motionItem,
                stripMetadata = true,
                dispatchers = testDispatchers(),
            )
            assertNotNull(motionUri)
            val cleanedMotion = File(cleanDir, motionUri!!.lastPathSegment!!)
            assertTrue(cleanedMotion.exists())
            val cleanedMotionBytes = cleanedMotion.readBytes()
            assertFalse(
                String(cleanedMotionBytes, Charsets.ISO_8859_1).contains("SECRET_GPS_MARKER"),
            )
            assertNull(MotionPhotoDetector.detect(cleanedMotionBytes))
            val cleanedMotionExif = ExifInterface(cleanedMotion.absolutePath)
            assertNull(cleanedMotionExif.latLong)
            assertNull(cleanedMotionExif.getAttribute(ExifInterface.TAG_MAKE))

            // 7. Multi-selection preparation honors the strip switch for every
            // item: off passes originals through, on shares only clean copies
            // (with HEIC re-encoded items advertised as image/jpeg), and an
            // item whose clean copy fails is dropped rather than shared raw.
            // Kept here for the same FileProvider reason as scenario 6.
            val multiItems = listOf(jpegItem, motionItem, goodHeicItem)
            val unstrippedMulti = ExifStripper.prepareShareSelection(
                context = context,
                items = multiItems,
                stripExifOnShare = false,
                dispatchers = testDispatchers(),
            )
            assertEquals(multiItems.map { it.contentUri.toUri() }, unstrippedMulti.uris)
            assertEquals(multiItems, unstrippedMulti.items)

            val strippedMulti = ExifStripper.prepareShareSelection(
                context = context,
                items = multiItems,
                stripExifOnShare = true,
                dispatchers = testDispatchers(),
            )
            assertEquals(3, strippedMulti.items.size)
            assertEquals(3, strippedMulti.uris.size)
            assertTrue(strippedMulti.uris.none { it.toString().contains(authority) })
            assertTrue(strippedMulti.uris.all { it.lastPathSegment?.endsWith(".jpg") == true })
            assertEquals("image/jpeg", strippedMulti.items[2].mimeType)

            val withCorrupt = ExifStripper.prepareShareSelection(
                context = context,
                items = listOf(jpegItem, badHeicItem),
                stripExifOnShare = true,
                dispatchers = testDispatchers(),
            )
            assertEquals(listOf(jpegItem.id), withCorrupt.items.map { it.id })
            assertEquals(1, withCorrupt.uris.size)

            // 8. GIF stripping: removes Comment and XMP DataXMP extensions while keeping animation
            // frames, returns a FileProvider URI when stripMetadata=true, and fails closed (null)
            // on corrupt GIFs without ever returning the original sourceUri.
            val gifItem = sampleItem(
                id = 206L,
                uri = "content://$authority/goodgif",
                displayName = "anim_206.gif",
                mimeType = "image/gif",
            )
            val gifShareUri = ExifStripper.createShareUri(
                context = context,
                item = gifItem,
                stripMetadata = true,
                dispatchers = testDispatchers(),
            )
            assertNotNull(gifShareUri)
            assertFalse(gifShareUri.toString().contains(authority))
            assertTrue(gifShareUri!!.lastPathSegment!!.endsWith(".gif"))
            val cleanedGifFile = File(cleanDir, gifShareUri.lastPathSegment!!)
            assertTrue(cleanedGifFile.exists())
            val cleanedGifBytes = cleanedGifFile.readBytes()
            assertFalse(containsBytes(cleanedGifBytes, ascii("SECRET_COMMENT")))
            assertFalse(containsBytes(cleanedGifBytes, ascii("SECRET_XMP_ID")))
            assertFalse(containsBytes(cleanedGifBytes, ascii("XMP DataXMP")))
            assertTrue(containsBytes(cleanedGifBytes, ascii("NETSCAPE2.0")))
            assertEquals(2, cleanedGifBytes.count { it == 0x2C.toByte() })

            val badGifItem = sampleItem(
                id = 207L,
                uri = "content://$authority/badgif",
                displayName = "corrupt_207.gif",
                mimeType = "image/gif",
            )
            assertNull(
                ExifStripper.createShareUri(
                    context = context,
                    item = badGifItem,
                    stripMetadata = true,
                    dispatchers = testDispatchers(),
                ),
            )
            assertTrue(cleanDir.listFiles { _, name -> name.startsWith("clean_207_") }.isNullOrEmpty())

            val gifSelection = ExifStripper.prepareShareSelection(
                context = context,
                items = listOf(gifItem, badGifItem),
                stripExifOnShare = true,
                dispatchers = testDispatchers(),
            )
            assertEquals(listOf(gifItem.id), gifSelection.items.map { it.id })
            assertEquals(1, gifSelection.uris.size)
            assertEquals("image/gif", gifSelection.items.single().mimeType)

            // 8. Misnamed PNG (.jpg filename containing PNG bytes) is rewritten with .png extension and image/png MIME.
            val misnamedPngItem = sampleItem(
                id = 208L,
                uri = "content://$authority/misnamedpng",
                displayName = "screenshot.jpg",
                mimeType = "image/jpeg",
            )
            val misnamedShareUri = ExifStripper.createShareUri(
                context = context,
                item = misnamedPngItem,
                stripMetadata = true,
                dispatchers = testDispatchers(),
            )
            assertNotNull(misnamedShareUri)
            val resolvedPngUri = misnamedShareUri!!
            assertTrue(resolvedPngUri.toString().endsWith(".png"))
            assertEquals("image/png", ExifStripper.shareItemWithAdjustedMime(misnamedPngItem, resolvedPngUri).mimeType)
            val cleanedMisnamedPng = File(cleanDir, resolvedPngUri.lastPathSegment!!)
            assertFalse(containsBytes(cleanedMisnamedPng.readBytes(), ascii("SECRET_PNG_GPS")))
        } finally {
            jpegSrcFile.delete()
            decodableHeicFile.delete()
            corruptHeicFile.delete()
            corruptJpegFile.delete()
            motionSrcFile.delete()
            gifSrcFile.delete()
            corruptGifFile.delete()
            misnamedPngFile.delete()
            cleanDir.deleteRecursively()
        }
    }

    @Test
    fun `shareItemWithAdjustedMime maps re-encoded images to jpeg and remuxed videos to mp4`() {
        val heic = sampleItem(301L, "content://media/301", "IMG_301.heic", "image/heic")
        assertEquals(
            "image/jpeg",
            ExifStripper.shareItemWithAdjustedMime(
                heic,
                "content://x.fileprovider/shared_clean/clean_301_1234.jpg".toUri(),
            ).mimeType,
        )

        val raw = sampleItem(303L, "content://media/303", "RAW_303.dng", "image/x-adobe-dng")
        assertEquals(
            "image/jpeg",
            ExifStripper.shareItemWithAdjustedMime(
                raw,
                "content://x.fileprovider/shared_clean/clean_303_1234.jpg".toUri(),
            ).mimeType,
        )

        val mov = sampleItem(304L, "content://media/304", "VID_304.mov", "video/quicktime")
            .copy(mediaType = MediaType.VIDEO)
        assertEquals(
            "video/mp4",
            ExifStripper.shareItemWithAdjustedMime(
                mov,
                "content://x.fileprovider/shared_clean/clean_304_1234.mp4".toUri(),
            ).mimeType,
        )

        val png = sampleItem(302L, "content://media/302", "IMG_302.png", "image/png")
        assertEquals(
            "image/png",
            ExifStripper.shareItemWithAdjustedMime(png, png.contentUri.toUri()).mimeType,
        )
        assertEquals("image/heic", heic.mimeType)
    }

    private fun ints(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > haystack.size) return -1
        for (start in 0..haystack.size - needle.size) {
            if (needle.indices.all { haystack[start + it] == needle[it] }) return start
        }
        return -1
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean =
        indexOfBytes(haystack, needle) >= 0

    private fun jpegSegment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return byteArrayOf(
            0xFF.toByte(), marker.toByte(),
            (length shr 8).toByte(), length.toByte(),
        ) + payload
    }

    private fun be32(value: Int): ByteArray = ints(
        (value ushr 24) and 0xFF,
        (value ushr 16) and 0xFF,
        (value ushr 8) and 0xFF,
        value and 0xFF,
    )

    private fun le32(value: Int): ByteArray = ints(
        value and 0xFF,
        (value ushr 8) and 0xFF,
        (value ushr 16) and 0xFF,
        (value ushr 24) and 0xFF,
    )

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val typeBytes = ascii(type)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        return be32(data.size) + typeBytes + data + be32(crc.value.toInt())
    }

    private fun webpChunk(type: String, data: ByteArray): ByteArray {
        val padded = if (data.size % 2 == 0) data else data + byteArrayOf(0)
        return ascii(type) + le32(data.size) + padded
    }

    @Test
    fun `stripJpegNonImageSegments drops XMP IPTC COM and post-EOI tail but keeps image segments`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entropy = ints(0x11, 0xFF, 0x00, 0x22, 0xFF, 0xD5, 0x33, 0x44)
        val jpegBytes = ints(0xFF, 0xD8) +
            jpegSegment(0xE0, ascii("JFIF\u0000") + ints(1, 1, 0, 0, 1, 0, 1, 0, 0)) +
            jpegSegment(0xE1, ascii("http://ns.adobe.com/xap/1.0/\u0000SECRET_XMP")) +
            jpegSegment(0xE1, ascii("Exif\u0000\u0000SECRET_EXIF_GPS")) +
            jpegSegment(0xED, ascii("Photoshop 3.0\u0000SECRET_IPTC")) +
            jpegSegment(0xFE, ascii("SECRET_COMMENT")) +
            jpegSegment(0xE2, ascii("ICC_PROFILE\u0000ICC_KEEP_CHUNK")) +
            jpegSegment(0xE2, ascii("SECRET_APP2")) +
            jpegSegment(0xDB, ints(0, 1, 2, 3)) +
            jpegSegment(0xC0, ints(8, 0, 16, 0, 16, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)) +
            jpegSegment(0xC4, ints(0, 1, 0)) +
            jpegSegment(0xDA, ints(3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0)) +
            entropy +
            ints(0xFF, 0xD9) +
            ascii("SECRET_TAIL")
        val file = File.createTempFile("strip_jpeg_", ".jpg", context.cacheDir)
        try {
            file.writeBytes(jpegBytes)
            assertTrue(ExifStripper.stripJpegNonImageSegments(file))

            val cleaned = file.readBytes()
            for (secret in listOf(
                "SECRET_XMP", "SECRET_EXIF_GPS", "SECRET_IPTC", "SECRET_COMMENT",
                "SECRET_APP2", "SECRET_TAIL",
            )) {
                assertFalse("$secret leaked", containsBytes(cleaned, ascii(secret)))
            }
            assertFalse(containsBytes(cleaned, ints(0xFF, 0xE1)))
            assertFalse(containsBytes(cleaned, ints(0xFF, 0xED)))
            assertFalse(containsBytes(cleaned, ints(0xFF, 0xFE)))
            // Image-bearing segments and entropy bytes survive intact.
            assertTrue(containsBytes(cleaned, ascii("ICC_KEEP_CHUNK")))
            assertTrue(containsBytes(cleaned, ints(0xFF, 0xE0)))
            assertTrue(containsBytes(cleaned, ints(0xFF, 0xDB)))
            assertTrue(containsBytes(cleaned, ints(0xFF, 0xC0)))
            assertTrue(containsBytes(cleaned, ints(0xFF, 0xC4)))
            assertTrue(containsBytes(cleaned, ints(0xFF, 0xDA)))
            assertTrue(containsBytes(cleaned, entropy))
            assertEquals(0xFF, cleaned[cleaned.size - 2].toInt() and 0xFF)
            assertEquals(0xD9, cleaned[cleaned.size - 1].toInt() and 0xFF)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripJpegNonImageSegments drops post-SOS COM and APP1 segments without dangling markers`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entropy = ints(0x11, 0xFF, 0x00, 0x22, 0xFF, 0xFF, 0xD5, 0x33, 0x44)
        val jpegBytes = ints(0xFF, 0xD8) +
            jpegSegment(0xDB, ints(0, 1, 2, 3)) +
            jpegSegment(0xC0, ints(8, 0, 16, 0, 16, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)) +
            jpegSegment(0xC4, ints(0, 1, 0)) +
            jpegSegment(0xDA, ints(3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0)) +
            entropy +
            jpegSegment(0xFE, ascii("POST_SOS_SECRET_COMMENT")) +
            jpegSegment(0xE1, ascii("Exif\u0000\u0000POST_SOS_SECRET_EXIF")) +
            ints(0xFF, 0xD9)
        val file = File.createTempFile("strip_jpeg_post_sos_", ".jpg", context.cacheDir)
        try {
            file.writeBytes(jpegBytes)
            assertTrue(ExifStripper.stripJpegNonImageSegments(file))

            val cleaned = file.readBytes()
            assertFalse(containsBytes(cleaned, ascii("POST_SOS_SECRET_COMMENT")))
            assertFalse(containsBytes(cleaned, ascii("POST_SOS_SECRET_EXIF")))
            assertFalse("dangling COM marker leaked", containsBytes(cleaned, ints(0xFF, 0xFE)))
            assertFalse("dangling APP1 marker leaked", containsBytes(cleaned, ints(0xFF, 0xE1)))
            assertTrue(containsBytes(cleaned, entropy))
            // Entropy must be followed immediately by EOI (0xFF 0xD9) with no dangling bytes.
            val entropyEnd = indexOfBytes(cleaned, entropy) + entropy.size
            assertEquals(cleaned.size, entropyEnd + 2)
            assertEquals(0xFF, cleaned[entropyEnd].toInt() and 0xFF)
            assertEquals(0xD9, cleaned[entropyEnd + 1].toInt() and 0xFF)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripPngMetadataChunks drops text and EXIF chunks and post-IEND tail but keeps image chunks`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val signature = ints(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = pngChunk("IHDR", ints(0, 0, 0, 16, 0, 0, 0, 16, 8, 2, 0, 0, 0))
        val gama = pngChunk("gAMA", ints(0, 0, 0xB1, 0x8F))
        val idat = pngChunk("IDAT", ints(0x78, 0x9C, 1, 2, 3))
        val iend = pngChunk("IEND", ByteArray(0))
        val pngBytes = signature + ihdr + gama +
            pngChunk("tEXt", ascii("Comment\u0000SECRET_TEXT")) +
            pngChunk("iTXt", ascii("XML:com.adobe.xmp\u0000\u0000\u0000\u0000\u0000SECRET_ITXT")) +
            pngChunk("zTXt", ascii("Compressed\u0000\u0000SECRET_ZTXT")) +
            pngChunk("eXIf", ascii("II*\u0000SECRET_EXIF")) +
            idat + iend +
            ascii("SECRET_TAIL")
        val file = File.createTempFile("strip_png_", ".png", context.cacheDir)
        try {
            file.writeBytes(pngBytes)
            assertTrue(ExifStripper.stripPngMetadataChunks(file))

            val cleaned = file.readBytes()
            for (secret in listOf(
                "SECRET_TEXT", "SECRET_ITXT", "SECRET_ZTXT", "SECRET_EXIF", "SECRET_TAIL",
            )) {
                assertFalse("$secret leaked", containsBytes(cleaned, ascii(secret)))
            }
            for (droppedType in listOf("tEXt", "iTXt", "zTXt", "eXIf")) {
                assertFalse("$droppedType leaked", containsBytes(cleaned, ascii(droppedType)))
            }
            assertTrue(cleaned.copyOfRange(0, 8).contentEquals(signature))
            for (keptType in listOf("IHDR", "gAMA", "IDAT", "IEND")) {
                assertTrue(containsBytes(cleaned, ascii(keptType)))
            }
            assertEquals(
                signature.size + ihdr.size + gama.size + idat.size + iend.size,
                cleaned.size,
            )
            assertTrue(
                cleaned.copyOfRange(cleaned.size - iend.size, cleaned.size).contentEquals(iend),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripWebpMetadataChunks drops EXIF and XMP chunks and clears VP8X flags`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        // VP8X flags: alpha bit kept, EXIF (0x08) and XMP (0x04) bits to be cleared.
        val vp8xPayload = byteArrayOf(0x1C, 0, 0, 0, 15, 0, 0, 15, 0, 0)
        val body = ascii("WEBP") +
            webpChunk("VP8X", vp8xPayload) +
            webpChunk("VP8 ", ints(1, 2, 3)) +
            webpChunk("EXIF", ascii("SECRET_EXIF")) +
            webpChunk("XMP ", ascii("SECRET_XMP_WEBP"))
        val webpBytes = ascii("RIFF") + le32(body.size) + body
        val file = File.createTempFile("strip_webp_", ".webp", context.cacheDir)
        try {
            file.writeBytes(webpBytes)
            assertTrue(ExifStripper.stripWebpMetadataChunks(file))

            val cleaned = file.readBytes()
            assertFalse(containsBytes(cleaned, ascii("SECRET_EXIF")))
            assertFalse(containsBytes(cleaned, ascii("SECRET_XMP_WEBP")))
            assertTrue(containsBytes(cleaned, ascii("VP8 ")))
            val riffSize = (cleaned[4].toInt() and 0xFF) or
                ((cleaned[5].toInt() and 0xFF) shl 8) or
                ((cleaned[6].toInt() and 0xFF) shl 16) or
                ((cleaned[7].toInt() and 0xFF) shl 24)
            assertEquals(cleaned.size - 8, riffSize)
            val vp8xIndex = indexOfBytes(cleaned, ascii("VP8X"))
            assertTrue(vp8xIndex >= 0)
            assertEquals(0x10, cleaned[vp8xIndex + 8].toInt() and 0xFF)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripJpegNonImageSegments preserves valid Adobe APP14 and DAC while dropping non-Adobe APP14`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val adobePayload = ascii("Adobe") + ints(0x00, 0x64, 0x00, 0x00, 0x00, 0x00, 0x02)
        assertEquals(12, adobePayload.size)
        val fakeApp14Payload = ascii("NotAdobe1234")
        val shortAdobePayload = ascii("Adobe") + ints(0x00, 0x64)
        val dacPayload = ints(0x00, 0x05)
        val entropy = ints(0x11, 0x22, 0x33)
        val jpegBytes = ints(0xFF, 0xD8) +
            jpegSegment(0xEE, adobePayload) +
            jpegSegment(0xEE, fakeApp14Payload) +
            jpegSegment(0xEE, shortAdobePayload) +
            jpegSegment(0xCC, dacPayload) +
            jpegSegment(0xDB, ints(0, 1, 2, 3)) +
            jpegSegment(0xC0, ints(8, 0, 16, 0, 16, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)) +
            jpegSegment(0xC4, ints(0, 1, 0)) +
            jpegSegment(0xDA, ints(3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0)) +
            entropy +
            ints(0xFF, 0xD9)
        val file = File.createTempFile("strip_jpeg_adobe_", ".jpg", context.cacheDir)
        try {
            file.writeBytes(jpegBytes)
            assertTrue(ExifStripper.stripJpegNonImageSegments(file))

            val cleaned = file.readBytes()
            assertTrue(containsBytes(cleaned, jpegSegment(0xEE, adobePayload)))
            assertTrue(containsBytes(cleaned, jpegSegment(0xCC, dacPayload)))
            assertFalse(containsBytes(cleaned, fakeApp14Payload))
            assertFalse(containsBytes(cleaned, jpegSegment(0xEE, shortAdobePayload)))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripJpegNonImageSegments rejects malformed jpegs missing SOF or SOS`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val missingSof = ints(0xFF, 0xD8) +
            jpegSegment(0xDA, ints(3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0)) +
            ints(0x11, 0x22, 0xFF, 0xD9)
        val missingSos = ints(0xFF, 0xD8) +
            jpegSegment(0xC0, ints(8, 0, 16, 0, 16, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)) +
            ints(0xFF, 0xD9)
        val fileMissingSof = File.createTempFile("strip_jpeg_no_sof_", ".jpg", context.cacheDir)
        val fileMissingSos = File.createTempFile("strip_jpeg_no_sos_", ".jpg", context.cacheDir)
        try {
            fileMissingSof.writeBytes(missingSof)
            assertFalse(ExifStripper.stripJpegNonImageSegments(fileMissingSof))
            assertTrue(fileMissingSof.readBytes().contentEquals(missingSof))

            fileMissingSos.writeBytes(missingSos)
            assertFalse(ExifStripper.stripJpegNonImageSegments(fileMissingSos))
            assertTrue(fileMissingSos.readBytes().contentEquals(missingSos))
        } finally {
            fileMissingSof.delete()
            fileMissingSos.delete()
        }
    }

    @Test
    fun `stripPngMetadataChunks preserves HDR color chunks cICP mDCV cLLI`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val signature = ints(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = pngChunk("IHDR", ints(0, 0, 0, 16, 0, 0, 0, 16, 8, 2, 0, 0, 0))
        val cicp = pngChunk("cICP", ints(9, 16, 0, 1))
        val mdcv = pngChunk("mDCV", ByteArray(24) { it.toByte() })
        val clli = pngChunk("cLLI", ints(0, 0, 0x27, 0x10, 0, 0, 0x0F, 0xA0))
        val idat = pngChunk("IDAT", ints(0x78, 0x9C, 1, 2, 3))
        val iend = pngChunk("IEND", ByteArray(0))
        val pngBytes = signature + ihdr + cicp + mdcv + clli +
            pngChunk("tEXt", ascii("Secret\u0000DROP_ME")) +
            idat + iend
        val file = File.createTempFile("strip_png_cicp_", ".png", context.cacheDir)
        try {
            file.writeBytes(pngBytes)
            assertTrue(ExifStripper.stripPngMetadataChunks(file))

            val cleaned = file.readBytes()
            assertTrue(containsBytes(cleaned, cicp))
            assertTrue(containsBytes(cleaned, mdcv))
            assertTrue(containsBytes(cleaned, clli))
            assertFalse(containsBytes(cleaned, ascii("DROP_ME")))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripPngMetadataChunks rejects APNG chunks`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val signature = ints(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = pngChunk("IHDR", ints(0, 0, 0, 16, 0, 0, 0, 16, 8, 2, 0, 0, 0))
        val idat = pngChunk("IDAT", ints(0x78, 0x9C, 1, 2, 3))
        val iend = pngChunk("IEND", ByteArray(0))

        for (apngType in listOf("acTL", "fcTL", "fdAT")) {
            val apngBytes = signature + ihdr + pngChunk(apngType, ints(0, 0, 0, 2, 0, 0, 0, 0)) + idat + iend
            val file = File.createTempFile("strip_apng_${apngType}_", ".png", context.cacheDir)
            try {
                file.writeBytes(apngBytes)
                assertFalse("APNG with $apngType should be rejected", ExifStripper.stripPngMetadataChunks(file))
                assertTrue(file.readBytes().contentEquals(apngBytes))
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun `stripPngMetadataChunks rejects malformed pngs missing IHDR or IDAT`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val signature = ints(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = pngChunk("IHDR", ints(0, 0, 0, 16, 0, 0, 0, 16, 8, 2, 0, 0, 0))
        val idat = pngChunk("IDAT", ints(0x78, 0x9C, 1, 2, 3))
        val iend = pngChunk("IEND", ByteArray(0))

        val missingIhdr = signature + idat + iend
        val missingIdat = signature + ihdr + iend
        val fileNoIhdr = File.createTempFile("strip_png_no_ihdr_", ".png", context.cacheDir)
        val fileNoIdat = File.createTempFile("strip_png_no_idat_", ".png", context.cacheDir)
        try {
            fileNoIhdr.writeBytes(missingIhdr)
            assertFalse(ExifStripper.stripPngMetadataChunks(fileNoIhdr))
            assertTrue(fileNoIhdr.readBytes().contentEquals(missingIhdr))

            fileNoIdat.writeBytes(missingIdat)
            assertFalse(ExifStripper.stripPngMetadataChunks(fileNoIdat))
            assertTrue(fileNoIdat.readBytes().contentEquals(missingIdat))
        } finally {
            fileNoIhdr.delete()
            fileNoIdat.delete()
        }
    }

    @Test
    fun `stripWebpMetadataChunks enforces allowlist and drops trailing bytes after RIFF container`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        // VP8X flags: ICCP (0x20) + alpha (0x10) kept; EXIF (0x08) + XMP (0x04) cleared.
        val vp8xPayload = byteArrayOf(0x3C, 0, 0, 0, 15, 0, 0, 15, 0, 0)
        val body = ascii("WEBP") +
            webpChunk("VP8X", vp8xPayload) +
            webpChunk("ICCP", ascii("KEEP_ICC_PROFILE")) +
            webpChunk("ALPH", ints(0x00, 0x11, 0x22, 0x33)) +
            webpChunk("VP8 ", ints(1, 2, 3, 4)) +
            webpChunk("LIST", ascii("INFO_SECRET_LIST")) +
            webpChunk("C2PA", ascii("SECRET_C2PA_CRED")) +
            webpChunk("VEND", ascii("SECRET_VENDOR_CHUNK"))
        val webpBytes = ascii("RIFF") + le32(body.size) + body + ascii("SECRET_POST_RIFF_TAIL")
        val file = File.createTempFile("strip_webp_allowlist_", ".webp", context.cacheDir)
        try {
            file.writeBytes(webpBytes)
            assertTrue(ExifStripper.stripWebpMetadataChunks(file))

            val cleaned = file.readBytes()
            for (secret in listOf(
                "INFO_SECRET_LIST",
                "SECRET_C2PA_CRED",
                "SECRET_VENDOR_CHUNK",
                "SECRET_POST_RIFF_TAIL",
            )) {
                assertFalse("$secret leaked", containsBytes(cleaned, ascii(secret)))
            }
            for (droppedType in listOf("LIST", "C2PA", "VEND")) {
                assertFalse("$droppedType chunk leaked", containsBytes(cleaned, ascii(droppedType)))
            }
            assertTrue(containsBytes(cleaned, ascii("KEEP_ICC_PROFILE")))
            assertTrue(containsBytes(cleaned, ascii("ALPH")))
            assertTrue(containsBytes(cleaned, ascii("VP8 ")))
            val riffSize = (cleaned[4].toInt() and 0xFF) or
                ((cleaned[5].toInt() and 0xFF) shl 8) or
                ((cleaned[6].toInt() and 0xFF) shl 16) or
                ((cleaned[7].toInt() and 0xFF) shl 24)
            assertEquals(cleaned.size - 8, riffSize)
            val vp8xIndex = indexOfBytes(cleaned, ascii("VP8X"))
            assertTrue(vp8xIndex >= 0)
            assertEquals(0x30, cleaned[vp8xIndex + 8].toInt() and 0xFF)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripJpegNonImageSegments keeps thumbnail-free JFIF APP0 and drops JFXX or thumbnail-bearing APP0`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cleanJfif = ascii("JFIF\u0000") + ints(1, 1, 0, 0, 1, 0, 1, 0, 0)
        assertEquals(14, cleanJfif.size)
        // JFIF with 1x1 RGB thumbnail (payload size 14 + 3 = 17, Xthumb=1, Ythumb=1)
        val thumbJfif = ascii("JFIF\u0000") + ints(1, 1, 0, 0, 1, 0, 1, 1, 1, 0xAA, 0xBB, 0xCC)
        // JFIF with 14 bytes but non-zero thumbnail dimensions
        val nonZeroThumbHeaderJfif = ascii("JFIF\u0000") + ints(1, 1, 0, 0, 1, 0, 1, 1, 0)
        // JFXX extension APP0
        val jfxxPayload = ascii("JFXX\u0000") + ints(0x10) + ascii("SECRET_JFXX_THUMB")
        // Non-JFIF APP0
        val customApp0 = ascii("VENDOR_APP0_SECRET")
        val entropy = ints(0x11, 0x22, 0x33)

        val jpegBytes = ints(0xFF, 0xD8) +
            jpegSegment(0xE0, cleanJfif) +
            jpegSegment(0xE0, thumbJfif) +
            jpegSegment(0xE0, nonZeroThumbHeaderJfif) +
            jpegSegment(0xE0, jfxxPayload) +
            jpegSegment(0xE0, customApp0) +
            jpegSegment(0xDB, ints(0, 1, 2, 3)) +
            jpegSegment(0xC0, ints(8, 0, 16, 0, 16, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)) +
            jpegSegment(0xC4, ints(0, 1, 0)) +
            jpegSegment(0xDA, ints(3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0)) +
            entropy +
            ints(0xFF, 0xD9)

        val file = File.createTempFile("strip_jpeg_app0_", ".jpg", context.cacheDir)
        try {
            file.writeBytes(jpegBytes)
            assertTrue(ExifStripper.stripJpegNonImageSegments(file))

            val cleaned = file.readBytes()
            assertTrue(containsBytes(cleaned, jpegSegment(0xE0, cleanJfif)))
            assertFalse(containsBytes(cleaned, jpegSegment(0xE0, thumbJfif)))
            assertFalse(containsBytes(cleaned, jpegSegment(0xE0, nonZeroThumbHeaderJfif)))
            assertFalse(containsBytes(cleaned, ascii("SECRET_JFXX_THUMB")))
            assertFalse(containsBytes(cleaned, ascii("VENDOR_APP0_SECRET")))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripGifMetadataExtensions handles GIF87a, Adobe XMP magic trailer, comments, and trailing bytes`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val gct = ints(0x00, 0x00, 0x00, 0xFF, 0xFF, 0xFF)
        val frame = ints(0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44, 0x01, 0x00)
        val magicTrailer = ints(0x01) + ByteArray(256) { (255 - it).toByte() } + ints(0x00)
        val rawXmp = ascii("<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?><x:xmpmeta>SECRET_ADOBE_XMP</x:xmpmeta><?xpacket end=\"w\"?>")

        val gif89Bytes = ascii("GIF89a") +
            ints(0x01, 0x00, 0x01, 0x00, 0x80, 0x00, 0x00) +
            gct +
            ints(0x21, 0xFE, 0x0B) + ascii("COMMENT_ONE") + ints(0x00) +
            ints(0x21, 0xFF, 0x0B) + ascii("XMP DataXMP") + rawXmp + magicTrailer +
            ints(0x21, 0xFE, 0x0B) + ascii("COMMENT_TWO") + ints(0x00) +
            frame +
            ints(0x3B) +
            ascii("SECRET_POST_TRAILER")

        val gif87Bytes = ascii("GIF87a") +
            ints(0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00) +
            frame +
            ints(0x3B)

        val noImageGif = ascii("GIF89a") +
            ints(0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00) +
            ints(0x3B)

        val gif89File = File.createTempFile("strip_gif89_", ".gif", context.cacheDir)
        val gif87File = File.createTempFile("strip_gif87_", ".gif", context.cacheDir)
        val noImageFile = File.createTempFile("strip_gif_empty_", ".gif", context.cacheDir)
        try {
            gif89File.writeBytes(gif89Bytes)
            assertTrue(ExifStripper.stripGifMetadataExtensions(gif89File))
            val cleaned89 = gif89File.readBytes()
            assertFalse(containsBytes(cleaned89, ascii("COMMENT_ONE")))
            assertFalse(containsBytes(cleaned89, ascii("COMMENT_TWO")))
            assertFalse(containsBytes(cleaned89, ascii("SECRET_ADOBE_XMP")))
            assertFalse(containsBytes(cleaned89, ascii("SECRET_POST_TRAILER")))
            assertTrue(containsBytes(cleaned89, frame))
            assertEquals(0x3B, cleaned89.last().toInt() and 0xFF)

            gif87File.writeBytes(gif87Bytes)
            assertTrue(ExifStripper.stripGifMetadataExtensions(gif87File))
            assertTrue(gif87File.readBytes().contentEquals(gif87Bytes))

            noImageFile.writeBytes(noImageGif)
            assertFalse(ExifStripper.stripGifMetadataExtensions(noImageFile))
            assertTrue(noImageFile.readBytes().contentEquals(noImageGif))
        } finally {
            gif89File.delete()
            gif87File.delete()
            noImageFile.delete()
        }
    }

    @Test
    fun `shareItemWithAdjustedMime aligns png and webp container extensions`() {
        val mislabeled = sampleItem(9L, "content://media/9", "photo.jpg", "image/jpeg")
        assertEquals(
            "image/png",
            ExifStripper.shareItemWithAdjustedMime(mislabeled, "content://authority/shared_clean/clean_9.png".toUri()).mimeType,
        )
        assertEquals(
            "image/webp",
            ExifStripper.shareItemWithAdjustedMime(mislabeled, "content://authority/shared_clean/clean_9.webp".toUri()).mimeType,
        )
        assertEquals(
            "image/jpeg",
            ExifStripper.shareItemWithAdjustedMime(
                mislabeled.copy(mimeType = "image/heic"),
                "content://authority/shared_clean/clean_9.jpg".toUri(),
            ).mimeType,
        )
    }

    @Test
    fun `stripGifMetadataExtensions uses whitelist keeping GCE and loop extensions while dropping plain text and private app blocks`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val gifNetscape = ints(0x21, 0xFF, 0x0B) + ascii("NETSCAPE2.0") + ints(0x03, 0x01, 0x00, 0x00, 0x00)
        val gifAnimexts = ints(0x21, 0xFF, 0x0B) + ascii("ANIMEXTS1.0") + ints(0x03, 0x01, 0x00, 0x00, 0x00)
        val gifGce = ints(0x21, 0xF9, 0x04, 0x00, 0x0A, 0x00, 0x00, 0x00)
        val gifFrame = ints(0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44, 0x01, 0x00)
        val gifComment = ints(0x21, 0xFE, 0x0E) + ascii("SECRET_COMMENT") + ints(0x00)
        val gifXmp = ints(0x21, 0xFF, 0x0B) + ascii("XMP DataXMP") +
            ints(0x0D) + ascii("SECRET_XMP_ID") + ints(0x00)
        // Plain Text Extension (0x21 0x01, 12-byte header + text sub-block + terminator)
        val gifPlainText = ints(0x21, 0x01, 0x0C) + ByteArray(12) +
            ints(0x10) + ascii("SECRET_PLAINTEXT") + ints(0x00)
        // Arbitrary private Application Extension (e.g. vendor metadata)
        val gifPrivateApp = ints(0x21, 0xFF, 0x0B) + ascii("PRIVMETA1.0") +
            ints(0x0E) + ascii("SECRET_PRIVATE") + ints(0x00)
        val gifBytes = ascii("GIF89a") +
            ints(0x01, 0x00, 0x01, 0x00, 0x80, 0x00, 0x00) +
            ints(0x00, 0x00, 0x00, 0xFF, 0xFF, 0xFF) +
            gifNetscape +
            gifAnimexts +
            gifComment +
            gifXmp +
            gifPlainText +
            gifPrivateApp +
            gifGce + gifFrame +
            ints(0x3B) +
            ascii("SECRET_TRAILER_TAIL")

        val file = File.createTempFile("strip_gif_whitelist_", ".gif", context.cacheDir)
        try {
            file.writeBytes(gifBytes)
            assertTrue(ExifStripper.stripGifMetadataExtensions(file))

            val cleaned = file.readBytes()
            for (secret in listOf(
                "SECRET_COMMENT",
                "SECRET_XMP_ID",
                "XMP DataXMP",
                "SECRET_PLAINTEXT",
                "PRIVMETA1.0",
                "SECRET_PRIVATE",
                "SECRET_TRAILER_TAIL",
            )) {
                assertFalse("$secret leaked", containsBytes(cleaned, ascii(secret)))
            }
            assertTrue(containsBytes(cleaned, ascii("NETSCAPE2.0")))
            assertTrue(containsBytes(cleaned, ascii("ANIMEXTS1.0")))
            assertTrue(containsBytes(cleaned, ints(0x21, 0xF9)))
            assertEquals(1, cleaned.count { it == 0x2C.toByte() })
            assertEquals(0x3B.toByte(), cleaned.last())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `stripJpegNonImageSegments drops oversized multi-chunk ICC and honors stripColorProfile`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val iccPrefix = ascii("ICC_PROFILE\u0000")
        val chunkBody = ByteArray(64_000) { 0x41 }
        val oversizedIccSegments = (1..17).fold(ByteArray(0)) { acc, seq ->
            acc + jpegSegment(0xE2, iccPrefix + byteArrayOf(seq.toByte(), 17) + chunkBody)
        }
        val entropy = ints(0x11, 0x22, 0x33)
        val bodyBase = ints(0xFF, 0xD8) +
            jpegSegment(0xDB, ints(0, 1, 2, 3)) +
            jpegSegment(0xC0, ints(8, 0, 16, 0, 16, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)) +
            jpegSegment(0xC4, ints(0, 1, 0))
        val bodyTail = jpegSegment(0xDA, ints(3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0)) +
            entropy +
            ints(0xFF, 0xD9)

        val oversizedFile = File.createTempFile("strip_jpeg_big_icc_", ".jpg", context.cacheDir)
        val smallIccFile = File.createTempFile("strip_jpeg_small_icc_", ".jpg", context.cacheDir)
        try {
            oversizedFile.writeBytes(bodyBase + oversizedIccSegments + bodyTail)
            assertTrue(ExifStripper.stripJpegNonImageSegments(oversizedFile))
            val cleanedOversized = oversizedFile.readBytes()
            assertFalse(containsBytes(cleanedOversized, iccPrefix))
            assertFalse(containsBytes(cleanedOversized, ints(0xFF, 0xE2)))
            assertTrue(containsBytes(cleanedOversized, entropy))

            val smallIcc = jpegSegment(0xE2, iccPrefix + byteArrayOf(1, 1) + ascii("SMALL_ICC_DATA"))
            smallIccFile.writeBytes(bodyBase + smallIcc + bodyTail)
            assertTrue(ExifStripper.stripJpegNonImageSegments(smallIccFile, stripColorProfile = true))
            val cleanedStrict = smallIccFile.readBytes()
            assertFalse(containsBytes(cleanedStrict, ascii("SMALL_ICC_DATA")))
            assertFalse(containsBytes(cleanedStrict, ints(0xFF, 0xE2)))
            assertTrue(containsBytes(cleanedStrict, entropy))
        } finally {
            oversizedFile.delete()
            smallIccFile.delete()
        }
    }

    @Test
    fun `stripPngMetadataChunks drops oversized iCCP and honors stripColorProfile`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val signature = ints(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = pngChunk("IHDR", ints(0, 0, 0, 16, 0, 0, 0, 16, 8, 2, 0, 0, 0))
        val idat = pngChunk("IDAT", ints(0x78, 0x9C, 1, 2, 3))
        val iend = pngChunk("IEND", ByteArray(0))
        val oversizedIccp = pngChunk("iCCP", ByteArray(ExifStripper.MAX_ICC_PROFILE_BYTES + 1) { 0x42 })
        val smallIccp = pngChunk("iCCP", ascii("sRGB\u0000\u0000SMALL_ICCP"))

        val oversizedFile = File.createTempFile("strip_png_big_icc_", ".png", context.cacheDir)
        val smallFile = File.createTempFile("strip_png_small_icc_", ".png", context.cacheDir)
        try {
            oversizedFile.writeBytes(signature + ihdr + oversizedIccp + idat + iend)
            assertTrue(ExifStripper.stripPngMetadataChunks(oversizedFile))
            val cleanedOversized = oversizedFile.readBytes()
            assertFalse(containsBytes(cleanedOversized, ascii("iCCP")))
            assertEquals(signature.size + ihdr.size + idat.size + iend.size, cleanedOversized.size)

            smallFile.writeBytes(signature + ihdr + smallIccp + idat + iend)
            assertTrue(ExifStripper.stripPngMetadataChunks(smallFile, stripColorProfile = true))
            val cleanedStrict = smallFile.readBytes()
            assertFalse(containsBytes(cleanedStrict, ascii("iCCP")))
            assertFalse(containsBytes(cleanedStrict, ascii("SMALL_ICCP")))
            assertEquals(signature.size + ihdr.size + idat.size + iend.size, cleanedStrict.size)
        } finally {
            oversizedFile.delete()
            smallFile.delete()
        }
    }

    @Test
    fun `stripWebpMetadataChunks drops oversized ICCP and clears VP8X flag on strict strip`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        // VP8X flags: ICCP (0x20) + alpha (0x10)
        val vp8xPayload = byteArrayOf(0x30, 0, 0, 0, 15, 0, 0, 15, 0, 0)
        val oversizedBody = ascii("WEBP") +
            webpChunk("VP8X", vp8xPayload) +
            webpChunk("ICCP", ByteArray(ExifStripper.MAX_ICC_PROFILE_BYTES + 1) { 0x43 }) +
            webpChunk("VP8 ", ints(1, 2, 3, 4))
        val smallBody = ascii("WEBP") +
            webpChunk("VP8X", vp8xPayload) +
            webpChunk("ICCP", ascii("SMALL_WEBP_ICC")) +
            webpChunk("VP8 ", ints(1, 2, 3, 4))

        val oversizedFile = File.createTempFile("strip_webp_big_icc_", ".webp", context.cacheDir)
        val smallFile = File.createTempFile("strip_webp_small_icc_", ".webp", context.cacheDir)
        try {
            oversizedFile.writeBytes(ascii("RIFF") + le32(oversizedBody.size) + oversizedBody)
            assertTrue(ExifStripper.stripWebpMetadataChunks(oversizedFile))
            val cleanedOversized = oversizedFile.readBytes()
            assertFalse(containsBytes(cleanedOversized, ascii("ICCP")))
            assertTrue(containsBytes(cleanedOversized, ascii("VP8 ")))
            val bigRiffSize = (cleanedOversized[4].toInt() and 0xFF) or
                ((cleanedOversized[5].toInt() and 0xFF) shl 8) or
                ((cleanedOversized[6].toInt() and 0xFF) shl 16) or
                ((cleanedOversized[7].toInt() and 0xFF) shl 24)
            assertEquals(cleanedOversized.size - 8, bigRiffSize)
            val bigVp8x = indexOfBytes(cleanedOversized, ascii("VP8X"))
            assertEquals(0x10, cleanedOversized[bigVp8x + 8].toInt() and 0xFF)

            smallFile.writeBytes(ascii("RIFF") + le32(smallBody.size) + smallBody)
            assertTrue(ExifStripper.stripWebpMetadataChunks(smallFile, stripColorProfile = true))
            val cleanedStrict = smallFile.readBytes()
            assertFalse(containsBytes(cleanedStrict, ascii("ICCP")))
            assertFalse(containsBytes(cleanedStrict, ascii("SMALL_WEBP_ICC")))
            val strictVp8x = indexOfBytes(cleanedStrict, ascii("VP8X"))
            assertEquals(0x10, cleanedStrict[strictVp8x + 8].toInt() and 0xFF)
        } finally {
            oversizedFile.delete()
            smallFile.delete()
        }
    }
}
