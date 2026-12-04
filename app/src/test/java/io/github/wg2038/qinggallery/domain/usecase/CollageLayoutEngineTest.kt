package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageLayoutEngineTest {

    @Test
    fun `generateSlots produces valid bounded slots for counts 2 through 9`() {
        for (count in 2..9) {
            val variants = CollageLayoutEngine.templateCountFor(count)
            assertTrue(variants >= 2)
            for (v in 0 until variants) {
                val slots = CollageLayoutEngine.generateSlots(count, v)
                assertEquals(count, slots.size)
                for (slot in slots) {
                    assertTrue(slot.left >= 0f && slot.left < slot.right && slot.right <= 1.001f)
                    assertTrue(slot.top >= 0f && slot.top < slot.bottom && slot.bottom <= 1.001f)
                }
            }
        }
    }

    @Test
    fun `computePixelRects respects outer margin and gaps without overlaps`() {
        val slots = CollageLayoutEngine.generateSlots(itemCount = 2, templateIndex = 0)
        val rects = CollageLayoutEngine.computePixelRects(
            canvasWidth = 1000,
            canvasHeight = 1000,
            spacingPx = 20,
            slots = slots,
        )
        assertEquals(2, rects.size)
        assertEquals(20, rects[0].left)
        assertEquals(980, rects[1].right)
        assertTrue(rects[1].left - rects[0].right in 18..22)
    }

    @Test
    fun `computeStitchLayout aligns width in vertical mode and caps max height safely`() {
        val sources = List(15) { 1080 to 2400 }
        val layout = CollageLayoutEngine.computeStitchLayout(
            sourceDimensions = sources,
            orientation = StitchOrientation.VERTICAL,
            spacingPx = 10,
            targetCrossSizePx = 1080,
            maxTotalMainSizePx = 9000,
        )
        assertEquals(15, layout.segmentRects.size)
        assertTrue(layout.totalHeight <= 9010)
        for (i in 1 until layout.segmentRects.size) {
            assertTrue(layout.segmentRects[i].top > layout.segmentRects[i - 1].bottom)
        }
    }

    @Test
    fun `computeStitchLayout aligns height cleanly in horizontal panorama mode`() {
        val sources = listOf(1200 to 800, 800 to 800)
        val layout = CollageLayoutEngine.computeStitchLayout(
            sourceDimensions = sources,
            orientation = StitchOrientation.HORIZONTAL,
            spacingPx = 12,
            targetCrossSizePx = 800,
        )
        assertEquals(2, layout.segmentRects.size)
        assertEquals(1200, layout.segmentRects[0].width)
        assertEquals(800, layout.segmentRects[1].width)
        assertEquals(800, layout.segmentRects[0].height)
    }
}
