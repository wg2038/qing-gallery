@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.material3.MotionScheme
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavController
import androidx.navigation.NavHostController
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
import io.github.wg2038.qinggallery.ui.viewer.LocalViewerBoundsRegistry
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerScreen
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerViewModel
import io.github.wg2038.qinggallery.ui.viewer.ViewerSharedBoundsRegistry

private data class ViewerOverlaySession(
    val sessionId: Long,
    val mediaId: Long,
    val scope: String,
)

/**
 * Root navigation graph: a permanently mounted [QingMainShell] with the secondary pages in their own
 * `NavHost` stacked on top of it.
 *
 * Secondary destinations start on [QingRoute.OVERLAY_EMPTY], a transparent route that renders
 * nothing and owns no touch targets, so pushing Settings/Search/album detail never disposes the
 * shell's photo grids, never re-collects their flows and never drops a full-screen transition layer
 * over them on the way back. The [MediaViewerScreen] overlay still sits on top of everything, backed
 * by [ViewerSharedBoundsRegistry] so grids stay mounted without global `SharedTransitionLayout`
 * lookahead passes.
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

    val initialSnapshot = remember { MediaPermissionChecker.readSnapshot(context) }
    var hasCompletedOnboarding by rememberSaveable {
        mutableStateOf(initialSnapshot.canBrowseLibrary)
    }
    var isOverlayActive by remember { mutableStateOf(false) }
    val isAtRootDestination = !isOverlayActive && viewerSession == null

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
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            isOverlayActive = isOverlayRoute(destination.route)
        }
        navController.addOnDestinationChangedListener(listener)
        isOverlayActive = isOverlayRoute(navController.currentDestination?.route)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
        }
    }

    LaunchedEffect(isAtRootDestination) {
        latestOnAtRootChanged(isAtRootDestination)
    }

    CompositionLocalProvider(
        LocalScrollThrottleController provides appContainer.scrollThrottleController,
        LocalViewerBoundsRegistry provides boundsRegistry,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            Crossfade(
                targetState = hasCompletedOnboarding,
                animationSpec = MotionScheme.expressive().defaultEffectsSpec(),
                label = "onboarding_to_main",
            ) { completedOnboarding ->
                if (completedOnboarding) {
                    // Activity-scoped view models: the shell and its grids stay alive for the whole
                    // session, so opening a secondary page never recreates them.
                    val photosViewModel = qingViewModel(key = MAIN_PHOTOS_VIEW_MODEL_KEY) {
                        PhotosViewModel(
                            appContext = context.applicationContext,
                            mediaRepository = appContainer.mediaRepository,
                            preferencesRepository = appContainer.preferencesRepository,
                            dispatchers = appContainer.dispatchers,
                        )
                    }
                    val collectionsViewModel = qingViewModel(key = MAIN_COLLECTIONS_VIEW_MODEL_KEY) {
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
                        onOpenPlacesMap = { navController.navigate(QingRoute.PLACES_MAP) },
                        onOpenSearch = { navController.navigate(QingRoute.SEARCH) },
                        onOpenSettings = { navController.navigate(QingRoute.SETTINGS) },
                        isForeground = !isOverlayActive,
                        // Covered by a secondary page: drop it from the accessibility tree so
                        // TalkBack cannot reach the hidden grid.
                        modifier = if (isOverlayActive) {
                            Modifier.clearAndSetSemantics {}
                        } else {
                            Modifier
                        },
                    )
                } else {
                    val viewModel = qingViewModel(key = ONBOARDING_VIEW_MODEL_KEY) {
                        PermissionOnboardingViewModel(
                            initialSnapshot = MediaPermissionChecker.readSnapshot(context),
                        )
                    }
                    PermissionOnboardingScreen(
                        viewModel = viewModel,
                        onNavigateToGallery = { hasCompletedOnboarding = true },
                    )
                }
            }

            // Secondary pages. Each destination paints its own opaque surface above the shell, so
            // the shell keeps its state, scroll position and rendered tiles untouched.
            NavHost(
                navController = navController,
                startDestination = QingRoute.OVERLAY_EMPTY,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { overlayEnterTransition() },
                // The covered page keeps its pixels while the new one grows in above it: fading it
                // out would punch a hole straight through to the shell underneath.
                exitTransition = { ExitTransition.None },
                // The revealed page must exist from the first frame, otherwise the fade-out tail of
                // the leaving page exposes the shell (About -> back used to flash the Albums tab).
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { navPopDismissTransition() },
            ) {
                composable(
                    route = QingRoute.OVERLAY_EMPTY,
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    // Intentionally empty and fully transparent: no pixels, no touch targets.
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

            viewerSession?.let { session ->
                ViewerSessionOverlay(
                    session = session,
                    navController = navController,
                    appContainer = appContainer,
                    boundsRegistry = boundsRegistry,
                    onClose = { closedSessionId ->
                        if (viewerSession?.sessionId == closedSessionId) {
                            viewerSession = null
                        }
                    },
                    onDisposed = { disposedSessionId ->
                        // A newer session may already be showing the same grid: only the last one
                        // closing decides when the hidden thumbnail comes back.
                        if (viewerSession == null || viewerSession?.sessionId == disposedSessionId) {
                            boundsRegistry.hiddenMediaId = null
                        }
                    },
                )
            }
        }
    }
}

private const val ONBOARDING_VIEW_MODEL_KEY = "onboarding"
private const val MAIN_PHOTOS_VIEW_MODEL_KEY = "main_photos"
private const val MAIN_COLLECTIONS_VIEW_MODEL_KEY = "main_collections"

/**
 * The media viewer overlay. Route observation happens here, not at the graph root, so navigation
 * inside the secondary `NavHost` cannot recompose the shell or the rest of the graph.
 */
@Composable
private fun ViewerSessionOverlay(
    session: ViewerOverlaySession,
    navController: NavHostController,
    appContainer: QingAppContainer,
    boundsRegistry: ViewerSharedBoundsRegistry,
    onClose: (Long) -> Unit,
    onDisposed: (Long) -> Unit,
) {
    val context = LocalContext.current
    val viewerRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val isEditorOnTop = viewerRoute == QingToolboxRoute.IMAGE_EDITOR_PATTERN ||
        viewerRoute == QingToolboxRoute.VIDEO_EDITOR_PATTERN
    key(session.sessionId) {
        val viewerStoreOwner = remember {
            object : ViewModelStoreOwner {
                override val viewModelStore = ViewModelStore()
            }
        }
        DisposableEffect(viewerStoreOwner, session.sessionId) {
            onDispose {
                viewerStoreOwner.viewModelStore.clear()
                onDisposed(session.sessionId)
            }
        }
        // Entry count survives the editor detour: the second time this session composes the viewer is
        // already on screen, so the shared bounds replay is skipped. The holder is deliberately not
        // snapshot state, otherwise bumping it after the first frame would recompose with
        // `skipEnterAnimation = true` and cut the enter spring.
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
                onNavigateBack = { onClose(session.sessionId) },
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

/**
 * Overlay push: the page grows in slightly over the page (or shell) it covers. It stays opaque from
 * the first frame, so the surface underneath is never cross-faded through.
 */
private fun overlayEnterTransition(): EnterTransition =
    scaleIn(
        initialScale = 0.98f,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navForwardSpatial(),
    )

// Pop back to the shell (or to the previous secondary page) only animates the leaving surface: the
// revealed destination is already opaque underneath, exactly like a predictive back hand-off.
private fun navPopDismissTransition(): ExitTransition =
    scaleOut(
        targetScale = QingPredictiveBackDefaults.MIN_CARD_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeOut(QingMotionTokens.navPredictiveFadeOut())
