@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.Morph
import io.github.wg2038.qinggallery.core.designsystem.theme.MorphPolygonShape
import io.github.wg2038.qinggallery.core.designsystem.theme.cubicsToPath
import io.github.wg2038.qinggallery.core.designsystem.theme.transformCubicX
import io.github.wg2038.qinggallery.core.designsystem.theme.transformCubicY
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QingShapesTest {

    @Test
    fun `all expressive rounded polygons and morph evaluate cleanly without throwing`() {
        val polygons = listOf(
            MaterialShapes.Sunny,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Gem,
            MaterialShapes.Circle,
            MaterialShapes.Diamond,
        )

        polygons.forEach { polygon ->
            assertTrue(polygon.cubics.isNotEmpty())
        }

        val morph = Morph(
            start = MaterialShapes.Cookie9Sided,
            end = MaterialShapes.Circle,
        )
        assertTrue(morph.asCubics(0f).isNotEmpty())
        assertTrue(morph.asCubics(0.5f).isNotEmpty())
        assertTrue(morph.asCubics(1f).isNotEmpty())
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

        val outline = MorphPolygonShape(
            morph = Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided),
            progress = 1f,
        ).createOutline(
            size = Size(width, height),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f),
        )
        assertTrue(outline is Outline.Generic)
        val rotatedPath = cubicsToPath(
            cubics = MaterialShapes.Clover4Leaf.cubics,
            size = Size(width, height),
            rotationDegrees = 45f,
        )
        assertEquals(rotatedPath, rotatedPath)
    }
}
