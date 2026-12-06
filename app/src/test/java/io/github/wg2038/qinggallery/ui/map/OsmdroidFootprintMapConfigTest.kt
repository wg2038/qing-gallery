package io.github.wg2038.qinggallery.ui.map

import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.ui.settings.ConnectedButtonCorners
import io.github.wg2038.qinggallery.ui.settings.computeConnectedButtonTargetCorners
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex

class OsmdroidFootprintMapConfigTest {

    @Test
    fun `standard and dark layers resolve 512px hi-dpi tile source without dpi upscaling`() {
        val standard = resolveFootprintTileSource(MapTileLayerStyle.STANDARD)
        val dark = resolveFootprintTileSource(MapTileLayerStyle.DARK)
        val topo = resolveFootprintTileSource(MapTileLayerStyle.TOPO)

        assertEquals(512, standard.tileSizePixels)
        assertEquals(512, dark.tileSizePixels)
        assertFalse(shouldScaleTilesToDpi(standard))
        assertFalse(shouldScaleTilesToDpi(dark))

        assertEquals(TileSourceFactory.OpenTopo.name(), topo.name())
        assertTrue(shouldScaleTilesToDpi(topo))

        val tileIndex = MapTileIndex.getTileIndex(12, 3373, 1553)
        assertTrue(standard.getTileURLString(tileIndex).endsWith("/12/3373/1553@2x.png"))
    }

    @Test
    fun `places connected button group uses 20dp outer, 4dp inner, and 20dp full capsule when selected`() {
        assertEquals(
            ConnectedButtonCorners(20.dp, 20.dp, 20.dp, 20.dp),
            computeConnectedButtonTargetCorners(
                index = 0,
                count = 2,
                selected = true,
                outerRadius = 20.dp,
                innerRadius = 4.dp,
                selectedRadius = 20.dp,
            ),
        )
        assertEquals(
            ConnectedButtonCorners(4.dp, 20.dp, 4.dp, 20.dp),
            computeConnectedButtonTargetCorners(
                index = 1,
                count = 2,
                selected = false,
                outerRadius = 20.dp,
                innerRadius = 4.dp,
                selectedRadius = 20.dp,
            ),
        )
        assertEquals(
            ConnectedButtonCorners(20.dp, 4.dp, 20.dp, 4.dp),
            computeConnectedButtonTargetCorners(
                index = 0,
                count = 2,
                selected = false,
                outerRadius = 20.dp,
                innerRadius = 4.dp,
                selectedRadius = 20.dp,
            ),
        )
    }
}
