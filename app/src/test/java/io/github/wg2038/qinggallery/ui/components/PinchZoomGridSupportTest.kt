package io.github.wg2038.qinggallery.ui.components

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinchZoomGridSupportTest {

    private class AdvancingFrameClock : MonotonicFrameClock {
        private var timeNanos = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(16L)
            timeNanos += 16_000_000L
            return onFrame(timeNanos)
        }
    }

    @Test
    fun `live updates clamp scale and shrink fraction synchronously`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext))
        state.begin(pivotX = 0.05f, pivotY = 0.95f)
        assertEquals(0.2f, state.pivotX, 0.0001f)
        assertEquals(0.85f, state.pivotY, 0.0001f)

        state.update(visualScale = 1.12f, shrinkFraction = 0f)
        assertEquals(1.12f, state.scale, 0.0001f)
        assertTrue(state.hasVisualOffset())

        state.update(visualScale = 0.92f, shrinkFraction = 0.8f)
        assertEquals(0.92f, state.scale, 0.0001f)
        assertEquals(0.8f, state.shrinkFraction, 0.0001f)
    }

    @Test
    fun `commit transition settles from subtle opposite scale and alpha back to 1f`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        state.begin(0.5f, 0.5f)
        state.animateCommitTransition(fromColumns = 4, nextColumns = 3)
        assertTrue(state.isSettling)

        advanceTimeBy(48L)
        assertTrue(state.scale in 0.94f..1.02f)
        assertTrue(state.alpha in 0.78f..1f)

        advanceUntilIdle()
        assertEquals(1f, state.scale, 0.001f)
        assertEquals(1f, state.alpha, 0.001f)
        assertEquals(0f, state.shrinkFraction, 0.001f)
        assertFalse(state.isSettling)
    }

    @Test
    fun `cancel smoothly springs scale and shrink fraction back to rest`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        state.begin(0.5f, 0.5f)
        state.update(visualScale = 0.92f, shrinkFraction = 0.75f)

        state.animateCancelBack()
        assertTrue(state.isSettling)

        advanceUntilIdle()
        assertEquals(1f, state.scale, 0.001f)
        assertEquals(0f, state.shrinkFraction, 0.001f)
        assertFalse(state.isSettling)
    }
}
