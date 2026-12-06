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
}
