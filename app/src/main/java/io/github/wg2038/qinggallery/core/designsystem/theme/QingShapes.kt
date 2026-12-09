@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Shapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import kotlin.math.cos
import kotlin.math.sin

/**
 * Expressive geometry and corner radius tokens used across Qing Gallery surfaces.
 */
object QingShapeTokens {
    val GridTileDefault = RoundedCornerShape(4.dp)
    val GridTileSelected = RoundedCornerShape(16.dp)
    val ThumbnailChip = RoundedCornerShape(12.dp)
    val AlbumCard = RoundedCornerShape(24.dp)
    val HeroMemoryCard = RoundedCornerShape(28.dp)
    val SheetTop = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val FloatingNavBar = RoundedCornerShape(32.dp)
    val SearchBar = CircleShape
    val Pill = CircleShape
}

/**
 * Standard M3 corner scale plus the M3E expanded radius tiers so official components keep their
 * intended default rounding while expressive surfaces can opt into the larger steps.
 */
val QingShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/**
 * Compose [Shape] smoothly interpolating between two official MaterialShapes polygons via [Morph].
 * Used only for the palette swatch morph between official MaterialShapes polygons.
 */
class MorphPolygonShape(
    private val morph: Morph,
    private val progress: Float,
    private val rotationDegrees: Float = 0f,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = cubicsToPath(morph.asCubics(progress), size, rotationDegrees)
        return Outline.Generic(path)
    }
}

internal fun transformCubicX(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    cosTheta: Float,
    sinTheta: Float,
): Float {
    val sx = (x - 0.5f) * width
    val sy = (y - 0.5f) * height
    return sx * cosTheta - sy * sinTheta + width * 0.5f
}

internal fun transformCubicY(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    cosTheta: Float,
    sinTheta: Float,
): Float {
    val sx = (x - 0.5f) * width
    val sy = (y - 0.5f) * height
    return sx * sinTheta + sy * cosTheta + height * 0.5f
}

internal fun cubicsToPath(
    cubics: List<Cubic>,
    size: Size,
    rotationDegrees: Float = 0f,
): Path {
    val path = Path()
    if (cubics.isEmpty()) return path

    val width = size.width
    val height = size.height

    if (rotationDegrees == 0f) {
        val first = cubics.first()
        path.moveTo(first.anchor0X * width, first.anchor0Y * height)
        for (i in cubics.indices) {
            val cubic = cubics[i]
            path.cubicTo(
                cubic.control0X * width,
                cubic.control0Y * height,
                cubic.control1X * width,
                cubic.control1Y * height,
                cubic.anchor1X * width,
                cubic.anchor1Y * height,
            )
        }
        path.close()
        return path
    }

    val radians = Math.toRadians(rotationDegrees.toDouble())
    val cosTheta = cos(radians).toFloat()
    val sinTheta = sin(radians).toFloat()

    val first = cubics.first()
    path.moveTo(
        transformCubicX(first.anchor0X, first.anchor0Y, width, height, cosTheta, sinTheta),
        transformCubicY(first.anchor0X, first.anchor0Y, width, height, cosTheta, sinTheta),
    )
    for (i in cubics.indices) {
        val cubic = cubics[i]
        path.cubicTo(
            transformCubicX(cubic.control0X, cubic.control0Y, width, height, cosTheta, sinTheta),
            transformCubicY(cubic.control0X, cubic.control0Y, width, height, cosTheta, sinTheta),
            transformCubicX(cubic.control1X, cubic.control1Y, width, height, cosTheta, sinTheta),
            transformCubicY(cubic.control1X, cubic.control1Y, width, height, cosTheta, sinTheta),
            transformCubicX(cubic.anchor1X, cubic.anchor1Y, width, height, cosTheta, sinTheta),
            transformCubicY(cubic.anchor1X, cubic.anchor1Y, width, height, cosTheta, sinTheta),
        )
    }
    path.close()
    return path
}

private var brandEmblemShapeCache: Shape? = null

/**
 * Official scalloped brand emblem outline (`Cookie9Sided`).
 *
 * Material 3's `toShape()` is remember-ed per polygon; keeping the resolved instance for the process
 * as well means neither a scroll frame nor a route restart ever rebuilds the polygon path.
 */
@Composable
fun rememberQingBrandEmblemShape(): Shape {
    val cached = brandEmblemShapeCache
    if (cached != null) return cached
    val resolved = MaterialShapes.Cookie9Sided.toShape()
    brandEmblemShapeCache = resolved
    return resolved
}
