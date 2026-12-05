package io.github.wg2038.qinggallery.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollThrottleMathTest {

    @Test
    fun `controller debounces only during active fling or fast scrubber drag and resets cleanly`() {
        val controller = ScrollThrottleController()
        assertEquals(0L, controller.currentDelayMillis())

        // Gentle manual drag without fling: zero delay
        controller.updateScrollActive(true)
        assertEquals(0L, controller.currentDelayMillis())

        // Pre-fling velocity above threshold activates 85ms throttle while scrolling
        controller.onPreFling(-2400f)
        assertEquals(ScrollThrottleMath.FLING_DELAY_MILLIS, controller.currentDelayMillis())

        // Stopping scroll clears flinging automatically
        controller.updateScrollActive(false)
        assertEquals(0L, controller.currentDelayMillis())

        // Fast scroller dragging throttles uncached tiles cleanly
        controller.updateFastScrubbing(true)
        assertEquals(ScrollThrottleMath.FLING_DELAY_MILLIS, controller.currentDelayMillis())

        controller.updateFastScrubbing(false)
        assertEquals(0L, controller.currentDelayMillis())
    }
}
