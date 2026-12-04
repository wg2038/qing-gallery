package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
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
    private val normalizedPolygon = polygon.normalized()

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = cubicsToPath(normalizedPolygon.cubics, size, rotationDegrees)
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

internal fun cubicsToPath(
    cubics: List<Cubic>,
    size: Size,
    rotationDegrees: Float = 0f,
): Path {
    val path = Path()
    if (cubics.isEmpty()) return path

    val first = cubics.first()
    path.moveTo(first.anchor0X, first.anchor0Y)
    for (cubic in cubics) {
        path.cubicTo(
            cubic.control0X,
            cubic.control0Y,
            cubic.control1X,
            cubic.control1Y,
            cubic.anchor1X,
            cubic.anchor1Y,
        )
    }
    path.close()

    val matrix = Matrix().apply {
        translate(x = size.width / 2f, y = size.height / 2f)
        if (rotationDegrees != 0f) {
            rotateZ(rotationDegrees)
        }
        scale(x = size.width, y = size.height)
        translate(x = -0.5f, y = -0.5f)
    }
    path.transform(matrix)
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

    fun sunnyBadge(): Shape = RoundedPolygonShape(SunnyPolygon)

    fun cloverEmblem(): Shape = RoundedPolygonShape(CloverFourPolygon, rotationDegrees = 45f)

    fun cookieNine(): Shape = RoundedPolygonShape(CookieNinePolygon)

    fun gem(): Shape = RoundedPolygonShape(GemPolygon, rotationDegrees = 15f)

    fun diamond(): Shape = RoundedPolygonShape(DiamondPolygon)

    fun softCircle(): Shape = RoundedPolygonShape(SoftCirclePolygon)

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
