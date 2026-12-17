package io.github.wg2038.qinggallery.ui.components

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinchZoomGridSupportTest {

    private class AdvancingFrameClock : MonotonicFrameClock {
        private var frameTimeNanos = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16L)
            frameTimeNanos += 16_000_000L
            return onFrame(frameTimeNanos)
        }
    }

    @Test
    fun `reverse transition start scale compensates the new column width`() {
        val toMoreColumns = resolveGridPinchTransitionStartScale(
            scale = 0.85f,
            previousColumns = 3,
            nextColumns = 4,
        )
        assertEquals(0.85f * 4f / 3f, toMoreColumns, 0.0001f)
        assertTrue(toMoreColumns > 0.85f)

        val toFewerColumns = resolveGridPinchTransitionStartScale(
            scale = 1.15f,
            previousColumns = 4,
            nextColumns = 3,
        )
        assertEquals(1.15f * 3f / 4f, toFewerColumns, 0.0001f)
        assertTrue(toFewerColumns < 1.15f)

        assertEquals(
            1.03f,
            resolveGridPinchTransitionStartScale(1f, previousColumns = 3, nextColumns = 4),
            0.0001f,
        )
        assertEquals(
            0.97f,
            resolveGridPinchTransitionStartScale(1f, previousColumns = 4, nextColumns = 3),
            0.0001f,
        )
    }

    @Test
    fun `transition starts compensated preview with brief content fade and settles at rest`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        state.snapPreview(visualScale = 0.85f, pivotOrigin = TransformOrigin.Center)
        assertEquals(0.85f, state.scale, 0.0001f)

        state.animateTransition(previousColumns = 3, nextColumns = 4)
        val expectedStart = resolveGridPinchTransitionStartScale(0.85f, 3, 4)
        assertEquals(expectedStart, state.scale, 0.0001f)
        assertEquals(0.92f, state.contentAlpha, 0.0001f)
        assertTrue(state.isSettling)

        advanceUntilIdle()
        assertEquals(1f, state.scale, 0.0001f)
        assertEquals(1f, state.contentAlpha, 0.0001f)
        assertFalse(state.isSettling)
    }

    @Test
    fun `pinch end clamps inherited velocity and springs preview back to rest`() = runTest {
        assertEquals(4f, clampGridPinchSettleVelocity(12f), 0.0001f)
        assertEquals(-4f, clampGridPinchSettleVelocity(-12f), 0.0001f)
        assertEquals(1.5f, clampGridPinchSettleVelocity(1.5f), 0.0001f)

        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        state.snapPreview(visualScale = 0.94f, pivotOrigin = TransformOrigin.Center)
        state.settleOnPinchEnd(initialVelocity = -12f)
        assertTrue(state.isSettling)

        advanceUntilIdle()
        assertEquals(1f, state.scale, 0.0001f)
        assertFalse(state.isSettling)
    }

}
