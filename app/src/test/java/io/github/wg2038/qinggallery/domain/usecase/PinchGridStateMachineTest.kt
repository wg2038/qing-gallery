package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchGridStateMachineTest {

    @Test
    fun `pinch in steps smoothly from 3 to 4 to 5 columns and clamps`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)

        assertNull(machine.onPinchDelta(0.90f))
        assertEquals(GridDensityMode.STANDARD_3, machine.currentMode)

        val stepTo4 = machine.onPinchDelta(0.84f) // 0.90 * 0.84 = 0.756 <= 0.78
        assertEquals(GridDensityMode.COMPACT_4, stepTo4)

        val stepTo5 = machine.onPinchDelta(0.75f)
        assertEquals(GridDensityMode.MONTHLY_5, stepTo5)

        // Clamped at 5 columns with rubber-band visual feedback (does not hard-snap back to 1f mid-drag)
        assertNull(machine.onPinchDelta(0.65f))
        assertEquals(GridDensityMode.MONTHLY_5, machine.currentMode)
        assertEquals(0.94f, machine.visualScale, 0.001f)
    }

    @Test
    fun `pinch out steps smoothly from 5 to 4 to 3 columns`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.MONTHLY_5)

        assertEquals(GridDensityMode.COMPACT_4, machine.onPinchDelta(1.30f))
        assertEquals(GridDensityMode.STANDARD_3, machine.onPinchDelta(1.28f))
        assertNull(machine.onPinchDelta(1.50f))
        assertEquals(GridDensityMode.STANDARD_3, machine.currentMode)
        assertEquals(1.06f, machine.visualScale, 0.001f)
    }

    @Test
    fun `pinch end resets accumulated delta and visual preview scale`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        machine.onPinchDelta(0.85f)
        machine.onPinchEnd()

        assertEquals(1f, machine.visualScale, 0.001f)
        // Fresh gesture requires full threshold again
        assertNull(machine.onPinchDelta(0.85f))
    }

    @Test
    fun `album pinch state machine steps smoothly across 2, 3, and 4 columns`() {
        val machine = AlbumPinchGridStateMachine(initialColumns = AlbumGridColumns.TWO)

        assertEquals(AlbumGridColumns.THREE, machine.onPinchDelta(0.75f))
        assertEquals(AlbumGridColumns.FOUR, machine.onPinchDelta(0.75f))
        assertNull(machine.onPinchDelta(0.65f))
        assertEquals(AlbumGridColumns.FOUR, machine.currentState)

        assertEquals(AlbumGridColumns.THREE, machine.onPinchDelta(1.30f))
        assertEquals(AlbumGridColumns.TWO, machine.onPinchDelta(1.30f))
        assertNull(machine.onPinchDelta(1.40f))
        assertEquals(AlbumGridColumns.TWO, machine.currentState)
    }

    @Test
    fun `visualScale tracks continuously without a dead-zone plateau before threshold`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)

        assertNull(machine.onPinchDelta(0.92f))
        val scaleAt92 = machine.visualScale
        assertNull(machine.onPinchDelta(0.89f)) // accumulated ~0.8188, still > 0.78 threshold
        val scaleAt82 = machine.visualScale

        assertTrue("Expected continuous visualScale below 1f, got $scaleAt92", scaleAt92 < 1f)
        assertTrue(
            "Expected visualScale to keep decreasing without dead-zone plateau ($scaleAt82 < $scaleAt92)",
            scaleAt82 < scaleAt92,
        )
    }
}
