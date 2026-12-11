package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileRegionCalculatorTest {

    @Test
    fun `unzoomed transform produces null region`() {
        val spec = TileRegionCalculator.computeDisplayedRegion(
            transform = ViewerTransform(scale = 1f),
            viewportWidth = 1080f,
            viewportHeight = 2400f,
            displayImageWidth = 4000,
            displayImageHeight = 3000,
        )
        assertNull(spec)
    }

    @Test
    fun `zoomed center region maps cleanly and calculates power-of-two sample size`() {
        val spec = TileRegionCalculator.computeDisplayedRegion(
            transform = ViewerTransform(scale = 3f, offsetX = 0f, offsetY = 0f),
            viewportWidth = 1000f,
            viewportHeight = 1000f,
            displayImageWidth = 6000,
            displayImageHeight = 6000,
            paddingRatio = 0f,
        )
        assertNotNull(spec)
        assertEquals(2000, spec!!.left)
        assertEquals(2000, spec.top)
        assertEquals(4000, spec.right)
        assertEquals(4000, spec.bottom)
        assertEquals(2, spec.sampleSize)
    }

    @Test
    fun `inverse rotation maps displayed region to raw coordinates for 90 180 and 270`() {
        // Raw 4000 x 3000 rotated 90 CW -> displayed 3000 x 4000
        val displayed90 = RegionRequestSpec(left = 0, top = 0, right = 500, bottom = 1000, sampleSize = 1)
        val raw90 = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = displayed90,
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 90,
        )
        assertEquals(0, raw90.left)
        assertEquals(2500, raw90.top)
        assertEquals(1000, raw90.right)
        assertEquals(3000, raw90.bottom)

        // Raw 4000 x 3000 rotated 270 CW -> displayed 3000 x 4000
        val raw270 = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = displayed90,
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 270,
        )
        assertEquals(3000, raw270.left)
        assertEquals(0, raw270.top)
        assertEquals(4000, raw270.right)
        assertEquals(500, raw270.bottom)

        // 180 degrees
        val displayed180 = RegionRequestSpec(left = 100, top = 200, right = 600, bottom = 700, sampleSize = 1)
        val raw180 = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = displayed180,
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 180,
        )
        assertTrue(raw180.isValid)
        assertEquals(3400, raw180.left)
        assertEquals(2300, raw180.top)
        assertEquals(3900, raw180.right)
        assertEquals(2800, raw180.bottom)
    }

    @Test
    fun `inverse mapping handles EXIF mirrored orientations accurately`() {
        // ORIENTATION_FLIP_HORIZONTAL (rot=0, flipped=true) on 4000x3000
        val flipH = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = RegionRequestSpec(left = 100, top = 200, right = 600, bottom = 700, sampleSize = 1),
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 0,
            isFlipped = true,
        )
        assertEquals(3400, flipH.left)
        assertEquals(200, flipH.top)
        assertEquals(3900, flipH.right)
        assertEquals(700, flipH.bottom)

        // ORIENTATION_FLIP_VERTICAL (rot=180, flipped=true) on 4000x3000
        val flipV = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = RegionRequestSpec(left = 100, top = 200, right = 600, bottom = 700, sampleSize = 1),
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 180,
            isFlipped = true,
        )
        assertEquals(100, flipV.left)
        assertEquals(2300, flipV.top)
        assertEquals(600, flipV.right)
        assertEquals(2800, flipV.bottom)

        // ORIENTATION_TRANSPOSE (rot=270, flipped=true) on 4000x3000 -> displayed 3000x4000
        val transpose = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = RegionRequestSpec(left = 0, top = 0, right = 500, bottom = 1000, sampleSize = 1),
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 270,
            isFlipped = true,
        )
        assertEquals(0, transpose.left)
        assertEquals(0, transpose.top)
        assertEquals(1000, transpose.right)
        assertEquals(500, transpose.bottom)

        // ORIENTATION_TRANSVERSE (rot=90, flipped=true) on 4000x3000 -> displayed 3000x4000
        val transverse = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = RegionRequestSpec(left = 0, top = 0, right = 500, bottom = 1000, sampleSize = 1),
            rawWidth = 4000,
            rawHeight = 3000,
            rotationDegrees = 90,
            isFlipped = true,
        )
        assertEquals(3000, transverse.left)
        assertEquals(2500, transverse.top)
        assertEquals(4000, transverse.right)
        assertEquals(3000, transverse.bottom)
    }

    @Test
    fun `calculateSampleSize caps decoded tile edge for ultra-wide panoramas and long screenshots`() {
        val panoramaSample = TileRegionCalculator.calculateSampleSize(
            regionWidth = 12000,
            regionHeight = 3000,
            viewportWidth = 1080,
            viewportHeight = 2400,
        )
        assertTrue("expected panorama sample > 1, got $panoramaSample", panoramaSample > 1)
        assertTrue(
            "expected panorama decoded max edge <= ${TileRegionCalculator.MAX_TILE_EDGE_PX}",
            maxOf(12000, 3000) / panoramaSample <= TileRegionCalculator.MAX_TILE_EDGE_PX,
        )

        val longScreenshotSample = TileRegionCalculator.calculateSampleSize(
            regionWidth = 1080,
            regionHeight = 20000,
            viewportWidth = 1080,
            viewportHeight = 2400,
        )
        assertTrue("expected long screenshot sample > 1, got $longScreenshotSample", longScreenshotSample > 1)
        assertTrue(
            "expected long screenshot decoded max edge <= ${TileRegionCalculator.MAX_TILE_EDGE_PX}",
            maxOf(1080, 20000) / longScreenshotSample <= TileRegionCalculator.MAX_TILE_EDGE_PX,
        )
    }
}
