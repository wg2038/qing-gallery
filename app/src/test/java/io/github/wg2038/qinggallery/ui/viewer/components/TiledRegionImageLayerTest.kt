package io.github.wg2038.qinggallery.ui.viewer.components

import android.app.Application
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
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
class TiledRegionImageLayerTest {

    @Test
    fun `orientAndPrepareTileBitmap rotates, recycles source bitmap, and returns prepared bitmap when active`() {
        val raw = Bitmap.createBitmap(16, 8, Bitmap.Config.ARGB_8888)
        val result = orientAndPrepareTileBitmap(
            rawBmp = raw,
            rotationDegrees = 90,
            isFlipped = false,
            isCoroutineActive = { true },
        )
        assertNotNull(result)
        assertTrue(raw.isRecycled)
        assertFalse(result!!.isRecycled)
        assertEquals(8, result.width)
        assertEquals(16, result.height)
        result.recycle()
    }

    @Test
    fun `orientAndPrepareTileBitmap recycles bitmaps and returns null on OOM or runtime failure`() {
        val raw = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val oomResult = orientAndPrepareTileBitmap(
            rawBmp = raw,
            rotationDegrees = 90,
            isFlipped = false,
            isCoroutineActive = { true },
            transformBitmap = { _, _ -> throw OutOfMemoryError("tile too large") },
        )
        assertNull(oomResult)
        assertTrue("rawBmp must be recycled when createBitmap throws OOM", raw.isRecycled)

        val rawForPrepareFail = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        var createdOriented: Bitmap? = null
        val prepareFailResult = orientAndPrepareTileBitmap(
            rawBmp = rawForPrepareFail,
            rotationDegrees = 90,
            isFlipped = false,
            isCoroutineActive = { true },
            transformBitmap = { src, matrix ->
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true).also {
                    createdOriented = it
                }
            },
            prepareToDraw = { throw IllegalArgumentException("upload failed") },
        )
        assertNull(prepareFailResult)
        assertTrue(rawForPrepareFail.isRecycled)
        assertTrue("orientedBmp must be recycled when prepareToDraw throws", createdOriented!!.isRecycled)
    }

    @Test
    fun `orientAndPrepareTileBitmap recycles bitmaps on cancellation and rethrows CancellationException`() {
        val raw = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        var createdOriented: Bitmap? = null
        val cancelledResult = orientAndPrepareTileBitmap(
            rawBmp = raw,
            rotationDegrees = 180,
            isFlipped = false,
            isCoroutineActive = { false },
            transformBitmap = { src, matrix ->
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true).also {
                    createdOriented = it
                }
            },
        )
        assertNull(cancelledResult)
        assertTrue(raw.isRecycled)
        assertTrue("orientedBmp must be recycled when coroutine cancelled before return", createdOriented!!.isRecycled)

        val rawForThrow = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        var thrown: CancellationException? = null
        try {
            orientAndPrepareTileBitmap(
                rawBmp = rawForThrow,
                rotationDegrees = 90,
                isFlipped = false,
                isCoroutineActive = { true },
                transformBitmap = { _, _ -> throw CancellationException("cancelled") },
            )
        } catch (ce: CancellationException) {
            thrown = ce
        }
        assertNotNull(thrown)
        assertTrue("rawBmp must be recycled before rethrowing CancellationException", rawForThrow.isRecycled)
    }
}
