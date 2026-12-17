package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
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
    fun `write and read round trip webp bytes`() {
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
        val viaFile = store.readFile(key) { file -> file.readBytes() }
        assertNotNull(viaFile)
        assertTrue(viaFile!!.contentEquals(fakeWebp))
        assertNull(store.read("missing_key"))
        assertNull(store.readFile("missing_key") { it.readBytes() })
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
    @Test
    fun `concurrent read readFile and write calls are thread safe`() {
        val store = ThumbnailDiskStore(
            directory = newDir(),
            maxSizeBytes = 8L * 1024L * 1024L,
            encodeBitmap = fakeEncoder(),
        )
        val bitmap = sampleBitmap(Color.GREEN)
        val keys = (0 until 12).map { "concurrent_$it" }
        keys.forEach { key -> assertTrue(store.write(key, bitmap)) }

        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val tasks = ArrayList<Future<*>>()
        try {
            repeat(4) {
                keys.forEach { key ->
                    tasks += pool.submit {
                        try {
                            start.await()
                            assertTrue(store.write(key, bitmap))
                            val bytes = store.read(key)
                            assertNotNull(bytes)
                            assertTrue(bytes!!.contentEquals(fakeWebp))
                            val size = store.readFile(key) { file -> file.length() }
                            assertEquals(fakeWebp.size.toLong(), size)
                        } catch (t: Throwable) {
                            failures += t
                        }
                    }
                    tasks += pool.submit {
                        try {
                            start.await()
                            repeat(4) {
                                val bytes = store.read(key)
                                if (bytes != null) {
                                    assertTrue(bytes.contentEquals(fakeWebp))
                                }
                                val fromFile = store.readFile(key) { file ->
                                    file.readBytes().takeIf { it.isNotEmpty() }
                                }
                                if (fromFile != null) {
                                    assertTrue(fromFile.contentEquals(fakeWebp))
                                }
                            }
                        } catch (t: Throwable) {
                            failures += t
                        }
                    }
                }
            }
            start.countDown()
            tasks.forEach { task -> task.get(20, TimeUnit.SECONDS) }
            assertTrue("concurrent access failed: $failures", failures.isEmpty())
        } finally {
            pool.shutdownNow()
            bitmap.recycle()
        }
    }

    @Test
    fun `repeated reads within ten minutes do not refresh lastModified`() {
        var now = 9_000_000_000L
        val store = ThumbnailDiskStore(
            directory = newDir(),
            maxSizeBytes = 4L * 1024L * 1024L,
            clockMillis = { now },
            encodeBitmap = fakeEncoder(),
        )
        val bitmap = sampleBitmap(Color.CYAN)
        assertTrue(store.write("touch_key", bitmap))
        bitmap.recycle()

        val file = store.fileForKey("touch_key")
        val writtenAt = 2_000_000_000L
        assertTrue(file.setLastModified(writtenAt))

        now = writtenAt + 5L * 60L * 1000L
        assertNotNull(store.read("touch_key"))
        assertNotNull(store.readFile("touch_key") { it.length() })
        assertEquals(writtenAt, file.lastModified())

        now = writtenAt + 9L * 60L * 1000L + 59_000L
        assertNotNull(store.read("touch_key"))
        assertEquals(writtenAt, file.lastModified())

        now = writtenAt + 10L * 60L * 1000L + 1_000L
        assertNotNull(store.read("touch_key"))
        assertEquals(now, file.lastModified())
    }

}
