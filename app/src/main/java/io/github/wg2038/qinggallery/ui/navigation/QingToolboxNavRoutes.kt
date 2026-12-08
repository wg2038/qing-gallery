@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.navigation

import android.content.ContentUris
import android.provider.MediaStore
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackRouteContainer
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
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
    composable(
        route = QingToolboxRoute.IMAGE_EDITOR_PATTERN,
        arguments = listOf(navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }),
        // The editor paints its own full-bleed surface, so a quick fade reads faster than the
        // spatial spring that the gallery destinations use.
        enterTransition = { fadeIn(MotionScheme.expressive().defaultEffectsSpec()) },
        exitTransition = { fadeOut(MotionScheme.expressive().fastEffectsSpec()) },
        popEnterTransition = { fadeIn(MotionScheme.expressive().defaultEffectsSpec()) },
        popExitTransition = { fadeOut(MotionScheme.expressive().fastEffectsSpec()) },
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
        QingPredictiveBackRouteContainer {
            ImageEditorScreen(
                viewModel = vm,
                initialPreviewUri = if (mediaId > 0L) {
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId)
                        .toString()
                } else {
                    null
                },
                onNavigateBack = { navController.popBackStack() },
                onSavedExit = { navController.popBackStack() },
            )
        }
    }

    composable(
        route = QingToolboxRoute.VIDEO_EDITOR_PATTERN,
        arguments = listOf(navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }),
        enterTransition = { fadeIn(MotionScheme.expressive().defaultEffectsSpec()) },
        exitTransition = { fadeOut(MotionScheme.expressive().fastEffectsSpec()) },
        popEnterTransition = { fadeIn(MotionScheme.expressive().defaultEffectsSpec()) },
        popExitTransition = { fadeOut(MotionScheme.expressive().fastEffectsSpec()) },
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
        QingPredictiveBackRouteContainer {
            VideoEditorScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onExportedExit = { navController.popBackStack() },
            )
        }
    }
}

internal fun quickCollectionTitleRes(type: QuickCollectionType): Int = when (type) {
    QuickCollectionType.FAVORITES -> R.string.collection_favorites
    QuickCollectionType.TRASH -> R.string.collection_trash
    QuickCollectionType.VIDEOS -> R.string.collection_videos
    QuickCollectionType.SCREENSHOTS -> R.string.collection_screenshots
    QuickCollectionType.GIFS -> R.string.collection_gifs
    QuickCollectionType.DOWNLOADS -> R.string.collection_downloads
}
