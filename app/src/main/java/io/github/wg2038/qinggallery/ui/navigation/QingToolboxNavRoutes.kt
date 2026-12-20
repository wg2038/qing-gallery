@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.navigation

import android.content.ContentUris
import android.provider.MediaStore
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.LocalEarlyBackPopSuppressor
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackRouteContainer
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.editor.ImageEditorScreen
import io.github.wg2038.qinggallery.ui.editor.ImageEditorViewModel
import io.github.wg2038.qinggallery.ui.video.VideoEditorScreen
import io.github.wg2038.qinggallery.ui.video.VideoEditorViewModel

object QingToolboxRoute {
    private const val ARG_MEDIA_ID = "mediaId"

    const val IMAGE_EDITOR_PATTERN = "toolbox_editor?$ARG_MEDIA_ID={$ARG_MEDIA_ID}"
    const val VIDEO_EDITOR_PATTERN = "toolbox_video_editor?$ARG_MEDIA_ID={$ARG_MEDIA_ID}"

    fun imageEditor(mediaId: Long = -1L): String = "toolbox_editor?$ARG_MEDIA_ID=$mediaId"
    fun videoEditor(mediaId: Long = -1L): String = "toolbox_video_editor?$ARG_MEDIA_ID=$mediaId"
}

fun NavGraphBuilder.addCreationToolboxRoutes(
    navController: NavHostController,
    appContainer: QingAppContainer,
) {
    // No per-destination transitions: the editor `NavHost` in QingNavGraph owns them (effects
    // fade-in over the viewer on entry, predictive scale/fade pop-exit back onto it), so the
    // editor's first frames dissolve over the still-mounted viewer instead of the grid below.
    composable(
        route = QingToolboxRoute.IMAGE_EDITOR_PATTERN,
        arguments = listOf(navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }),
    ) { entry ->
        val mediaId = entry.arguments?.getLong("mediaId") ?: -1L
        val appCtx = LocalContext.current.applicationContext
        val vm = qingViewModel(key = "image_editor_$mediaId") {
            ImageEditorViewModel(
                initialMediaId = mediaId,
                appContext = appCtx,
                mediaRepository = appContainer.mediaRepository,
                dispatchers = appContainer.dispatchers,
            )
        }
        val earlyBackSuppressor = LocalEarlyBackPopSuppressor.current
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            ImageEditorScreen(
                viewModel = vm,
                initialPreviewUri = if (mediaId > 0L) {
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId)
                        .toString()
                } else {
                    null
                },
                onNavigateBack = { navController.popOverlaySafely() },
                onSavedExit = { navController.popOverlayWithoutReveal(earlyBackSuppressor, requireResumed = false) },
            )
        }
    }

    composable(
        route = QingToolboxRoute.VIDEO_EDITOR_PATTERN,
        arguments = listOf(navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }),
    ) { entry ->
        val mediaId = entry.arguments?.getLong("mediaId") ?: -1L
        val appCtx = LocalContext.current.applicationContext
        val vm = qingViewModel(key = "video_editor_$mediaId") {
            VideoEditorViewModel(
                initialMediaId = mediaId,
                appContext = appCtx,
                mediaRepository = appContainer.mediaRepository,
                dispatchers = appContainer.dispatchers,
            )
        }
        val earlyBackSuppressor = LocalEarlyBackPopSuppressor.current
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            VideoEditorScreen(
                viewModel = vm,
                onNavigateBack = { navController.popOverlaySafely() },
                onExportedExit = { navController.popOverlayWithoutReveal(earlyBackSuppressor, requireResumed = false) },
            )
        }
    }
}

internal fun NavHostController.popOverlayWithoutReveal(
    suppressReveal: ((Boolean) -> Unit)?,
    requireResumed: Boolean = false,
): Boolean {
    suppressReveal?.invoke(true)
    val popped = popOverlaySafely(requireResumed = requireResumed)
    if (!popped) {
        suppressReveal?.invoke(false)
    }
    return popped
}

internal fun quickCollectionTitleRes(type: QuickCollectionType): Int = when (type) {
    QuickCollectionType.FAVORITES -> R.string.collection_favorites
    QuickCollectionType.TRASH -> R.string.collection_trash
    QuickCollectionType.VIDEOS -> R.string.collection_videos
    QuickCollectionType.SCREENSHOTS -> R.string.collection_screenshots
    QuickCollectionType.GIFS -> R.string.collection_gifs
    QuickCollectionType.DOWNLOADS -> R.string.collection_downloads
}
