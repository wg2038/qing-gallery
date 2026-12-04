package io.github.wg2038.qinggallery.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget

object QingRoute {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val SETTINGS = "settings"
    const val LOCKED_VAULT = "locked_vault"
    const val PLACES_MAP = "places_map"

    const val VIEWER_ARG_ID = "mediaId"
    const val VIEWER_ARG_SCOPE = "scope"
    const val VIEWER_PATTERN = "viewer/{$VIEWER_ARG_ID}?scope={$VIEWER_ARG_SCOPE}"

    const val DETAIL_ARG_TARGET = "target"
    const val DETAIL_ARG_BUCKET = "bucketId"
    const val DETAIL_ARG_TITLE = "title"
    const val DETAIL_PATTERN = "collection/{$DETAIL_ARG_TARGET}/{$DETAIL_ARG_BUCKET}?title={$DETAIL_ARG_TITLE}"

    fun viewer(mediaId: Long, scope: String = "timeline"): String =
        "viewer/$mediaId?scope=${Uri.encode(scope)}"

    fun collectionDetail(target: CollectionTarget, bucketId: Long, title: String): String =
        "collection/${target.name}/$bucketId?title=${Uri.encode(title)}"
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope =
    staticCompositionLocalOf<SharedTransitionScope?> { null }

val LocalAnimatedVisibilityScope =
    staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.qingSharedMedia(
    mediaId: Long,
    enabled: Boolean = true,
): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val animatedScope = LocalAnimatedVisibilityScope.current
    if (!enabled || sharedScope == null || animatedScope == null) return this
    return with(sharedScope) {
        this@qingSharedMedia.sharedElement(
            sharedContentState = rememberSharedContentState(key = "media_$mediaId"),
            animatedVisibilityScope = animatedScope,
            boundsTransform = { _, _ -> QingMotionTokens.SharedBoundsSpring },
        )
    }
}
