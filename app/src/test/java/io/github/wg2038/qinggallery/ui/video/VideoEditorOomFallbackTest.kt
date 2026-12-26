package io.github.wg2038.qinggallery.ui.video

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
class VideoEditorOomFallbackTest {

    @Test
    fun `extractStillFrameWithOomFallback steps down from 4096 to 2048 on decode OOM`() {
        val attemptedEdges = mutableListOf<Int>()
        val expectedUri = Uri.parse("content://media/external/images/media/42")

        val result = extractStillFrameWithOomFallback(
            decodeAtMaxEdge = { maxEdge ->
                attemptedEdges += maxEdge
                if (maxEdge == 4096) throw OutOfMemoryError("8K frame decode OOM")
                Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            },
            processAndSave = { expectedUri },
        )

        assertEquals(listOf(4096, 2048), attemptedEdges)
        assertEquals(expectedUri, result)
    }

    @Test
    fun `extractStillFrameWithOomFallback recycles decoded bitmap when processing throws OOM`() {
        val decodedBitmaps = mutableListOf<Bitmap>()
        val expectedUri = Uri.parse("content://media/external/images/media/43")

        val result = extractStillFrameWithOomFallback(
            decodeAtMaxEdge = {
                Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { decodedBitmaps += it }
            },
            processAndSave = { bmp ->
                if (decodedBitmaps.size == 1) throw OutOfMemoryError("filter pass OOM")
                expectedUri
            },
        )

        assertEquals(2, decodedBitmaps.size)
        assertTrue(decodedBitmaps[0].isRecycled)
        assertTrue(decodedBitmaps[1].isRecycled)
        assertEquals(expectedUri, result)
    }

    @Test
    fun `extractStillFrameWithOomFallback returns null when all edge steps exhaust with OOM`() {
        val attemptedEdges = mutableListOf<Int>()

        val result = extractStillFrameWithOomFallback(
            decodeAtMaxEdge = { maxEdge ->
                attemptedEdges += maxEdge
                throw OutOfMemoryError("still OOM at $maxEdge")
            },
            processAndSave = { Uri.parse("content://unused") },
        )

        assertEquals(VIDEO_FRAME_EXTRACT_EDGE_STEPS.toList(), attemptedEdges)
        assertNull(result)
    }

    @Test
    fun `extractStillFrameWithOomFallback keeps stepping down when decode or save returns null`() {
        val attemptedEdges = mutableListOf<Int>()
        val decodedBitmaps = mutableListOf<Bitmap>()
        var saveAttempts = 0
        val expectedUri = Uri.parse("content://media/external/images/media/44")

        val result = extractStillFrameWithOomFallback(
            edgeSteps = intArrayOf(4096, 2048, 1024),
            decodeAtMaxEdge = { maxEdge ->
                attemptedEdges += maxEdge
                if (maxEdge == 4096) {
                    null
                } else {
                    Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { decodedBitmaps += it }
                }
            },
            processAndSave = {
                saveAttempts++
                if (saveAttempts == 1) null else expectedUri
            },
        )

        assertEquals(listOf(4096, 2048, 1024), attemptedEdges)
        assertEquals(expectedUri, result)
        assertEquals(2, saveAttempts)
        assertTrue(decodedBitmaps.all { it.isRecycled })
    }

    @Test
    fun `extractStillFrameWithOomFallback propagates CancellationException and recycles decoded bitmap`() {
        val attemptedEdges = mutableListOf<Int>()
        lateinit var firstBitmap: Bitmap

        assertThrows(CancellationException::class.java) {
            extractStillFrameWithOomFallback(
                decodeAtMaxEdge = { maxEdge ->
                    attemptedEdges += maxEdge
                    Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { firstBitmap = it }
                },
                processAndSave = { throw CancellationException("video switched") },
            )
        }

        assertEquals(listOf(4096), attemptedEdges)
        assertTrue(firstBitmap.isRecycled)
    }
}
