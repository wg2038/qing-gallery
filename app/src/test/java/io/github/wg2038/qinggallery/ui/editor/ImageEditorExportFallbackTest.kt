package io.github.wg2038.qinggallery.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ImageEditorExportFallbackTest {

    @Test
    fun `exportEditedBitmapWithOomFallback steps down 8192 to 4096 to 2048 on OOM`() {
        val attemptedEdges = mutableListOf<Int>()
        val loadedBitmaps = mutableListOf<Bitmap>()
        val expectedUri = Uri.parse("content://media/external/images/media/99")

        val result = exportEditedBitmapWithOomFallback(
            loadSource = { maxEdge ->
                attemptedEdges += maxEdge
                if (maxEdge == 8192) throw OutOfMemoryError("8K decode OOM")
                Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { loadedBitmaps += it }
            },
            renderAndSave = {
                if (attemptedEdges.last() == 4096) throw OutOfMemoryError("4K render OOM")
                expectedUri
            },
        )

        assertEquals(listOf(8192, 4096, 2048), attemptedEdges)
        assertEquals(expectedUri, result)
        assertTrue(loadedBitmaps.all { it.isRecycled })
    }

    @Test
    fun `exportEditedBitmapWithOomFallback returns null when every edge budget OOMs`() {
        val attemptedEdges = mutableListOf<Int>()

        val result = exportEditedBitmapWithOomFallback(
            loadSource = { maxEdge ->
                attemptedEdges += maxEdge
                throw OutOfMemoryError("OOM at $maxEdge")
            },
            renderAndSave = { Uri.parse("content://unused") },
        )

        assertEquals(IMAGE_EXPORT_EDGE_STEPS.toList(), attemptedEdges)
        assertNull(result)
    }

    @Test
    fun `exportEditedBitmapWithOomFallback keeps stepping down when a load or save returns null`() {
        val attemptedEdges = mutableListOf<Int>()
        val loadedBitmaps = mutableListOf<Bitmap>()
        var saveAttempts = 0
        val expectedUri = Uri.parse("content://media/external/images/media/100")

        val result = exportEditedBitmapWithOomFallback(
            loadSource = { maxEdge ->
                attemptedEdges += maxEdge
                if (maxEdge == 8192) {
                    null
                } else {
                    Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { loadedBitmaps += it }
                }
            },
            renderAndSave = {
                saveAttempts++
                if (saveAttempts == 1) null else expectedUri
            },
        )

        assertEquals(listOf(8192, 4096, 2048), attemptedEdges)
        assertEquals(expectedUri, result)
        assertEquals(2, saveAttempts)
        assertTrue(loadedBitmaps.all { it.isRecycled })
    }

    @Test
    fun `exportEditedBitmapWithOomFallback propagates CancellationException without retrying`() {
        val attemptedEdges = mutableListOf<Int>()
        lateinit var firstBitmap: Bitmap

        assertThrows(CancellationException::class.java) {
            exportEditedBitmapWithOomFallback(
                loadSource = { maxEdge ->
                    attemptedEdges += maxEdge
                    Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { firstBitmap = it }
                },
                renderAndSave = { throw CancellationException("cancelled") },
            )
        }

        assertEquals(listOf(8192), attemptedEdges)
        assertTrue(firstBitmap.isRecycled)
    }
}
