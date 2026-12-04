package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingScreen
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingViewModel
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.shell.QingMainShell
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerScreen
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerViewModel

object QingRoute {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val VIEWER_ARG_ID = "mediaId"
    const val VIEWER_PATTERN = "viewer/{$VIEWER_ARG_ID}"

    fun viewer(mediaId: Long): String = "viewer/$mediaId"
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

/**
 * Root navigation graph wrapped inside a [SharedTransitionLayout] supporting
 * smooth grid <-> fullscreen shared-element transitions.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun QingNavGraph(
    appContainer: QingAppContainer,
    themeConfig: QingThemeConfig,
    onThemeConfigChange: (QingThemeConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val initialSnapshot = remember { MediaPermissionChecker.readSnapshot(context) }
    val startDestination = remember(initialSnapshot) {
        if (initialSnapshot.canBrowseLibrary) QingRoute.MAIN else QingRoute.ONBOARDING
    }

    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = { fadeIn(QingMotionTokens.effectsDefault()) },
                exitTransition = { fadeOut(QingMotionTokens.effectsDefault()) },
                popEnterTransition = { fadeIn(QingMotionTokens.effectsDefault()) },
                popExitTransition = { fadeOut(QingMotionTokens.effectsDefault()) },
            ) {
                composable(QingRoute.ONBOARDING) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val viewModel = remember {
                            PermissionOnboardingViewModel(
                                initialSnapshot = MediaPermissionChecker.readSnapshot(context),
                            )
                        }
                        PermissionOnboardingScreen(
                            viewModel = viewModel,
                            onNavigateToGallery = {
                                navController.navigate(QingRoute.MAIN) {
                                    popUpTo(QingRoute.ONBOARDING) { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }
                }

                composable(QingRoute.MAIN) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val photosViewModel = remember {
                            PhotosViewModel(
                                appContext = context.applicationContext,
                                mediaRepository = appContainer.mediaRepository,
                                preferencesRepository = appContainer.preferencesRepository,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        QingMainShell(
                            photosViewModel = photosViewModel,
                            themeConfig = themeConfig,
                            onThemeConfigChange = onThemeConfigChange,
                            onOpenMediaViewer = { mediaId ->
                                navController.navigate(QingRoute.viewer(mediaId))
                            },
                        )
                    }
                }

                composable(
                    route = QingRoute.VIEWER_PATTERN,
                    arguments = listOf(
                        navArgument(QingRoute.VIEWER_ARG_ID) { type = NavType.LongType },
                    ),
                ) { backStackEntry ->
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val mediaId = backStackEntry.arguments?.getLong(QingRoute.VIEWER_ARG_ID) ?: -1L
                        val viewerViewModel = remember(mediaId) {
                            MediaViewerViewModel(
                                initialMediaId = mediaId,
                                appContext = context.applicationContext,
                                mediaRepository = appContainer.mediaRepository,
                                exifResolver = appContainer.exifResolver,
                            )
                        }
                        MediaViewerScreen(
                            viewModel = viewerViewModel,
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}
