package io.github.wg2038.qinggallery.ui.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement

/**
 * Lightweight zero-recomposition registry tracking on-screen root bounds of visible media
 * grid thumbnails so the top-level viewer overlay can expand from and fly back to exact slots
 * without `SharedTransitionLayout` lookahead overhead on large grids.
 */
data class ViewerCornerRadii(
    val topLeft: Float = 0f,
    val topRight: Float = 0f,
    val bottomRight: Float = 0f,
    val bottomLeft: Float = 0f,
) {
    companion object {
        val Zero = ViewerCornerRadii()

        fun all(radiusDp: Float): ViewerCornerRadii {
            val safe = radiusDp.coerceAtLeast(0f)
            return ViewerCornerRadii(safe, safe, safe, safe)
        }
    }
}

@Stable
class ViewerSharedBoundsRegistry {
    private val boundsMap = HashMap<Long, Rect>()
    private val cornerMap = HashMap<Long, ViewerCornerRadii>()
    private val ownersMap = HashMap<Long, Any>()

    fun register(
        mediaId: Long,
        rect: Rect,
        cornerRadiusDp: Float = 0f,
        cornerRadii: ViewerCornerRadii = ViewerCornerRadii.all(cornerRadiusDp),
    ) {
        ownersMap.remove(mediaId)
        boundsMap[mediaId] = rect
        cornerMap[mediaId] = cornerRadii
    }

    internal fun register(
        mediaId: Long,
        rect: Rect,
        owner: Any,
        cornerRadii: ViewerCornerRadii = ViewerCornerRadii.Zero,
    ) {
        ownersMap[mediaId] = owner
        boundsMap[mediaId] = rect
        cornerMap[mediaId] = cornerRadii
    }

    fun unregister(mediaId: Long) {
        ownersMap.remove(mediaId)
        boundsMap.remove(mediaId)
        cornerMap.remove(mediaId)
    }

    internal fun unregister(mediaId: Long, owner: Any) {
        if (ownersMap[mediaId] === owner) {
            ownersMap.remove(mediaId)
            boundsMap.remove(mediaId)
            cornerMap.remove(mediaId)
        }
    }

    fun boundsFor(mediaId: Long): Rect? = boundsMap[mediaId]

    fun cornerRadiiFor(mediaId: Long): ViewerCornerRadii = cornerMap[mediaId] ?: ViewerCornerRadii.Zero

    fun cornerRadiusFor(mediaId: Long): Float =
        cornerRadiiFor(mediaId).let { maxOf(it.topLeft, it.topRight, it.bottomRight, it.bottomLeft) }
}

val LocalViewerBoundsRegistry = staticCompositionLocalOf<ViewerSharedBoundsRegistry?> { null }

/**
 * Records this thumbnail's visible root-space bounds into [LocalViewerBoundsRegistry] while it is
 * placed. The tile always draws normally: the slot the viewer expands from (and flies back to)
 * stays visible underneath the viewer instead of being punched out as a black hole, and the
 * viewer's own hero surface covers it while the photo is fully open.
 *
 * Implemented as a modifier node instead of `Modifier.composed`: the old version created a child
 * composition, a `DisposableEffect` and a dedicated `graphicsLayer` (a RenderNode) for every visible
 * tile, which is a large fixed cost on 20-40 tile grids and during the viewer's shared-bounds
 * transition. The node writes bounds only when they actually change, so no layer is allocated.
 */
@Composable
fun Modifier.registerViewerThumbnailBounds(
    mediaId: Long,
    cornerRadiusDp: Float = 0f,
    cornerRadii: ViewerCornerRadii = ViewerCornerRadii.all(cornerRadiusDp),
): Modifier {
    val registry = LocalViewerBoundsRegistry.current ?: return this
    return then(ViewerThumbnailBoundsElement(registry, mediaId, cornerRadii))
}

private data class ViewerThumbnailBoundsElement(
    private val registry: ViewerSharedBoundsRegistry,
    private val mediaId: Long,
    private val cornerRadii: ViewerCornerRadii,
) : ModifierNodeElement<ViewerThumbnailBoundsNode>() {

    override fun create(): ViewerThumbnailBoundsNode =
        ViewerThumbnailBoundsNode(registry, mediaId, cornerRadii)

    override fun update(node: ViewerThumbnailBoundsNode) {
        if (node.mediaId != mediaId || node.registry !== registry || node.cornerRadii != cornerRadii) {
            // The tile was recycled for another item (or another gallery). Its placement has not
            // changed, so the slot is re-registered for the new id without waiting for another
            // layout pass, and the previous id never keeps flying to the wrong rectangle.
            node.moveTo(registry, mediaId, cornerRadii)
        }
    }

    override fun equals(other: Any?): Boolean =
        other is ViewerThumbnailBoundsElement &&
            other.registry === registry &&
            other.mediaId == mediaId &&
            other.cornerRadii == cornerRadii

    override fun hashCode(): Int =
        31 * (31 * System.identityHashCode(registry) + mediaId.hashCode()) +
            cornerRadii.hashCode()
}

private class ViewerThumbnailBoundsNode(
    var registry: ViewerSharedBoundsRegistry,
    var mediaId: Long,
    var cornerRadii: ViewerCornerRadii,
) : Modifier.Node(), LayoutAwareModifierNode {

    private var lastCoordinates: LayoutCoordinates? = null
    private var lastBounds: Rect? = null

    override fun onPlaced(coordinates: LayoutCoordinates) {
        lastCoordinates = coordinates
        writeBounds()
    }

    fun moveTo(
        nextRegistry: ViewerSharedBoundsRegistry,
        nextMediaId: Long,
        nextCornerRadii: ViewerCornerRadii,
    ) {
        registry.unregister(mediaId, this)
        registry = nextRegistry
        mediaId = nextMediaId
        cornerRadii = nextCornerRadii
        lastBounds = null
        writeBounds()
    }

    override fun onDetach() {
        lastCoordinates = null
        clearRegistration()
    }

    fun clearRegistration() {
        lastBounds = null
        registry.unregister(mediaId, this)
    }

    private fun writeBounds() {
        val coordinates = lastCoordinates
        if (coordinates == null || !coordinates.isAttached) {
            clearRegistration()
            return
        }
        val rect = coordinates.boundsInRoot()
        if (rect.width < 4f || rect.height < 4f) {
            // Clipped away by the grid viewport: there is nothing to expand from.
            clearRegistration()
            return
        }
        // Placements repeat on every scroll frame; only the changed slots reach the map.
        if (rect == lastBounds) return
        lastBounds = rect
        registry.register(mediaId, rect, this, cornerRadii)
    }
}
