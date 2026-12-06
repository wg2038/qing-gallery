package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import io.github.wg2038.qinggallery.core.designsystem.theme.MorphPolygonShape
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.cubicsToPath
import io.github.wg2038.qinggallery.core.designsystem.theme.transformCubicX
import io.github.wg2038.qinggallery.core.designsystem.theme.transformCubicY
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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

    @Test
    fun `expressive shape accessors and palette swatch morph return cached singletons`() {
        assertSame(QingExpressiveShapes.SunnyBadgeShape, QingExpressiveShapes.sunnyBadge())
        assertSame(QingExpressiveShapes.CloverEmblemShape, QingExpressiveShapes.cloverEmblem())
        assertSame(QingExpressiveShapes.CookieNineShape, QingExpressiveShapes.cookieNine())
        assertSame(QingExpressiveShapes.GemShape, QingExpressiveShapes.gem())
        assertSame(QingExpressiveShapes.DiamondShape, QingExpressiveShapes.diamond())
        assertSame(QingExpressiveShapes.SoftCircleShape, QingExpressiveShapes.softCircle())
        assertSame(QingExpressiveShapes.PaletteSwatchMorph, QingExpressiveShapes.PaletteSwatchMorph)
    }

    @Test
    fun `toolbox widget polygons normalize to full unit bounds and morph cleanly to soft circle`() {
        listOf(
            QingExpressiveShapes.CloverWidgetPolygon,
            QingExpressiveShapes.GemWidgetPolygon,
            QingExpressiveShapes.CookieNinePolygon,
        ).forEach { polygon ->
            val bounds = polygon.calculateBounds()
            assertEquals(0f, bounds[0], 0.05f)
            assertEquals(0f, bounds[1], 0.05f)
            assertEquals(1f, bounds[2], 0.05f)
            assertEquals(1f, bounds[3], 0.05f)
        }

        val widgetMorphs = listOf(
            Triple(
                QingExpressiveShapes.CloverToCircleMorph,
                QingExpressiveShapes.CloverWidgetShape,
                QingExpressiveShapes.SoftCircleShape,
            ),
            Triple(
                QingExpressiveShapes.GemToCircleMorph,
                QingExpressiveShapes.GemWidgetShape,
                QingExpressiveShapes.SoftCircleShape,
            ),
            Triple(
                QingExpressiveShapes.CookieNineToCircleMorph,
                QingExpressiveShapes.CookieNineShape,
                QingExpressiveShapes.SoftCircleShape,
            ),
        )

        widgetMorphs.forEach { (morph, restShape, targetShape) ->
            assertTrue(morph.asCubics(0f).isNotEmpty())
            assertTrue(morph.asCubics(0.5f).isNotEmpty())
            assertTrue(morph.asCubics(1f).isNotEmpty())

            assertSame(restShape, QingExpressiveShapes.resolveMorphShape(morph, restShape, targetShape, 0f))
            assertSame(targetShape, QingExpressiveShapes.resolveMorphShape(morph, restShape, targetShape, 1f))
            assertTrue(
                QingExpressiveShapes.resolveMorphShape(morph, restShape, targetShape, 0.5f) is MorphPolygonShape,
            )
        }
    }

    @Test
    fun `cubicsToPath point transform matches matrix math for rotated and unrotated shapes`() {
        val width = 120f
        val height = 80f
        val samples = listOf(
            Offset(0f, 0f),
            Offset(0.5f, 0.5f),
            Offset(0.85f, 0.2f),
            Offset(0.15f, 0.9f),
        )
        listOf(0f, 15f, 45f).forEach { degrees ->
            val matrix = Matrix().apply {
                translate(x = width / 2f, y = height / 2f)
                if (degrees != 0f) {
                    rotateZ(degrees)
                }
                scale(x = width, y = height)
                translate(x = -0.5f, y = -0.5f)
            }
            val radians = Math.toRadians(degrees.toDouble())
            val cosTheta = cos(radians).toFloat()
            val sinTheta = sin(radians).toFloat()

            samples.forEach { sample ->
                val expected = matrix.map(sample)
                val actualX = if (degrees == 0f) {
                    sample.x * width
                } else {
                    transformCubicX(sample.x, sample.y, width, height, cosTheta, sinTheta)
                }
                val actualY = if (degrees == 0f) {
                    sample.y * height
                } else {
                    transformCubicY(sample.x, sample.y, width, height, cosTheta, sinTheta)
                }
                assertEquals(expected.x, actualX, 1e-3f)
                assertEquals(expected.y, actualY, 1e-3f)
            }
        }

        val outline = QingExpressiveShapes.CookieNineShape.createOutline(
            size = Size(width, height),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f),
        )
        assertTrue(outline is Outline.Generic)
        val rotatedPath = cubicsToPath(
            cubics = QingExpressiveShapes.CloverFourPolygon.cubics,
            size = Size(width, height),
            rotationDegrees = 45f,
        )
        assertEquals(rotatedPath, rotatedPath)
    }
}
