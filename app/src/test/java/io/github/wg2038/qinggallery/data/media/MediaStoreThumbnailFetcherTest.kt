package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.os.CancellationSignal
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
class MediaStoreThumbnailFetcherTest {

    @Test
    fun `finishDecodedBitmapOrRecycle recycles bitmap when signal is canceled`() {
        val activeSignal = CancellationSignal()
        val kept = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        assertNotNull(finishDecodedBitmapOrRecycle(kept, activeSignal))
        assertFalse(kept.isRecycled)
        kept.recycle()

        val canceledSignal = CancellationSignal().apply { cancel() }
        val discarded = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        assertNull(finishDecodedBitmapOrRecycle(discarded, canceledSignal))
        assertTrue(discarded.isRecycled)
        assertNull(finishDecodedBitmapOrRecycle(null, canceledSignal))
    }

    @Test
    fun `resolveVideoFirstFrame recycles scaled or full-size raw frames if canceled mid-decode`() {
        // 1. Canceled while scaled decode finishes -> scaled frame is recycled, returns null.
        val signalDuringScaled = CancellationSignal()
        val scaledFrame = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val res1 = resolveVideoFirstFrame(
            dim = 320,
            signal = signalDuringScaled,
            decodeScaled = {
                signalDuringScaled.cancel()
                scaledFrame
            },
            decodeRaw = { error("should not fall back to raw") },
        )
        assertNull(res1)
        assertTrue(scaledFrame.isRecycled)

        // 2. Canceled while unscaled raw 4K-like frame finishes -> raw frame is recycled, returns null.
        val signalDuringRaw = CancellationSignal()
        val rawLargeFrame = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val res2 = resolveVideoFirstFrame(
            dim = 320,
            signal = signalDuringRaw,
            decodeScaled = { null },
            decodeRaw = {
                signalDuringRaw.cancel()
                rawLargeFrame
            },
        )
        assertNull(res2)
        assertTrue(rawLargeFrame.isRecycled)

        // 3. Active decode scales down oversized raw frame and recycles raw source.
        val activeSignal = CancellationSignal()
        val rawSource = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888)
        val res3 = resolveVideoFirstFrame(
            dim = 320,
            signal = activeSignal,
            decodeScaled = { null },
            decodeRaw = { rawSource },
        )
        assertNotNull(res3)
        assertTrue(rawSource.isRecycled)
        assertFalse(res3!!.isRecycled)
        assertEquals(320, res3.width)
        assertEquals(160, res3.height)
        res3.recycle()
    }
}
