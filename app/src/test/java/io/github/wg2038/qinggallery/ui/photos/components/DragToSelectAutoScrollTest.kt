package io.github.wg2038.qinggallery.ui.photos.components

import org.junit.Assert.assertEquals
import org.junit.Test

class DragToSelectAutoScrollTest {

    @Test
    fun `auto scroll speed is zero inside safe center band`() {
        assertEquals(0f, computeDragAutoScrollSpeed(500f, 1000f, 168f, 30f), 0.001f)
        assertEquals(0f, computeDragAutoScrollSpeed(168f, 1000f, 168f, 30f), 0.001f)
        assertEquals(0f, computeDragAutoScrollSpeed(832f, 1000f, 168f, 30f), 0.001f)
    }

    @Test
    fun `auto scroll speed clamps at maxSpeedPx when pointer drags past viewport bounds`() {
        // Far above the top edge: clamped to -maxSpeedPx, never unbounded.
        assertEquals(-30f, computeDragAutoScrollSpeed(-400f, 1000f, 168f, 30f), 0.001f)
        assertEquals(-30f, computeDragAutoScrollSpeed(0f, 1000f, 168f, 30f), 0.001f)

        // Far below the bottom edge: clamped to +maxSpeedPx, never unbounded.
        assertEquals(30f, computeDragAutoScrollSpeed(1500f, 1000f, 168f, 30f), 0.001f)
        assertEquals(30f, computeDragAutoScrollSpeed(1000f, 1000f, 168f, 30f), 0.001f)

        // Halfway into the top/bottom edge zone: half speed.
        assertEquals(-15f, computeDragAutoScrollSpeed(84f, 1000f, 168f, 30f), 0.001f)
        assertEquals(15f, computeDragAutoScrollSpeed(916f, 1000f, 168f, 30f), 0.001f)
    }

    @Test
    fun `short viewports clamp edge zone to half viewport height`() {
        assertEquals(-15f, computeDragAutoScrollSpeed(25f, 100f, 168f, 30f), 0.001f)
        assertEquals(15f, computeDragAutoScrollSpeed(75f, 100f, 168f, 30f), 0.001f)
        assertEquals(0f, computeDragAutoScrollSpeed(50f, 100f, 168f, 30f), 0.001f)
    }
}
