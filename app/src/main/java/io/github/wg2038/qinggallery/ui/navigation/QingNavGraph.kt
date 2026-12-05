package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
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
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val navController = rememberNavController()
    val vaultMoveCoordinator = remember(appContainer) {
        VaultMoveCoordinator(
            appContext = context.applicationContext,
            securityStore = appContainer.securityPreferencesStore,
            vaultRepository = appContainer.lockedVaultRepository,
            mediaRepository = appContainer.mediaRepository,
            aiRepository = appContainer.aiRepository,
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
                val photosViewModel = remember {
                    PhotosViewModel(
                        appContext = context.applicationContext,
                        mediaRepository = appContainer.mediaRepository,
                        customAlbumRepository = appContainer.customAlbumRepository,
                        preferencesRepository = appContainer.preferencesRepository,
                        vaultMoveCoordinator = vaultMoveCoordinator,
                        dispatchers = appContainer.dispatchers,
                    )
                }
                val collectionsViewModel = remember {
                    CollectionsViewModel(
                        mediaRepository = appContainer.mediaRepository,
                        customAlbumRepository = appContainer.customAlbumRepository,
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
                    onOpenCustomAlbum = { album ->
                        navController.navigate(
                            QingRoute.collectionDetail(
                                target = CollectionTarget.CUSTOM_ALBUM,
                                bucketId = album.id,
                                title = album.name,
                            ),
                        )
                    },
                    onOpenLockedVault = { navController.navigate(QingRoute.LOCKED_VAULT) },
                    onOpenPlacesMap = { navController.navigate(QingRoute.PLACES_MAP) },
                    onOpenPeopleDirectory = { navController.navigate(QingToolboxRoute.PEOPLE_DIRECTORY) },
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
                    CollectionTarget.CUSTOM_ALBUM -> "custom_$bucketId"
                    else -> target.name
                }
                val detailViewModel = remember(target, bucketId) {
                    AlbumDetailViewModel(
                        target = target,
                        bucketId = bucketId,
                        initialTitle = title,
                        appContext = context.applicationContext,
                        mediaRepository = appContainer.mediaRepository,
                        customAlbumRepository = appContainer.customAlbumRepository,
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
                    isDocumentsCollection = target == CollectionTarget.QUICK_DOCUMENTS,
                    aiRepository = appContainer.aiRepository,
                    mediaRepository = appContainer.mediaRepository,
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
                exitTransition = { fadeOut(QingMotionTokens.effectsFast()) },
                popEnterTransition = { fadeIn(QingMotionTokens.effectsFast()) },
                popExitTransition = {
                    scaleOut(
                        targetScale = 0.92f,
                        animationSpec = QingMotionTokens.spatialNoBouncy(),
                    ) + fadeOut(QingMotionTokens.effectsFast())
                },
            ) { backStackEntry ->
                val mediaId = backStackEntry.arguments?.getLong(QingRoute.VIEWER_ARG_ID) ?: -1L
                val scope = backStackEntry.arguments?.getString(QingRoute.VIEWER_ARG_SCOPE) ?: "timeline"
                val viewerViewModel = remember(mediaId, scope) {
                    MediaViewerViewModel(
                        initialMediaId = mediaId,
                        sourceScope = scope,
                        appContext = context.applicationContext,
                        mediaRepository = appContainer.mediaRepository,
                        customAlbumRepository = appContainer.customAlbumRepository,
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
                    aiRepository = appContainer.aiRepository,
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
