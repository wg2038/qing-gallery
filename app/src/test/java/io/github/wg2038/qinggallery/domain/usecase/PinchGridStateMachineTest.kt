package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchGridStateMachineTest {

    @Test
    fun `expanding tracks smoothly and commits one step at threshold`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        machine.onPinchStart()

        val mid = machine.onPinchDelta(1.09f)
        assertNull(mid.committedMode)
        assertTrue(mid.visualScale in 1.05f..1.10f)
        assertEquals(0f, mid.shrinkFraction, 0.0001f)

        val commit = machine.onPinchDelta(1.18f / 1.09f)
        assertEquals(GridDensityMode.STANDARD_3, commit.committedMode)
        assertEquals(4, commit.committedFromColumns)
        assertTrue(machine.isLocked)
        assertTrue(machine.hasCommittedInGesture)

        // Further deltas in the same gesture are ignored (single pinch = 1 step max)
        val ignored = machine.onPinchDelta(1.50f)
        assertNull(ignored.committedMode)
        assertEquals(GridDensityMode.STANDARD_3, machine.currentMode)
    }

    @Test
    fun `densifying tracks shrink fraction and commits one step at threshold`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        machine.onPinchStart()

        val mid = machine.onPinchDelta(0.92f)
        assertNull(mid.committedMode)
        assertTrue(mid.visualScale in 0.94f..0.96f)
        assertEquals(0.5f, mid.shrinkFraction, 0.01f)

        val commit = machine.onPinchDelta(0.84f / 0.92f)
        assertEquals(GridDensityMode.COMPACT_4, commit.committedMode)
        assertEquals(3, commit.committedFromColumns)
        assertTrue(machine.isLocked)
    }

    @Test
    fun `boundary pinch provides gentle rubber band without committing`() {
        val minCols = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        minCols.onPinchStart()
        val rubberExpand = minCols.onPinchDelta(1.40f)
        assertNull(rubberExpand.committedMode)
        assertTrue(rubberExpand.visualScale in 1.005f..1.04f)
        assertFalse(minCols.isLocked)

        val maxCols = PinchGridStateMachine(initialMode = GridDensityMode.MONTHLY_5)
        maxCols.onPinchStart()
        val rubberDense = maxCols.onPinchDelta(0.65f)
        assertNull(rubberDense.committedMode)
        assertTrue(rubberDense.visualScale in 0.96f..0.995f)
        assertFalse(maxCols.isLocked)
    }
}
