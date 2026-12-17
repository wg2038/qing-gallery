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
        private var frameTimeNanos = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16L)
            frameTimeNanos += 16_000_000L
            return onFrame(frameTimeNanos)
        }
    }

    @Test
    fun `tile shrink progress maps linearly from full size to 0_84 with 8dp corners`() {
        assertEquals(1f, resolveGridPinchTileScale(0f), 0.0001f)
        assertEquals(0.92f, resolveGridPinchTileScale(0.5f), 0.0001f)
        assertEquals(0.84f, resolveGridPinchTileScale(1f), 0.0001f)
        assertEquals(0f, resolveGridPinchTileCornerRadiusDp(0f), 0.0001f)
        assertEquals(4f, resolveGridPinchTileCornerRadiusDp(0.5f), 0.0001f)
        assertEquals(8f, resolveGridPinchTileCornerRadiusDp(1f), 0.0001f)

        // Values are clamped so out-of-range input never breaks tile geometry.
        assertEquals(0.84f, resolveGridPinchTileScale(1.5f), 0.0001f)
        assertEquals(1f, resolveGridPinchTileScale(-0.5f), 0.0001f)
        assertEquals(8f, resolveGridPinchTileCornerRadiusDp(2f), 0.0001f)
        assertEquals(0f, resolveGridPinchTileCornerRadiusDp(-1f), 0.0001f)
    }

    @Test
    fun `begin resets visuals with clamped finger pivot and update clamps ranges`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext))
        state.begin(pivotX = 1.4f, pivotY = -0.2f)
        assertEquals(1f, state.pivotX, 0.0001f)
        assertEquals(0f, state.pivotY, 0.0001f)
        assertEquals(1f, state.containerScale, 0.0001f)
        assertEquals(0f, state.shrinkProgress, 0.0001f)
        assertEquals(1f, state.alpha, 0.0001f)
        assertFalse(state.hasVisualOffset())

        state.update(containerScale = 2.0f, shrinkProgress = 0f)
        assertEquals(1.22f, state.containerScale, 0.0001f)
        assertTrue(state.hasVisualOffset())

        state.update(containerScale = 0.5f, shrinkProgress = 1.5f)
        assertEquals(1f, state.containerScale, 0.0001f)
        assertEquals(1f, state.shrinkProgress, 0.0001f)
    }

    @Test
    fun `committed settle tweens back to rest with a soft alpha veil and no overshoot`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        var finished = 0
        state.begin(pivotX = 0.3f, pivotY = 0.7f)
        state.update(containerScale = 1.20f, shrinkProgress = 0f)

        state.settle(commit = true) { finished++ }
        assertTrue(state.isSettling)
        assertEquals(PINCH_COMMIT_ALPHA, state.alpha, 0.0001f)

        advanceTimeBy(80L)
        assertTrue(state.containerScale in 1f..1.20f)
        assertTrue(state.alpha in PINCH_COMMIT_ALPHA..1f)

        advanceUntilIdle()
        assertEquals(1f, state.containerScale, 0.0001f)
        assertEquals(0f, state.shrinkProgress, 0.0001f)
        assertEquals(1f, state.alpha, 0.0001f)
        assertEquals(0.3f, state.pivotX, 0.0001f)
        assertEquals(0.7f, state.pivotY, 0.0001f)
        assertFalse(state.isSettling)
        assertEquals(1, finished)
    }

    @Test
    fun `cancelled dense pinch smoothly restores tile shrink progress`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        var finished = 0
        state.begin(pivotX = 0.5f, pivotY = 0.5f)
        state.update(containerScale = 1f, shrinkProgress = 0.8f)

        state.settle(commit = false) { finished++ }
        assertTrue(state.isSettling)
        assertEquals(1f, state.alpha, 0.0001f)

        advanceUntilIdle()
        assertEquals(1f, state.containerScale, 0.0001f)
        assertEquals(0f, state.shrinkProgress, 0.0001f)
        assertEquals(1f, state.alpha, 0.0001f)
        assertFalse(state.isSettling)
        assertEquals(1, finished)
    }

    @Test
    fun `new pinch begin cancels an in-flight settle without finishing`() = runTest {
        val state = GridPinchScaleState(CoroutineScope(coroutineContext + AdvancingFrameClock()))
        var finished = 0
        state.begin(pivotX = 0.5f, pivotY = 0.5f)
        state.update(containerScale = 1f, shrinkProgress = 0.5f)
        state.settle(commit = true) { finished++ }
        assertTrue(state.isSettling)

        state.begin(pivotX = 0.25f, pivotY = 0.75f)
        advanceUntilIdle()
        assertEquals(1f, state.containerScale, 0.0001f)
        assertEquals(0f, state.shrinkProgress, 0.0001f)
        assertEquals(1f, state.alpha, 0.0001f)
        assertFalse(state.isSettling)
        assertEquals(0, finished)
    }
}
