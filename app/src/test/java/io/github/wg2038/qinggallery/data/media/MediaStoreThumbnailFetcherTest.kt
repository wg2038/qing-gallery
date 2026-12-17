package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.CancellationSignal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

        // 3. Active decode scales down oversized raw frame to target short edge and recycles raw source.
        val activeSignal = CancellationSignal()
        val rawSource = Bitmap.createBitmap(1280, 640, Bitmap.Config.ARGB_8888)
        val res3 = resolveVideoFirstFrame(
            dim = 320,
            signal = activeSignal,
            decodeScaled = { null },
            decodeRaw = { rawSource },
        )
        assertNotNull(res3)
        assertTrue(rawSource.isRecycled)
        assertFalse(res3!!.isRecycled)
        assertEquals(640, res3.width)
        assertEquals(320, res3.height)
        res3.recycle()

        // 4. Video scaled decode box preserves short edge for tall 20:9 screen recordings.
        assertEquals(978, resolveVideoScaledDecodeBox(dim = 440, srcWidth = 1080, srcHeight = 2400))
        assertEquals(440, resolveVideoScaledDecodeBox(dim = 440, srcWidth = 1080, srcHeight = 1080))
    }

    @Test
    fun `resolvePrimaryImageDecodePlan prefers power-of-two DCT sampleSize and aligns short edge on fallback`() {
        assertEquals(
            PrimaryImageDecodePlan.SampleSize(8),
            resolvePrimaryImageDecodePlan(srcWidth = 3000, srcHeight = 4000, dim = 320),
        )
        assertEquals(
            PrimaryImageDecodePlan.SampleSize(4),
            resolvePrimaryImageDecodePlan(srcWidth = 1440, srcHeight = 1920, dim = 320),
        )
        // Ultra-high-res where maxEdge / 8 > dim * 2 aligns the short edge to `dim`.
        assertEquals(
            PrimaryImageDecodePlan.TargetSize(width = 427, height = 320),
            resolvePrimaryImageDecodePlan(srcWidth = 8000, srcHeight = 6000, dim = 320),
        )
        // 20:9 phone screenshots preserve full aspect ratio with full short-edge pixels.
        assertEquals(
            PrimaryImageDecodePlan.TargetSize(width = 440, height = 978),
            resolvePrimaryImageDecodePlan(srcWidth = 1080, srcHeight = 2400, dim = 440),
        )
        // 16:9 widescreen images keep short edge at `dim`.
        assertEquals(
            PrimaryImageDecodePlan.TargetSize(width = 782, height = 440),
            resolvePrimaryImageDecodePlan(srcWidth = 1920, srcHeight = 1080, dim = 440),
        )
        // Small images avoid scaling overhead.
        assertEquals(
            PrimaryImageDecodePlan.Original,
            resolvePrimaryImageDecodePlan(srcWidth = 240, srcHeight = 180, dim = 320),
        )
        // Extreme aspect images keep centered square crop.
        assertEquals(
            PrimaryImageDecodePlan.TargetSize(
                width = 320,
                height = 1778,
                crop = Rect(0, 729, 320, 1049),
            ),
            resolvePrimaryImageDecodePlan(srcWidth = 1080, srcHeight = 6000, dim = 320),
        )
    }

    @Test
    fun `resolveThumbnailCompressSpec always picks high quality lossy WebP`() {
        assertEquals(82, THUMBNAIL_WEBP_LOSSY_QUALITY)
        val opaque565 = Bitmap.createBitmap(16, 16, Bitmap.Config.RGB_565)
        assertEquals(
            Bitmap.CompressFormat.WEBP_LOSSY to THUMBNAIL_WEBP_LOSSY_QUALITY,
            resolveThumbnailCompressSpec(opaque565),
        )
        opaque565.recycle()

        val transparentArgb = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            setHasAlpha(true)
        }
        assertEquals(
            Bitmap.CompressFormat.WEBP_LOSSY to THUMBNAIL_WEBP_LOSSY_QUALITY,
            resolveThumbnailCompressSpec(transparentArgb),
        )
        transparentArgb.recycle()
    }

    @Test
    fun `resolveScaledThumbnailDecodeSize downsamples masters without upscaling small sources`() {
        assertEquals(280 to 622, resolveScaledThumbnailDecodeSize(440, 978, 280))
        assertEquals(280 to 280, resolveScaledThumbnailDecodeSize(440, 440, 280))
        assertEquals(240 to 240, resolveScaledThumbnailDecodeSize(440, 440, 240))
        assertEquals(440 to 978, resolveScaledThumbnailDecodeSize(440, 978, 440))
        assertEquals(240 to 180, resolveScaledThumbnailDecodeSize(240, 180, 280))
        assertEquals(1 to 1, resolveScaledThumbnailDecodeSize(0, 0, 280))
    }
    @Test
    fun `in-flight registry keeps a promoted visible waiter alive when background releases`() {
        val registry = MediaStoreThumbnailFetcher.InFlightRequestRegistry()
        val key = "content://media/race:1:440"

        val background = registry.acquire(key, ThumbnailRequestPriority.BACKGROUND)
        assertTrue(background.created)
        val visible = registry.acquire(key, ThumbnailRequestPriority.VISIBLE)
        assertFalse(visible.created)
        assertSame(background.entry, visible.entry)
        assertEquals(ThumbnailRequestPriority.VISIBLE, visible.entry.currentPriority())
        assertEquals(2, visible.entry.waiters.get())

        assertFalse(registry.release(key, background.entry))
        assertEquals(1, registry.size())
        assertEquals(1, visible.entry.waiters.get())

        assertTrue(registry.release(key, visible.entry))
        assertEquals(0, registry.size())
    }

    @Test
    fun `concurrent same-key acquisition never returns a cancelled entry to visible requests`() {
        val registry = MediaStoreThumbnailFetcher.InFlightRequestRegistry()
        val key = "content://media/race:2:440"
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val failures = ConcurrentLinkedQueue<Throwable>()
        val cancelledEntries = ConcurrentHashMap.newKeySet<MediaStoreThumbnailFetcher.InFlightRequest>()
        val tasks = ArrayList<Future<*>>()
        try {
            repeat(4) {
                tasks += pool.submit {
                    try {
                        start.await()
                        repeat(200) {
                            val acquisition = registry.acquire(key, ThumbnailRequestPriority.BACKGROUND)
                            if (registry.release(key, acquisition.entry)) {
                                cancelledEntries += acquisition.entry
                            }
                        }
                    } catch (t: Throwable) {
                        failures += t
                    }
                }
                tasks += pool.submit {
                    try {
                        start.await()
                        repeat(200) {
                            val acquisition = registry.acquire(key, ThumbnailRequestPriority.VISIBLE)
                            if (acquisition.entry in cancelledEntries) {
                                error("visible request joined a cancelled in-flight entry")
                            }
                            assertEquals(
                                ThumbnailRequestPriority.VISIBLE,
                                acquisition.entry.currentPriority(),
                            )
                            Thread.yield()
                            if (registry.release(key, acquisition.entry)) {
                                cancelledEntries += acquisition.entry
                            }
                        }
                    } catch (t: Throwable) {
                        failures += t
                    }
                }
            }
            start.countDown()
            tasks.forEach { task -> task.get(20, TimeUnit.SECONDS) }
            assertTrue("race failures: $failures", failures.isEmpty())
            assertEquals(0, registry.size())
        } finally {
            pool.shutdownNow()
        }
    }

}
