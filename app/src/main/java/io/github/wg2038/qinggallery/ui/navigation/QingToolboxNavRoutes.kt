package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.cleaner.DuplicateCleanerScreen
import io.github.wg2038.qinggallery.ui.cleaner.DuplicateCleanerViewModel
import io.github.wg2038.qinggallery.ui.collage.CollageScreen
import io.github.wg2038.qinggallery.ui.collage.CollageViewModel
import io.github.wg2038.qinggallery.ui.editor.ImageEditorScreen
import io.github.wg2038.qinggallery.ui.editor.ImageEditorViewModel
import io.github.wg2038.qinggallery.ui.people.PeopleDirectoryScreen
import io.github.wg2038.qinggallery.ui.people.PeopleDirectoryViewModel
import io.github.wg2038.qinggallery.ui.people.PersonDetailScreen
import io.github.wg2038.qinggallery.ui.stitch.LongStitchScreen
import io.github.wg2038.qinggallery.ui.stitch.LongStitchViewModel
import io.github.wg2038.qinggallery.ui.video.VideoEditorScreen
import io.github.wg2038.qinggallery.ui.video.VideoEditorViewModel

object QingToolboxRoute {
    private const val ARG_MEDIA_ID = "mediaId"
    private const val ARG_IDS = "ids"

    const val IMAGE_EDITOR_PATTERN = "toolbox_editor?$ARG_MEDIA_ID={$ARG_MEDIA_ID}"
    const val VIDEO_EDITOR_PATTERN = "toolbox_video_editor?$ARG_MEDIA_ID={$ARG_MEDIA_ID}"
    const val COLLAGE_PATTERN = "toolbox_collage?$ARG_IDS={$ARG_IDS}"
    const val LONG_STITCH_PATTERN = "toolbox_stitch?$ARG_IDS={$ARG_IDS}"
    const val DUPLICATE_CLEANER = "toolbox_duplicate_cleaner"
    const val PEOPLE_DIRECTORY = "people_directory"
    const val PERSON_DETAIL_PATTERN = "people_detail/{clusterId}"

    fun imageEditor(mediaId: Long = -1L): String = "toolbox_editor?$ARG_MEDIA_ID=$mediaId"
    fun videoEditor(mediaId: Long = -1L): String = "toolbox_video_editor?$ARG_MEDIA_ID=$mediaId"
    fun collage(ids: List<Long> = emptyList()): String = "toolbox_collage?$ARG_IDS=${ids.joinToString(",")}"
    fun stitch(ids: List<Long> = emptyList()): String = "toolbox_stitch?$ARG_IDS=${ids.joinToString(",")}"
    fun personDetail(clusterId: Long): String = "people_detail/$clusterId"
}

fun NavGraphBuilder.addCreationToolboxRoutes(
    navController: NavHostController,
    appContainer: QingAppContainer,
) {
    composable(
        route = QingToolboxRoute.IMAGE_EDITOR_PATTERN,
        arguments = listOf(navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }),
    ) { entry ->
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val mediaId = entry.arguments?.getLong("mediaId") ?: -1L
            val appCtx = LocalContext.current.applicationContext
            val vm = remember(mediaId) {
                ImageEditorViewModel(
                    initialMediaId = mediaId,
                    appContext = appCtx,
                    mediaRepository = appContainer.mediaRepository,
                    dispatchers = appContainer.dispatchers,
                )
            }
            ImageEditorScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onSavedExit = { navController.popBackStack() },
            )
        }
    }

    composable(
        route = QingToolboxRoute.VIDEO_EDITOR_PATTERN,
        arguments = listOf(navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }),
    ) { entry ->
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val mediaId = entry.arguments?.getLong("mediaId") ?: -1L
            val appCtx = LocalContext.current.applicationContext
            val vm = remember(mediaId) {
                VideoEditorViewModel(
                    initialMediaId = mediaId,
                    appContext = appCtx,
                    mediaRepository = appContainer.mediaRepository,
                    dispatchers = appContainer.dispatchers,
                )
            }
            VideoEditorScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onExportedExit = { navController.popBackStack() },
            )
        }
    }

    composable(
        route = QingToolboxRoute.COLLAGE_PATTERN,
        arguments = listOf(navArgument("ids") { type = NavType.StringType; defaultValue = "" }),
    ) { entry ->
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val rawIds = entry.arguments?.getString("ids").orEmpty()
            val parsedIds = remember(rawIds) { parseIdList(rawIds) }
            val appCtx = LocalContext.current.applicationContext
            val vm = remember(rawIds) {
                CollageViewModel(
                    initialSelectedIds = parsedIds,
                    appContext = appCtx,
                    mediaRepository = appContainer.mediaRepository,
                    dispatchers = appContainer.dispatchers,
                )
            }
            CollageScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onSavedExit = { navController.popBackStack() },
            )
        }
    }

    composable(
        route = QingToolboxRoute.LONG_STITCH_PATTERN,
        arguments = listOf(navArgument("ids") { type = NavType.StringType; defaultValue = "" }),
    ) { entry ->
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val rawIds = entry.arguments?.getString("ids").orEmpty()
            val parsedIds = remember(rawIds) { parseIdList(rawIds) }
            val appCtx = LocalContext.current.applicationContext
            val vm = remember(rawIds) {
                LongStitchViewModel(
                    initialSelectedIds = parsedIds,
                    appContext = appCtx,
                    mediaRepository = appContainer.mediaRepository,
                    dispatchers = appContainer.dispatchers,
                )
            }
            LongStitchScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onSavedExit = { navController.popBackStack() },
            )
        }
    }

    composable(QingToolboxRoute.DUPLICATE_CLEANER) {
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val appCtx = LocalContext.current.applicationContext
            val vm = remember {
                DuplicateCleanerViewModel(
                    appContext = appCtx,
                    mediaRepository = appContainer.mediaRepository,
                    dispatchers = appContainer.dispatchers,
                )
            }
            DuplicateCleanerScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onOpenMediaViewer = { mediaId ->
                    navController.navigate(QingRoute.viewer(mediaId, "all"))
                },
            )
        }
    }

    composable(QingToolboxRoute.PEOPLE_DIRECTORY) {
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val vm = remember {
                PeopleDirectoryViewModel(aiRepository = appContainer.aiRepository)
            }
            PeopleDirectoryScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onOpenPersonDetail = { clusterId ->
                    navController.navigate(QingToolboxRoute.personDetail(clusterId))
                },
            )
        }
    }

    composable(
        route = QingToolboxRoute.PERSON_DETAIL_PATTERN,
        arguments = listOf(navArgument("clusterId") { type = NavType.LongType }),
    ) { entry ->
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val clusterId = entry.arguments?.getLong("clusterId") ?: -1L
            PersonDetailScreen(
                clusterId = clusterId,
                aiRepository = appContainer.aiRepository,
                onNavigateBack = { navController.popBackStack() },
                onOpenMediaViewer = { mediaId ->
                    navController.navigate(QingRoute.viewer(mediaId, "all"))
                },
            )
        }
    }
}

private fun parseIdList(raw: String): List<Long> =
    raw.split(",").mapNotNull { it.trim().toLongOrNull() }

internal fun quickCollectionTitleRes(type: QuickCollectionType): Int = when (type) {
    QuickCollectionType.FAVORITES -> R.string.collection_favorites
    QuickCollectionType.TRASH -> R.string.collection_trash
    QuickCollectionType.VIDEOS -> R.string.collection_videos
    QuickCollectionType.SCREENSHOTS -> R.string.collection_screenshots
    QuickCollectionType.GIFS -> R.string.collection_gifs
    QuickCollectionType.DOCUMENTS -> R.string.collection_documents
}
