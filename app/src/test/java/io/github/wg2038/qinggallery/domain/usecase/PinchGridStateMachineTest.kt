package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchGridStateMachineTest {

    @Test
    fun `expanding maps accumulated scale to container scale and commits at threshold`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        machine.onPinchStart()

        val below = machine.onPinchDelta(1.10f)
        assertNull(below.committedMode)
        assertEquals(1.10f, below.containerScale, 0.0001f)
        assertEquals(0f, below.shrinkProgress, 0.0001f)
        assertFalse(machine.isLocked)

        val commit = machine.onPinchDelta(1.10f) // accumulated 1.21 >= 1.20
        assertEquals(GridDensityMode.STANDARD_3, commit.committedMode)
        assertEquals(1.21f, commit.containerScale, 0.0001f)
        assertEquals(0f, commit.shrinkProgress, 0.0001f)
        assertEquals(GridDensityMode.STANDARD_3, machine.currentMode)
        assertTrue(machine.hasCommittedInGesture)
        assertTrue(machine.isLocked)
    }

    @Test
    fun `exact expand threshold commits and just below it does not`() {
        val below = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        below.onPinchStart()
        assertNull(below.onPinchDelta(1.19f).committedMode)
        assertFalse(below.isLocked)

        val exact = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        exact.onPinchStart()
        val update = exact.onPinchDelta(1.20f)
        assertEquals(GridDensityMode.STANDARD_3, update.committedMode)
    }

    @Test
    fun `pinching together drives shrink progress and commits at 0_82`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        machine.onPinchStart()

        val partial = machine.onPinchDelta(0.90f)
        assertNull(partial.committedMode)
        assertEquals(1f, partial.containerScale, 0.0001f)
        assertEquals((1f - 0.90f) / (1f - 0.82f), partial.shrinkProgress, 0.0001f)
        assertFalse(machine.isLocked)

        val commit = machine.onPinchDelta(0.90f) // accumulated 0.81 <= 0.82
        assertEquals(GridDensityMode.COMPACT_4, commit.committedMode)
        assertEquals(1f, commit.containerScale, 0.0001f)
        assertEquals(1f, commit.shrinkProgress, 0.0001f)
        assertEquals(GridDensityMode.COMPACT_4, machine.currentMode)
        assertTrue(machine.hasCommittedInGesture)
    }

    @Test
    fun `a single gesture never skips a preset or commits twice`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        machine.onPinchStart()

        val commit = machine.onPinchDelta(0.50f)
        assertEquals(GridDensityMode.COMPACT_4, commit.committedMode)
        assertTrue(machine.isLocked)

        repeat(4) {
            val locked = machine.onPinchDelta(0.50f)
            assertNull(locked.committedMode)
        }
        assertEquals(GridDensityMode.COMPACT_4, machine.currentMode)
        assertTrue(machine.hasCommittedInGesture)

        machine.onPinchEnd()
        assertFalse(machine.isLocked)
        assertFalse(machine.hasCommittedInGesture)

        val next = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        next.onPinchStart()
        assertEquals(GridDensityMode.MONTHLY_5, next.onPinchDelta(0.70f).committedMode)
    }

    @Test
    fun `boundary presets ignore the gesture and stay locked until lift`() {
        val minColumns = PinchGridStateMachine(initialMode = GridDensityMode.STANDARD_3)
        minColumns.onPinchStart()
        val expandIgnored = minColumns.onPinchDelta(1.50f)
        assertNull(expandIgnored.committedMode)
        assertEquals(1f, expandIgnored.containerScale, 0.0001f)
        assertTrue(minColumns.isLocked)
        assertFalse(minColumns.hasCommittedInGesture)
        assertNull(minColumns.onPinchDelta(1.50f).committedMode)

        val maxColumns = PinchGridStateMachine(initialMode = GridDensityMode.MONTHLY_5)
        maxColumns.onPinchStart()
        val denseIgnored = maxColumns.onPinchDelta(0.50f)
        assertNull(denseIgnored.committedMode)
        assertEquals(0f, denseIgnored.shrinkProgress, 0.0001f)
        assertTrue(maxColumns.isLocked)
        assertFalse(maxColumns.hasCommittedInGesture)

        maxColumns.onPinchEnd()
        assertFalse(maxColumns.isLocked)
        minColumns.onPinchEnd()
        minColumns.onPinchStart()
        assertEquals(GridDensityMode.COMPACT_4, minColumns.onPinchDelta(0.80f).committedMode)
    }

    @Test
    fun `direction reversal after locking the axis does not switch to the other preset`() {
        val machine = PinchGridStateMachine(initialMode = GridDensityMode.COMPACT_4)
        machine.onPinchStart()
        assertNull(machine.onPinchDelta(0.90f).committedMode)
        assertEquals(PinchZoomAxis.DENSE, machine.axis)

        val reversed = machine.onPinchDelta(1.60f)
        assertNull(reversed.committedMode)
        assertEquals(1f, reversed.containerScale, 0.0001f)
        assertEquals(0f, reversed.shrinkProgress, 0.0001f)
        assertEquals(PinchZoomAxis.DENSE, machine.axis)
        assertFalse(machine.hasCommittedInGesture)
    }
}
