package io.github.wg2038.qinggallery.ui.navigation

import android.net.Uri
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget

object QingRoute {
    /**
     * Transparent start destination of the secondary-page `NavHost` that is stacked above the
     * permanently mounted main shell. Being on this route means "no secondary page": the shell owns
     * the pixels and the touches, so a push or pop never disposes or rebuilds its grids.
     */
    const val OVERLAY_EMPTY = "overlay_empty"

    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val LICENSES = "licenses"
    const val UPDATE_LOG = "update_log"
    const val PLACES_MAP = "places_map"
    const val SEARCH_QUERY_PATTERN = "search_query?query={query}&title={title}"
    const val SEARCH_QUERY_ARG_QUERY = "query"
    const val SEARCH_QUERY_ARG_TITLE = "title"

    const val DETAIL_ARG_TARGET = "target"
    const val DETAIL_ARG_BUCKET = "bucketId"
    const val DETAIL_ARG_TITLE = "title"
    const val DETAIL_ARG_PLACE_KEY = "placeKey"
    const val DETAIL_ARG_SCOPE_KEY = "scopeKey"
    const val DETAIL_ARG_IDS = "ids"
    const val DETAIL_PATTERN =
        "collection/{$DETAIL_ARG_TARGET}/{$DETAIL_ARG_BUCKET}?title={$DETAIL_ARG_TITLE}&placeKey={$DETAIL_ARG_PLACE_KEY}&scopeKey={$DETAIL_ARG_SCOPE_KEY}&ids={$DETAIL_ARG_IDS}"

    fun searchQuery(query: String, title: String): String =
        "search_query?query=${Uri.encode(query)}&title=${Uri.encode(title)}"

    fun collectionDetail(
        target: CollectionTarget,
        bucketId: Long,
        title: String,
        placeKey: String? = null,
        scopeKey: String? = null,
        memoryIds: List<Long> = emptyList(),
    ): String = buildString {
        append("collection/${target.name}/$bucketId?title=${Uri.encode(title)}")
        if (!placeKey.isNullOrBlank()) {
            append("&placeKey=${Uri.encode(placeKey)}")
        }
        if (!scopeKey.isNullOrBlank()) {
            append("&scopeKey=${Uri.encode(scopeKey)}")
        }
        if (memoryIds.isNotEmpty()) {
            append("&ids=${Uri.encode(memoryIds.joinToString(","))}")
        }
    }
}

/** True when [route] is a secondary page stacked above the main shell. */
internal fun isOverlayRoute(route: String?): Boolean = !route.isNullOrEmpty() && route != QingRoute.OVERLAY_EMPTY
