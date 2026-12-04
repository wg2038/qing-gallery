package io.github.wg2038.qinggallery.core.designsystem

import androidx.graphics.shapes.Morph
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import org.junit.Assert.assertTrue
import org.junit.Test

class QingShapesTest {

    @Test
    fun `all expressive rounded polygons and morph evaluate cleanly without throwing`() {
        val polygons = listOf(
            QingExpressiveShapes.SunnyPolygon,
            QingExpressiveShapes.CookieNinePolygon,
            QingExpressiveShapes.CloverFourPolygon,
            QingExpressiveShapes.GemPolygon,
            QingExpressiveShapes.SoftCirclePolygon,
            QingExpressiveShapes.DiamondPolygon,
            QingExpressiveShapes.RoundedRectPolygon,
        )

        polygons.forEach { polygon ->
            assertTrue(polygon.cubics.isNotEmpty())
        }

        AlbumCoverShape.entries.forEach { style ->
            val (poly, _) = QingExpressiveShapes.polygonAndRotation(style)
            assertTrue(poly.cubics.isNotEmpty())
        }

        val morph = Morph(
            start = QingExpressiveShapes.CookieNinePolygon,
            end = QingExpressiveShapes.SoftCirclePolygon,
        )
        assertTrue(morph.asCubics(0f).isNotEmpty())
        assertTrue(morph.asCubics(0.5f).isNotEmpty())
        assertTrue(morph.asCubics(1f).isNotEmpty())
    }
}
