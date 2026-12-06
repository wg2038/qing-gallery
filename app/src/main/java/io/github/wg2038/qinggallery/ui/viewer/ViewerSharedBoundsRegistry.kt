package io.github.wg2038.qinggallery.ui.viewer

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Lightweight zero-recomposition registry tracking on-screen root bounds of visible media
 * grid thumbnails so the top-level viewer overlay can expand from and fly back to exact slots
 * without `SharedTransitionLayout` lookahead overhead on large grids.
 */
@Stable
class ViewerSharedBoundsRegistry {
    private val boundsMap = HashMap<Long, Rect>()
    private val ownersMap = HashMap<Long, Any>()

    /** Currently viewed media ID whose underlying grid thumbnail is hidden to prevent double-ghosting. */
    var hiddenMediaId by mutableStateOf<Long?>(null)

    /** Whether the top-level media viewer overlay session is currently mounted. */
    var isViewerActive by mutableStateOf(false)

    fun register(mediaId: Long, rect: Rect) {
        ownersMap.remove(mediaId)
        boundsMap[mediaId] = rect
    }

    internal fun register(mediaId: Long, rect: Rect, owner: Any) {
        ownersMap[mediaId] = owner
        boundsMap[mediaId] = rect
    }

    fun unregister(mediaId: Long) {
        ownersMap.remove(mediaId)
        boundsMap.remove(mediaId)
    }

    internal fun unregister(mediaId: Long, owner: Any) {
        if (ownersMap[mediaId] === owner) {
            ownersMap.remove(mediaId)
            boundsMap.remove(mediaId)
        }
    }

    fun boundsFor(mediaId: Long): Rect? = boundsMap[mediaId]
}

val LocalViewerBoundsRegistry = staticCompositionLocalOf<ViewerSharedBoundsRegistry?> { null }

/**
 * Records this thumbnail's visible root-space bounds into [LocalViewerBoundsRegistry] while
 * attached and automatically hides the tile when it matches [ViewerSharedBoundsRegistry.hiddenMediaId].
 */
fun Modifier.registerViewerThumbnailBounds(mediaId: Long): Modifier = composed {
    val registry = LocalViewerBoundsRegistry.current ?: return@composed this
    val owner = remember { Any() }

    DisposableEffect(registry, mediaId) {
        onDispose {
            registry.unregister(mediaId, owner)
        }
    }

    this
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                val rect = coords.boundsInRoot()
                if (rect.width >= 4f && rect.height >= 4f) {
                    registry.register(mediaId, rect, owner)
                } else {
                    registry.unregister(mediaId, owner)
                }
            } else {
                registry.unregister(mediaId, owner)
            }
        }
        .graphicsLayer {
            alpha = if (registry.hiddenMediaId == mediaId) 0f else 1f
        }
}
