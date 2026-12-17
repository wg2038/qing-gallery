package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchGridStateMachineTest {

    @Test
    fun `visual preview follows accumulated scale nearly one to one within switchable range`() {
        val pinchIn = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)

        assertNull(pinchIn.onPinchDelta(0.95f))
        assertEquals(0.95f, pinchIn.visualScale, 0.0001f)
        assertNull(pinchIn.onPinchDelta(0.96f))
        assertEquals(0.912f, pinchIn.visualScale, 0.0001f)

        val pinchOut = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        assertNull(pinchOut.onPinchDelta(1.12f))
        assertEquals(1.12f, pinchOut.visualScale, 0.0001f)
    }

    @Test
    fun `threshold carryover allows consecutive steps in one continuous pinch`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)

        assertEquals(GridDensityMode.COMPACT_4, machine.onPinchDelta(0.82f))
        assertEquals(0.9647f, machine.visualScale, 0.001f)
        // 0.9647 * 0.88 = 0.8489 <= 0.85; without carryover 0.88 alone would not step.
        assertEquals(GridDensityMode.MONTHLY_5, machine.onPinchDelta(0.88f))
        assertNull(machine.onPinchDelta(0.90f))
        assertEquals(GridDensityMode.MONTHLY_5, machine.currentMode)

        val album = AlbumPinchGridStateMachine(initialColumns = AlbumGridColumns.TWO)
        assertEquals(AlbumGridColumns.THREE, album.onPinchDelta(0.84f))
        assertEquals(AlbumGridColumns.FOUR, album.onPinchDelta(0.86f))
    }

    @Test
    fun `pinch out also carries overshoot across several steps`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.MONTHLY_5)

        assertEquals(GridDensityMode.COMPACT_4, machine.onPinchDelta(1.25f))
        assertEquals(1.0417f, machine.visualScale, 0.001f)
        // 1.0417 * 1.16 = 1.208 >= 1.20; without carryover 1.16 alone would not step.
        assertEquals(GridDensityMode.STANDARD_3, machine.onPinchDelta(1.16f))
        assertNull(machine.onPinchDelta(1.50f))
        assertEquals(GridDensityMode.STANDARD_3, machine.currentMode)
    }

    @Test
    fun `boundary rubber band only engages when no further column step is possible`() {
        val maxColumns = PinchGridStateMachine(initialMode = GridDensityMode.MONTHLY_5)
        assertNull(maxColumns.onPinchDelta(0.65f))
        assertEquals(0.94f, maxColumns.visualScale, 0.001f)
        assertNull(maxColumns.onPinchDelta(0.90f))
        assertEquals(0.94f, maxColumns.visualScale, 0.001f)
        assertTrue(maxColumns.visualScale in 0.94f..1f)

        val minColumns = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        assertNull(minColumns.onPinchDelta(1.50f))
        assertEquals(1.06f, minColumns.visualScale, 0.001f)
        assertNull(minColumns.onPinchDelta(1.20f))
        assertEquals(1.06f, minColumns.visualScale, 0.001f)
        assertTrue(minColumns.visualScale in 1f..1.06f)
    }

    @Test
    fun `pinch end resets accumulated carry and boundary preview scale`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        assertNull(machine.onPinchDelta(0.95f))
        assertEquals(0.95f, machine.visualScale, 0.001f)
        machine.onPinchEnd()
        assertEquals(1f, machine.visualScale, 0.001f)

        // A fresh gesture needs the full lighter threshold again.
        assertNull(machine.onPinchDelta(0.90f))
        assertEquals(0.90f, machine.visualScale, 0.001f)

        val boundary = PinchGridStateMachine(initialMode = GridDensityMode.MONTHLY_5)
        assertNull(boundary.onPinchDelta(0.60f))
        assertEquals(0.94f, boundary.visualScale, 0.001f)
        boundary.onPinchEnd()
        assertNull(boundary.onPinchDelta(0.90f))
        // A fresh pinch at the max-column boundary re-enters the rubber band instead of
        // keeping the stale clamped scale.
        assertTrue(boundary.visualScale in 0.94f..1f)
        assertEquals(1f - (1f - 0.90f) * 0.4f, boundary.visualScale, 0.001f)
    }

    @Test
    fun `album pinch state machine crosses columns and clamps at boundaries`() {
        val machine = AlbumPinchGridStateMachine(initialColumns = AlbumGridColumns.FOUR)

        assertEquals(AlbumGridColumns.THREE, machine.onPinchDelta(1.24f))
        assertEquals(AlbumGridColumns.TWO, machine.onPinchDelta(1.17f))
        assertNull(machine.onPinchDelta(1.40f))
        assertEquals(AlbumGridColumns.TWO, machine.currentState)
        assertTrue(machine.visualScale in 1f..1.06f)
    }
}
