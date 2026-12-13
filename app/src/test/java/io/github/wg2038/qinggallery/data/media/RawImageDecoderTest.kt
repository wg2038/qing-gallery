package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Size
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RawImageDecoderTest {

    @Test
    fun `decodes from local file without reading whole file into heap byte array`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val rawFile = File.createTempFile("sample_raw_", ".dng", context.cacheDir)
        try {
            val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            FileOutputStream(rawFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            bmp.recycle()
            val exif = ExifInterface(rawFile)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            exif.saveAttributes()

            val result = SourceFetchResult(
                source = ImageSource(file = rawFile.toOkioPath(), fileSystem = FileSystem.SYSTEM),
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            )
            val options = Options(context = context, size = Size(512, 512))
            val loader = ImageLoader(context)
            val decoder = RawImageDecoder.Factory().create(result, options, loader)
            assertNotNull(decoder)

            val decoded = decoder!!.decode()
            assertNotNull(decoded)
            assertTrue(decoded!!.isSampled)
        } finally {
            rawFile.delete()
        }
    }

    @Test
    fun `stream fallback decodes valid stream and rejects empty or oversized undecodable stream`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val streamOnlyFs = object : ForwardingFileSystem(FileSystem.SYSTEM) {}

        // Valid stream without local file (non-SYSTEM FileSystem forces stream fallback path)
        val bmp = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888)
        val validBytes = ByteArrayOutputStream().apply {
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
        }.toByteArray()
        bmp.recycle()

        val validDecoder = RawImageDecoder(
            result = SourceFetchResult(
                source = ImageSource(source = Buffer().write(validBytes), fileSystem = streamOnlyFs),
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            ),
            options = Options(context = context, size = Size(256, 256)),
        )
        assertNotNull(validDecoder.decode())

        // Empty stream returns null cleanly
        val emptyDecoder = RawImageDecoder(
            result = SourceFetchResult(
                source = ImageSource(source = Buffer(), fileSystem = streamOnlyFs),
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            ),
            options = Options(context = context, size = Size(256, 256)),
        )
        assertNull(emptyDecoder.decode())

        // Oversized (>16MB) undecodable stream bails out without OOM
        val hugeZeroBuffer = Buffer().apply {
            val chunk = ByteArray(1024 * 1024)
            repeat(17) { write(chunk) }
        }
        val oversizedDecoder = RawImageDecoder(
            result = SourceFetchResult(
                source = ImageSource(source = hugeZeroBuffer, fileSystem = streamOnlyFs),
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            ),
            options = Options(context = context, size = Size(256, 256)),
        )
        assertNull(oversizedDecoder.decode())
    }

    @Test
    fun `stream fallback survives a dimensions-only truncated stream`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val streamOnlyFs = object : ForwardingFileSystem(FileSystem.SYSTEM) {}

        val bmp = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888)
        val validBytes = ByteArrayOutputStream().apply {
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
        }.toByteArray()
        bmp.recycle()

        // Walk JPEG segments to the end of SOF0: bounds decoding can read the
        // dimensions from there, but no entropy data follows.
        var sofEnd = -1
        var cursor = 2
        while (cursor + 3 < validBytes.size && sofEnd < 0) {
            if (validBytes[cursor] != 0xFF.toByte()) {
                cursor++
                continue
            }
            val marker = validBytes[cursor + 1].toInt() and 0xFF
            val segmentLength = ((validBytes[cursor + 2].toInt() and 0xFF) shl 8) or
                (validBytes[cursor + 3].toInt() and 0xFF)
            if (marker == 0xC0) {
                sofEnd = cursor + 2 + segmentLength
            } else if (marker == 0xD8 || marker == 0xD9 || marker == 0x01 || marker in 0xD0..0xD7) {
                cursor += 2
            } else {
                cursor += 2 + segmentLength
            }
        }
        assertTrue(sofEnd > 0)
        val truncated = validBytes.copyOf(sofEnd)

        val decoder = RawImageDecoder(
            result = SourceFetchResult(
                source = ImageSource(source = Buffer().write(truncated), fileSystem = streamOnlyFs),
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            ),
            options = Options(context = context, size = Size(256, 256)),
        )
        // Regression: the previous implementation consumed the source through
        // inputStream() (closing it) and then read the bounded fallback from
        // the closed source, throwing IllegalStateException. Decoding may
        // return null or a partial bitmap, but it must complete cleanly.
        val decoded = decoder.decode()
        assertTrue(decoded == null || decoded.isSampled)
    }

    @Test
    fun `decode always closes image source on success and on null return`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val streamOnlyFs = object : ForwardingFileSystem(FileSystem.SYSTEM) {}

        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val validBytes = ByteArrayOutputStream().apply {
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
        }.toByteArray()
        bmp.recycle()

        val validSource = ImageSource(source = Buffer().write(validBytes), fileSystem = streamOnlyFs)
        val validResult = RawImageDecoder(
            result = SourceFetchResult(
                source = validSource,
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            ),
            options = Options(context = context, size = Size(128, 128)),
        ).decode()
        assertNotNull(validResult)
        val validClosed = runCatching { validSource.source() }.exceptionOrNull() is IllegalStateException
        assertTrue("ImageSource must be closed after successful decode", validClosed)

        val emptySource = ImageSource(source = Buffer(), fileSystem = streamOnlyFs)
        val emptyResult = RawImageDecoder(
            result = SourceFetchResult(
                source = emptySource,
                mimeType = "image/x-adobe-dng",
                dataSource = DataSource.DISK,
            ),
            options = Options(context = context, size = Size(128, 128)),
        ).decode()
        assertNull(emptyResult)
        val emptyClosed = runCatching { emptySource.source() }.exceptionOrNull() is IllegalStateException
        assertTrue("ImageSource must be closed after null decode", emptyClosed)
    }

    @Test
    fun `factory matches proprietary raw mime types without local file path`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val streamOnlyFs = object : ForwardingFileSystem(FileSystem.SYSTEM) {}
        val options = Options(context = context, size = Size(256, 256))
        val loader = ImageLoader(context)
        val factory = RawImageDecoder.Factory()

        val rawMimeTypes = listOf(
            "image/x-canon-cr3",
            "image/x-olympus-orf",
            "image/x-fuji-raf",
            "image/x-panasonic-rw2",
            "image/x-pentax-pef",
        )
        for (mime in rawMimeTypes) {
            val result = SourceFetchResult(
                source = ImageSource(source = Buffer(), fileSystem = streamOnlyFs),
                mimeType = mime,
                dataSource = DataSource.DISK,
            )
            assertNotNull("Expected RawImageDecoder for mime=$mime", factory.create(result, options, loader))
        }

        val jpegResult = SourceFetchResult(
            source = ImageSource(source = Buffer(), fileSystem = streamOnlyFs),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK,
        )
        assertNull(factory.create(jpegResult, options, loader))
    }

    @Test
    fun `calculateSample downsamples wide panoramic RAW by long edge to prevent OOM`() {
        val sample = RawImageDecoder.calculateSample(
            srcW = 16000,
            srcH = 3000,
            reqW = 2048,
            reqH = 2048,
        )
        assertEquals(8, sample)
        assertTrue(16000 / sample <= 2048)
        assertTrue(3000 / sample <= 2048)

        val tallSample = RawImageDecoder.calculateSample(
            srcW = 3000,
            srcH = 16000,
            reqW = 2048,
            reqH = 2048,
        )
        assertEquals(8, tallSample)

        assertEquals(1, RawImageDecoder.calculateSample(1024, 768, 2048, 2048))
        assertEquals(1, RawImageDecoder.calculateSample(0, 0, 2048, 2048))
    }
}
