package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.collection.FloatFloatPair
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape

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
 * Material 3 Expressive [Shapes] scale.
 */
val QingShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Compose [Shape] backed by an `androidx.graphics.shapes` normalized [RoundedPolygon].
 */
class RoundedPolygonShape(
    polygon: RoundedPolygon,
    private val rotationDegrees: Float = 0f,
) : Shape {
    private val normalizedCubics = polygon.normalized().cubics

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = cubicsToPath(normalizedCubics, size, rotationDegrees)
        return Outline.Generic(path)
    }
}

/**
 * Compose [Shape] smoothly interpolating between two normalized [RoundedPolygon] shapes via [Morph].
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

/**
 * Curated expressive organic polygons built with `androidx.graphics:graphics-shapes`.
 */
object QingExpressiveShapes {

    val SunnyPolygon: RoundedPolygon by lazy {
        RoundedPolygon.star(
            numVerticesPerRadius = 10,
            innerRadius = 0.80f,
            rounding = CornerRounding(radius = 0.16f, smoothing = 0.4f),
        ).normalized()
    }

    val CookieNinePolygon: RoundedPolygon by lazy {
        RoundedPolygon.star(
            numVerticesPerRadius = 9,
            innerRadius = 0.84f,
            rounding = CornerRounding(radius = 0.24f, smoothing = 0.6f),
        ).normalized()
    }

    val CloverFourPolygon: RoundedPolygon by lazy {
        RoundedPolygon.star(
            numVerticesPerRadius = 4,
            innerRadius = 0.58f,
            rounding = CornerRounding(radius = 0.32f, smoothing = 0.5f),
        ).normalized()
    }

    val GemPolygon: RoundedPolygon by lazy {
        RoundedPolygon(
            numVertices = 6,
            rounding = CornerRounding(radius = 0.28f, smoothing = 0.5f),
        ).normalized()
    }

    val SoftCirclePolygon: RoundedPolygon by lazy {
        RoundedPolygon.circle(numVertices = 9).normalized()
    }

    val DiamondPolygon: RoundedPolygon by lazy {
        RoundedPolygon(
            numVertices = 4,
            rounding = CornerRounding(radius = 0.22f, smoothing = 0.45f),
        ).normalized()
    }

    val RoundedRectPolygon: RoundedPolygon by lazy {
        RoundedPolygon(
            numVertices = 4,
            rounding = CornerRounding(radius = 0.26f, smoothing = 0.55f),
        ).normalized()
    }

    val SunnyBadgeShape: Shape by lazy { RoundedPolygonShape(SunnyPolygon) }

    val CloverEmblemShape: Shape by lazy { RoundedPolygonShape(CloverFourPolygon, rotationDegrees = 45f) }

    val CookieNineShape: Shape by lazy { RoundedPolygonShape(CookieNinePolygon) }

    val GemShape: Shape by lazy { RoundedPolygonShape(GemPolygon, rotationDegrees = 15f) }

    val DiamondShape: Shape by lazy { RoundedPolygonShape(DiamondPolygon) }

    val SoftCircleShape: Shape by lazy { RoundedPolygonShape(SoftCirclePolygon) }

    val PaletteSwatchMorph: Morph by lazy {
        Morph(
            start = SoftCirclePolygon,
            end = CookieNinePolygon,
        )
    }

    val CloverWidgetPolygon: RoundedPolygon by lazy {
        CloverFourPolygon.rotatedNormalized(45f)
    }

    val GemWidgetPolygon: RoundedPolygon by lazy {
        GemPolygon.rotatedNormalized(15f)
    }

    val CloverWidgetShape: Shape by lazy { RoundedPolygonShape(CloverWidgetPolygon) }

    val GemWidgetShape: Shape by lazy { RoundedPolygonShape(GemWidgetPolygon) }

    val CloverToCircleMorph: Morph by lazy {
        Morph(
            start = CloverWidgetPolygon,
            end = SoftCirclePolygon,
        )
    }

    val GemToCircleMorph: Morph by lazy {
        Morph(
            start = GemWidgetPolygon,
            end = SoftCirclePolygon,
        )
    }

    val CookieNineToCircleMorph: Morph by lazy {
        Morph(
            start = CookieNinePolygon,
            end = SoftCirclePolygon,
        )
    }

    fun resolveMorphShape(
        morph: Morph,
        restShape: Shape,
        pressedShape: Shape,
        progress: Float,
    ): Shape = when {
        progress <= 0.001f -> restShape
        progress >= 0.999f -> pressedShape
        else -> MorphPolygonShape(morph, progress)
    }

    fun sunnyBadge(): Shape = SunnyBadgeShape

    fun cloverEmblem(): Shape = CloverEmblemShape

    fun cookieNine(): Shape = CookieNineShape

    fun gem(): Shape = GemShape

    fun diamond(): Shape = DiamondShape

    fun softCircle(): Shape = SoftCircleShape

    fun polygonAndRotation(style: AlbumCoverShape): Pair<RoundedPolygon, Float> = when (style) {
        AlbumCoverShape.ROUNDED_RECT -> RoundedRectPolygon to 45f
        AlbumCoverShape.CIRCLE -> SoftCirclePolygon to 0f
        AlbumCoverShape.CLOVER -> CloverFourPolygon to 45f
        AlbumCoverShape.DIAMOND -> DiamondPolygon to 0f
        AlbumCoverShape.STAR -> SunnyPolygon to 0f
    }

    fun shapeForAlbumCover(style: AlbumCoverShape): Shape = when (style) {
        AlbumCoverShape.ROUNDED_RECT -> QingShapeTokens.AlbumCard
        AlbumCoverShape.CIRCLE -> CircleShape
        AlbumCoverShape.CLOVER -> cloverEmblem()
        AlbumCoverShape.DIAMOND -> diamond()
        AlbumCoverShape.STAR -> sunnyBadge()
    }
}

/**
 * Rotates a [RoundedPolygon] around its center prior to normalization so the resulting shape
 * fills the `[0, 1] x [0, 1]` bounds uniformly and morphs cleanly with other normalized polygons.
 */
internal fun RoundedPolygon.rotatedNormalized(degrees: Float): RoundedPolygon {
    if (degrees == 0f) return normalized()
    val radians = Math.toRadians(degrees.toDouble())
    val cosTheta = cos(radians).toFloat()
    val sinTheta = sin(radians).toFloat()
    val cx = centerX
    val cy = centerY
    return transformed { x, y ->
        val dx = x - cx
        val dy = y - cy
        FloatFloatPair(
            dx * cosTheta - dy * sinTheta + cx,
            dx * sinTheta + dy * cosTheta + cy,
        )
    }.normalized()
}
