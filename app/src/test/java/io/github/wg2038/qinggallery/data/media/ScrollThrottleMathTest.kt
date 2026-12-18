package io.github.wg2038.qinggallery.data.media

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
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

    @Test
    fun `cancelling bindScrollStateToThrottle during fling resets global throttle delay to zero`() = runTest {
        val controller = ScrollThrottleController()
        val scrollInProgress = mutableStateOf(true)
        val collectJob = launch {
            bindScrollStateToThrottle(
                isScrollInProgress = { scrollInProgress.value },
                controller = controller,
            )
        }
        Snapshot.sendApplyNotifications()
        runCurrent()

        controller.onPreFling(-2400f)
        assertEquals(ScrollThrottleMath.FLING_DELAY_MILLIS, controller.currentDelayMillis())

        // Leaving composition cancels the LaunchedEffect collector while still scrolling/flinging.
        collectJob.cancel()
        runCurrent()

        assertEquals(0L, controller.currentDelayMillis())
    }

    @Test
    fun `cancelling bindScrollStateToThrottle releases fast scrubbing token without clobbering other scopes`() = runTest {
        val controller = ScrollThrottleController()
        val scopeA = Any()
        val scopeB = Any()
        val scrollA = mutableStateOf(true)
        val collectJobA = launch {
            bindScrollStateToThrottle(
                isScrollInProgress = { scrollA.value },
                controller = controller,
                token = scopeA,
            )
        }
        Snapshot.sendApplyNotifications()
        runCurrent()

        controller.updateFastScrubbing(true, token = scopeA)
        assertEquals(ScrollThrottleMath.FLING_DELAY_MILLIS, controller.currentDelayMillis())
        assertEquals(true, controller.isScrolling())

        // Disposing scopeA must reset fast scrubbing even if no explicit false callback ran.
        collectJobA.cancel()
        runCurrent()
        assertEquals(0L, controller.currentDelayMillis())
        assertEquals(false, controller.isScrolling())

        // Concurrent scopes remain isolated: releasing scopeA must not clear scopeB.
        controller.updateFastScrubbing(true, token = scopeA)
        controller.updateFastScrubbing(true, token = scopeB)
        controller.releaseScope(scopeA)
        assertEquals(ScrollThrottleMath.FLING_DELAY_MILLIS, controller.currentDelayMillis())
        assertEquals(true, controller.isScrolling())
        controller.releaseScope(scopeB)
        assertEquals(0L, controller.currentDelayMillis())
        assertEquals(false, controller.isScrolling())
    }
}
