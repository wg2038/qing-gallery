package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlin.math.roundToInt
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.collections.AlbumDetailScreen
import io.github.wg2038.qinggallery.ui.collections.AlbumDetailViewModel
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingScreen
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingViewModel
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.shell.QingMainShell
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerScreen
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerViewModel

/**
 * Root navigation graph using zero-overhead M3E container-scale & fade transitions
 * instead of global `SharedTransitionLayout` lookahead passes on large media grids.
 */
@Composable
fun QingNavGraph(
    appContainer: QingAppContainer,
    modifier: Modifier = Modifier,
    onAtRootDestinationChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val navController = rememberNavController()
    val latestOnAtRootChanged by rememberUpdatedState(onAtRootDestinationChanged)

    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            latestOnAtRootChanged(controller.previousBackStackEntry == null)
        }
        navController.addOnDestinationChangedListener(listener)
        latestOnAtRootChanged(navController.previousBackStackEntry == null)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
        }
    }

    val vaultMoveCoordinator = remember(appContainer) {
        VaultMoveCoordinator(
            appContext = context.applicationContext,
            securityStore = appContainer.securityPreferencesStore,
            vaultRepository = appContainer.lockedVaultRepository,
            mediaRepository = appContainer.mediaRepository,
        )
    }
    val initialSnapshot = remember { MediaPermissionChecker.readSnapshot(context) }
    val startDestination = remember(initialSnapshot) {
        if (initialSnapshot.canBrowseLibrary) QingRoute.MAIN else QingRoute.ONBOARDING
    }

    CompositionLocalProvider(
        LocalScrollThrottleController provides appContainer.scrollThrottleController,
    ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = modifier,
            enterTransition = {
                scaleIn(
                    initialScale = 0.96f,
                    transformOrigin = TransformOrigin.Center,
                    animationSpec = QingMotionTokens.navForwardSpatial(),
                ) + fadeIn(QingMotionTokens.navForwardFade())
            },
            exitTransition = {
                scaleOut(
                    targetScale = 0.96f,
                    transformOrigin = TransformOrigin.Center,
                    animationSpec = QingMotionTokens.navForwardSpatial(),
                ) + fadeOut(QingMotionTokens.navForwardFade())
            },
            popEnterTransition = { navPredictivePopEnterTransition() },
            popExitTransition = { navPredictivePopExitTransition() },
        ) {
            composable(QingRoute.ONBOARDING) {
                val viewModel = qingViewModel(key = QingRoute.ONBOARDING) {
                    PermissionOnboardingViewModel(
                        initialSnapshot = MediaPermissionChecker.readSnapshot(context),
                    )
                }
                PermissionOnboardingScreen(
                    viewModel = viewModel,
                    onNavigateToGallery = {
                        if (navController.currentDestination?.route == QingRoute.ONBOARDING) {
                            navController.navigate(QingRoute.MAIN) {
                                popUpTo(QingRoute.ONBOARDING) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                )
            }

            composable(QingRoute.MAIN) {
                val photosViewModel = qingViewModel(key = "${QingRoute.MAIN}_photos") {
                    PhotosViewModel(
                        appContext = context.applicationContext,
                        mediaRepository = appContainer.mediaRepository,
                        preferencesRepository = appContainer.preferencesRepository,
                        vaultMoveCoordinator = vaultMoveCoordinator,
                        dispatchers = appContainer.dispatchers,
                    )
                }
                val collectionsViewModel = qingViewModel(key = "${QingRoute.MAIN}_collections") {
                    CollectionsViewModel(
                        mediaRepository = appContainer.mediaRepository,
                        preferencesRepository = appContainer.preferencesRepository,
                        dispatchers = appContainer.dispatchers,
                    )
                }
                QingMainShell(
                    photosViewModel = photosViewModel,
                    collectionsViewModel = collectionsViewModel,
                    onOpenMediaViewer = { mediaId, scope ->
                        navController.navigate(QingRoute.viewer(mediaId, scope))
                    },
                    onOpenQuickCollection = { type ->
                        val title = resources.getString(quickCollectionTitleRes(type))
                        navController.navigate(
                            QingRoute.collectionDetail(
                                target = CollectionTarget.fromQuickType(type),
                                bucketId = -1L,
                                title = title,
                            ),
                        )
                    },
                    onOpenAlbumBucket = { bucket ->
                        navController.navigate(
                            QingRoute.collectionDetail(
                                target = CollectionTarget.BUCKET,
                                bucketId = bucket.bucketId,
                                title = bucket.bucketName,
                            ),
                        )
                    },
                    onOpenLockedVault = { navController.navigate(QingRoute.LOCKED_VAULT) },
                    onOpenPlacesMap = { navController.navigate(QingRoute.PLACES_MAP) },
                    onOpenImageEditor = { mediaId ->
                        navController.navigate(QingToolboxRoute.imageEditor(mediaId))
                    },
                    onOpenVideoEditor = { mediaId ->
                        navController.navigate(QingToolboxRoute.videoEditor(mediaId))
                    },
                    onOpenCollage = { ids -> navController.navigate(QingToolboxRoute.collage(ids)) },
                    onOpenLongStitch = { ids -> navController.navigate(QingToolboxRoute.stitch(ids)) },
                    onOpenCleaner = { navController.navigate(QingToolboxRoute.DUPLICATE_CLEANER) },
                    onOpenSearch = { navController.navigate(QingRoute.SEARCH) },
                    onOpenSettings = { navController.navigate(QingRoute.SETTINGS) },
                )
            }

            composable(
                route = QingRoute.DETAIL_PATTERN,
                arguments = listOf(
                    navArgument(QingRoute.DETAIL_ARG_TARGET) { type = NavType.StringType },
                    navArgument(QingRoute.DETAIL_ARG_BUCKET) { type = NavType.LongType },
                    navArgument(QingRoute.DETAIL_ARG_TITLE) {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                val targetName = entry.arguments?.getString(QingRoute.DETAIL_ARG_TARGET)
                    ?: CollectionTarget.BUCKET.name
                val target = CollectionTarget.entries.firstOrNull { it.name == targetName }
                    ?: CollectionTarget.BUCKET
                val bucketId = entry.arguments?.getLong(QingRoute.DETAIL_ARG_BUCKET) ?: -1L
                val title = entry.arguments?.getString(QingRoute.DETAIL_ARG_TITLE).orEmpty()
                val viewerScope = when (target) {
                    CollectionTarget.BUCKET -> "bucket_$bucketId"
                    else -> target.name
                }
                val detailViewModel = qingViewModel(
                    key = "album_detail_${target.name}_${bucketId}_$title",
                ) {
                    AlbumDetailViewModel(
                        target = target,
                        bucketId = bucketId,
                        initialTitle = title,
                        appContext = context.applicationContext,
                        mediaRepository = appContainer.mediaRepository,
                        preferencesRepository = appContainer.preferencesRepository,
                        vaultMoveCoordinator = vaultMoveCoordinator,
                        dispatchers = appContainer.dispatchers,
                    )
                }
                AlbumDetailScreen(
                    viewModel = detailViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenViewer = { mediaId ->
                        navController.navigate(QingRoute.viewer(mediaId, viewerScope))
                    },
                )
            }

            composable(
                route = QingRoute.VIEWER_PATTERN,
                arguments = listOf(
                    navArgument(QingRoute.VIEWER_ARG_ID) { type = NavType.LongType },
                    navArgument(QingRoute.VIEWER_ARG_SCOPE) {
                        type = NavType.StringType
                        defaultValue = "timeline"
                    },
                ),
                enterTransition = {
                    scaleIn(
                        initialScale = 0.92f,
                        animationSpec = QingMotionTokens.spatialNoBouncy(),
                    ) + fadeIn(QingMotionTokens.effectsFast())
                },
                exitTransition = {
                    scaleOut(
                        targetScale = 0.96f,
                        transformOrigin = TransformOrigin.Center,
                        animationSpec = QingMotionTokens.navForwardSpatial(),
                    ) + fadeOut(QingMotionTokens.navForwardFade())
                },
                popEnterTransition = { navPredictivePopEnterTransition() },
                popExitTransition = { viewerPredictivePopExitTransition() },
            ) { backStackEntry ->
                val mediaId = backStackEntry.arguments?.getLong(QingRoute.VIEWER_ARG_ID) ?: -1L
                val scope = backStackEntry.arguments?.getString(QingRoute.VIEWER_ARG_SCOPE) ?: "timeline"
                val viewerViewModel = qingViewModel(
                    key = "media_viewer_${mediaId}_$scope",
                ) {
                    MediaViewerViewModel(
                        initialMediaId = mediaId,
                        sourceScope = scope,
                        appContext = context.applicationContext,
                        mediaRepository = appContainer.mediaRepository,
                        preferencesRepository = appContainer.preferencesRepository,
                        exifResolver = appContainer.exifResolver,
                        motionPhotoExtractor = appContainer.motionPhotoExtractor,
                        vaultMoveCoordinator = vaultMoveCoordinator,
                        dispatchers = appContainer.dispatchers,
                    )
                }
                MediaViewerScreen(
                    viewModel = viewerViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onEditMedia = { targetId, mediaType ->
                        if (mediaType == MediaType.VIDEO) {
                            navController.navigate(QingToolboxRoute.videoEditor(targetId))
                        } else {
                            navController.navigate(QingToolboxRoute.imageEditor(targetId))
                        }
                    },
                )
            }

            addSecondaryDestinationRoutes(
                navController = navController,
                appContainer = appContainer,
                appContext = context.applicationContext,
                resources = resources,
            )

            addCreationToolboxRoutes(navController = navController, appContainer = appContainer)
        }
    }
}

private fun navPredictivePopEnterTransition(): EnterTransition =
    scaleIn(
        initialScale = 0.95f,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeIn(QingMotionTokens.navPredictiveFadeIn())

private fun navPredictivePopExitTransition(): ExitTransition =
    scaleOut(
        targetScale = 0.88f,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeOut(QingMotionTokens.navPredictiveFadeOut()) +
        slideOutHorizontally(animationSpec = QingMotionTokens.navPredictiveSpatial()) { fullWidth ->
            (fullWidth * 0.05f).roundToInt()
        }

private fun viewerPredictivePopExitTransition(): ExitTransition =
    scaleOut(
        targetScale = 0.85f,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeOut(QingMotionTokens.navPredictiveFadeOut())
