package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackRouteContainer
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
import io.github.wg2038.qinggallery.ui.viewer.LocalViewerBoundsRegistry
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerScreen
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerViewModel
import io.github.wg2038.qinggallery.ui.viewer.ViewerSharedBoundsRegistry

/** Incoming surface start scale from the official full-screen predictive back motion spec. */
private const val NAV_PREDICTIVE_ENTER_SCALE = 1.10f

private data class ViewerOverlaySession(
    val sessionId: Long,
    val mediaId: Long,
    val scope: String,
)

/**
 * Root navigation graph using zero-overhead M3E container-scale & fade transitions
 * for pages and a top-level transparent overlay for [MediaViewerScreen] backed by
 * [ViewerSharedBoundsRegistry] so underlying media grids remain mounted without
 * global `SharedTransitionLayout` lookahead passes.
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

    val boundsRegistry = remember { ViewerSharedBoundsRegistry() }
    var viewerSession by remember { mutableStateOf<ViewerOverlaySession?>(null) }
    var nextSessionId by remember { mutableLongStateOf(1L) }
    var navAtRoot by remember { mutableStateOf(true) }

    SideEffect {
        boundsRegistry.isViewerActive = viewerSession != null
    }

    val openViewer: (Long, String) -> Unit = { mediaId, scope ->
        boundsRegistry.hiddenMediaId = mediaId
        viewerSession = ViewerOverlaySession(
            sessionId = nextSessionId++,
            mediaId = mediaId,
            scope = scope,
        )
    }

    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            navAtRoot = controller.previousBackStackEntry == null
        }
        navController.addOnDestinationChangedListener(listener)
        navAtRoot = navController.previousBackStackEntry == null
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
        }
    }

    LaunchedEffect(navAtRoot, viewerSession) {
        latestOnAtRootChanged(navAtRoot && viewerSession == null)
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
        LocalViewerBoundsRegistry provides boundsRegistry,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.fillMaxSize(),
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
                popEnterTransition = { navPopRevealTransition() },
                popExitTransition = { navPopDismissTransition() },
            ) {
                composable(
                    route = QingRoute.ONBOARDING,
                    exitTransition = {
                        fadeOut(animationSpec = QingMotionTokens.effectsDefault())
                    },
                ) {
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

                composable(
                    route = QingRoute.MAIN,
                    enterTransition = {
                        if (initialState.destination.route == QingRoute.ONBOARDING) {
                            fadeIn(animationSpec = QingMotionTokens.effectsDefault())
                        } else {
                            scaleIn(
                                initialScale = 0.96f,
                                transformOrigin = TransformOrigin.Center,
                                animationSpec = QingMotionTokens.navForwardSpatial(),
                            ) + fadeIn(QingMotionTokens.navForwardFade())
                        }
                    },
                ) {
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
                            observeLazily = true,
                        )
                    }
                    QingMainShell(
                        photosViewModel = photosViewModel,
                        collectionsViewModel = collectionsViewModel,
                        onOpenMediaViewer = { mediaId, scope ->
                            openViewer(mediaId, scope)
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
                        navArgument(QingRoute.DETAIL_ARG_PLACE_KEY) {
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
                    val placeKey = entry.arguments?.getString(QingRoute.DETAIL_ARG_PLACE_KEY).orEmpty()
                    val viewerScope = when (target) {
                        CollectionTarget.BUCKET -> "bucket_$bucketId"
                        CollectionTarget.PLACE -> "place_$placeKey"
                        else -> target.name
                    }
                    val detailViewModel = qingViewModel(
                        key = "album_detail_${target.name}_${bucketId}_${placeKey}_$title",
                    ) {
                        AlbumDetailViewModel(
                            target = target,
                            bucketId = bucketId,
                            initialTitle = title,
                            appContext = context.applicationContext,
                            mediaRepository = appContainer.mediaRepository,
                            vaultMoveCoordinator = vaultMoveCoordinator,
                            dispatchers = appContainer.dispatchers,
                            placeKey = placeKey,
                        )
                    }
                    QingPredictiveBackRouteContainer {
                        AlbumDetailScreen(
                            viewModel = detailViewModel,
                            onNavigateBack = { navController.popBackStack() },
                            onOpenViewer = { mediaId ->
                                openViewer(mediaId, viewerScope)
                            },
                        )
                    }
                }

                addSecondaryDestinationRoutes(
                    navController = navController,
                    appContainer = appContainer,
                    appContext = context.applicationContext,
                    resources = resources,
                    onOpenMediaViewer = openViewer,
                )

                addCreationToolboxRoutes(
                    navController = navController,
                    appContainer = appContainer,
                )
            }

            val viewerRoute = navController.currentBackStackEntryAsState().value?.destination?.route
            val isEditorOnTop = viewerRoute == QingToolboxRoute.IMAGE_EDITOR_PATTERN ||
                viewerRoute == QingToolboxRoute.VIDEO_EDITOR_PATTERN
            viewerSession?.let { session ->
                key(session.sessionId) {
                    val viewerStoreOwner = remember {
                        object : ViewModelStoreOwner {
                            override val viewModelStore = ViewModelStore()
                        }
                    }
                    DisposableEffect(viewerStoreOwner, session.sessionId) {
                        onDispose {
                            viewerStoreOwner.viewModelStore.clear()
                            if (viewerSession == null || viewerSession?.sessionId == session.sessionId) {
                                boundsRegistry.hiddenMediaId = null
                            }
                        }
                    }
                    // Entry count survives the editor detour: the second time this session composes
                    // the viewer is already on screen, so the shared bounds replay is skipped. The
                    // holder is deliberately not snapshot state, otherwise bumping it after the first
                    // frame would recompose with `skipEnterAnimation = true` and cut the enter spring.
                    val viewerEnterCount = remember { intArrayOf(0) }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides viewerStoreOwner) {
                        val viewerViewModel = qingViewModel(
                            key = "media_viewer_${session.sessionId}",
                        ) {
                            MediaViewerViewModel(
                                initialMediaId = session.mediaId,
                                sourceScope = session.scope,
                                appContext = context.applicationContext,
                                mediaRepository = appContainer.mediaRepository,
                                preferencesRepository = appContainer.preferencesRepository,
                                exifResolver = appContainer.exifResolver,
                                motionPhotoExtractor = appContainer.motionPhotoExtractor,
                                vaultMoveCoordinator = vaultMoveCoordinator,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        if (isEditorOnTop) {
                            return@CompositionLocalProvider
                        }
                        LaunchedEffect(Unit) { viewerEnterCount[0] += 1 }
                        MediaViewerScreen(
                            viewModel = viewerViewModel,
                            skipEnterAnimation = viewerEnterCount[0] > 0,
                            onNavigateBack = {
                                if (viewerSession?.sessionId == session.sessionId) {
                                    boundsRegistry.hiddenMediaId = null
                                    viewerSession = null
                                }
                            },
                            onEditMedia = { targetId, mediaType ->
                                if (mediaType == MediaType.VIDEO) {
                                    navController.navigate(QingToolboxRoute.videoEditor(targetId))
                                } else {
                                    navController.navigate(QingToolboxRoute.imageEditor(targetId))
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

// Official M3E full-screen surface predictive back spec: the incoming surface scales 110% -> 100%
// while the outgoing one scales 100% -> 90%, both driven by the (.1, .1, 0, 1) SystemUI curve. The
// fade handoff happens at 35% progress, so the two surfaces never show at the same time.
private fun navPopRevealTransition(): EnterTransition =
    scaleIn(
        initialScale = NAV_PREDICTIVE_ENTER_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeIn(QingMotionTokens.navPredictiveFadeIn())

private fun navPopDismissTransition(): ExitTransition =
    scaleOut(
        targetScale = QingPredictiveBackDefaults.MIN_CARD_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeOut(QingMotionTokens.navPredictiveFadeOut())
