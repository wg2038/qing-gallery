package io.github.wg2038.qinggallery.ui.navigation

import android.net.Uri
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget

object QingRoute {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val LICENSES = "licenses"
    const val UPDATE_LOG = "update_log"
    const val LOCKED_VAULT = "locked_vault"
    const val PLACES_MAP = "places_map"

    const val VIEWER_ARG_ID = "mediaId"
    const val VIEWER_ARG_SCOPE = "scope"
    const val VIEWER_PATTERN = "viewer/{$VIEWER_ARG_ID}?scope={$VIEWER_ARG_SCOPE}"

    const val DETAIL_ARG_TARGET = "target"
    const val DETAIL_ARG_BUCKET = "bucketId"
    const val DETAIL_ARG_TITLE = "title"
    const val DETAIL_ARG_PLACE_KEY = "placeKey"
    const val DETAIL_PATTERN =
        "collection/{$DETAIL_ARG_TARGET}/{$DETAIL_ARG_BUCKET}?title={$DETAIL_ARG_TITLE}&placeKey={$DETAIL_ARG_PLACE_KEY}"

    fun viewer(mediaId: Long, scope: String = "timeline"): String =
        "viewer/$mediaId?scope=${Uri.encode(scope)}"

    fun collectionDetail(
        target: CollectionTarget,
        bucketId: Long,
        title: String,
        placeKey: String? = null,
    ): String = buildString {
        append("collection/${target.name}/$bucketId?title=${Uri.encode(title)}")
        if (!placeKey.isNullOrBlank()) {
            append("&placeKey=${Uri.encode(placeKey)}")
        }
    }
}
