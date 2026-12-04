package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingScreen
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingViewModel
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.shell.QingMainShell

object QingRoute {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope =
    staticCompositionLocalOf<androidx.compose.animation.SharedTransitionScope?> { null }

/**
 * Root navigation graph wrapped inside a [SharedTransitionLayout] ready for
 * seamless grid <-> fullscreen shared-element transitions in Phase 3.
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

                composable(QingRoute.MAIN) {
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
                    )
                }
            }
        }
    }
}
