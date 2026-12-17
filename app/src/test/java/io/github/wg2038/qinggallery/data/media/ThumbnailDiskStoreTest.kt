package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import java.io.File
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailDiskStoreTest {

    private val fakeWebp = "RIFF\u0010\u0000\u0000\u0000WEBPfake-bytes".toByteArray()

    private fun newDir(): File {
        val context: Application = ApplicationProvider.getApplicationContext()
        return File(context.cacheDir, "thumb-store-${System.nanoTime()}").apply { mkdirs() }
    }

    private fun fakeEncoder(): (Bitmap, java.io.OutputStream) -> Boolean = { _, out ->
        out.write(fakeWebp)
        true
    }

    private fun sampleBitmap(color: Int = Color.RED): Bitmap =
        Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test
    fun `write and read round trip lossless webp bytes`() {
        val store = ThumbnailDiskStore(
            directory = newDir(),
            maxSizeBytes = 4L * 1024L * 1024L,
            encodeBitmap = fakeEncoder(),
        )
        val key = "thumb_key_1"
        val bitmap = sampleBitmap(Color.rgb(12, 34, 56))
        assertTrue(store.write(key, bitmap))
        bitmap.recycle()

        assertTrue(store.contains(key))
        val bytes = store.read(key)
        assertNotNull(bytes)
        assertTrue(bytes!!.contentEquals(fakeWebp))
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
        assertNull(store.read("missing_key"))
    }

    @Test
    fun `over budget writes evict oldest entries but keep newest`() {
        var now = 1_000L
        val store = ThumbnailDiskStore(
            directory = newDir(),
            maxSizeBytes = 1L,
            clockMillis = { now },
            encodeBitmap = fakeEncoder(),
        )
        val first = sampleBitmap(Color.RED)
        assertTrue(store.write("first", first))
        first.recycle()
        now = 2_000L
        val second = sampleBitmap(Color.BLUE)
        assertTrue(store.write("second", second))
        second.recycle()

        assertFalse(store.contains("first"))
        assertTrue(store.contains("second"))
        assertEquals(1, store.cachedFileCount())
        assertNotNull(store.read("second"))
    }

    @Test
    fun `thumbnail file names sanitize unsafe characters`() {
        val name = ThumbnailDiskStore.thumbnailFileName("a/b:c d.webp")
        assertEquals("a_b_c_d.webp.webp", name)
        assertFalse(name.contains('/'))
        assertFalse(name.contains(':'))
        assertFalse(name.contains(' '))
    }
}
