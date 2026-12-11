@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.animation.Crossfade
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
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
import kotlinx.coroutines.flow.distinctUntilChanged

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
 * over them on the way back. The [MediaViewerScreen] overlay sits between the secondary `NavHost`
 * and a second, editor-only `NavHost` stacked above it, backed by [ViewerSharedBoundsRegistry] so
 * grids stay mounted without global `SharedTransitionLayout` lookahead passes. Keeping the viewer
 * mounted *under* the editor layer is what makes the editor's entry fade over the viewer instead of
 * over the grid below it, and lets a predictive back from the editor reveal the viewer (not the
 * album page underneath it) while the editor card is still shrinking.
 */
@Composable
fun QingNavGraph(
    appContainer: QingAppContainer,
    modifier: Modifier = Modifier,
    onAtRootDestinationChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val hasUpdateBadge by appContainer.hasUpdateBadge.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val navController = rememberNavController()
    // Editors live in their own `NavHost` above the viewer overlay (see the graph KDoc): a single
    // `NavHost` cannot render the viewer between the album page and the editor, because its pop
    // reveal always targets the destination below the editor in the same back stack.
    val editorNavController = rememberNavController()
    val latestOnAtRootChanged by rememberUpdatedState(onAtRootDestinationChanged)

    val boundsRegistry = remember { ViewerSharedBoundsRegistry() }
    val viewerSessionState = remember { mutableStateOf<ViewerOverlaySession?>(null) }
    var nextSessionId by remember { mutableLongStateOf(1L) }

    val initialSnapshot = remember { MediaPermissionChecker.readSnapshot(context) }
    var hasCompletedOnboarding by rememberSaveable {
        mutableStateOf(initialSnapshot.canBrowseLibrary)
    }
    var permissionResyncToken by remember { mutableLongStateOf(0L) }
    // Held as state and read only by the small scopes that need it. Painting a secondary page must
    // not recompose the shell or the graph root, and the shell must never rebuild its modifier
    // chain (that invalidated the whole grid layout on every push and pop).
    val overlayActiveState = remember { mutableStateOf(false) }

    LaunchedEffect(boundsRegistry) {
        snapshotFlow { viewerSessionState.value != null }
            .distinctUntilChanged()
            .collect { active -> boundsRegistry.isViewerActive = active }
    }

    val openViewer: (Long, String) -> Unit = { mediaId, scope ->
        // The tapped tile stays visible until the viewer has rendered its first hero frame (the
        // viewer hides it then). Hiding it here left a blank slot on screen for as long as the
        // library query took, which made the expansion look like an abrupt cut.
        viewerSessionState.value = ViewerOverlaySession(
            sessionId = nextSessionId++,
            mediaId = mediaId,
            scope = scope,
        )
    }

    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            overlayActiveState.value = isOverlayRoute(destination.route)
        }
        navController.addOnDestinationChangedListener(listener)
        overlayActiveState.value = isOverlayRoute(navController.currentDestination?.route)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
        }
    }

    // Root-destination reporting is a side channel for the lock overlay; observing it as a flow
    // keeps the read out of composition, so pushing or popping a page never recomposes the graph.
    LaunchedEffect(navController) {
        snapshotFlow { !overlayActiveState.value && viewerSessionState.value == null }
            .distinctUntilChanged()
            .collect { atRoot -> latestOnAtRootChanged(atRoot) }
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
                    // The gate reads the overlay flag in its own tiny scope: the shell itself only
                    // ever sees stable parameters, so covering it never recomposes the grids.
                    ShellOverlayGate(overlayActive = overlayActiveState) {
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
                            hasUpdateBadge = hasUpdateBadge,
                            onPermissionRevoked = {
                                viewerSessionState.value = null
                                if (isOverlayRoute(editorNavController.currentDestination?.route)) {
                                    editorNavController.popBackStack(
                                        QingRoute.OVERLAY_EMPTY,
                                        inclusive = false,
                                    )
                                }
                                if (isOverlayRoute(navController.currentDestination?.route)) {
                                    navController.popBackStack(
                                        QingRoute.OVERLAY_EMPTY,
                                        inclusive = false,
                                    )
                                }
                                hasCompletedOnboarding = false
                            },
                            permissionResyncToken = permissionResyncToken,
                            // A lambda, not a value: only the screens that care about foreground
                            // state re-read it, so the shell body is not recomposed for it.
                            isForeground = { !overlayActiveState.value },
                        )
                    }
                } else {
                    val viewModel = qingViewModel(key = ONBOARDING_VIEW_MODEL_KEY) {
                        PermissionOnboardingViewModel(
                            initialSnapshot = MediaPermissionChecker.readSnapshot(context),
                        )
                    }
                    PermissionOnboardingScreen(
                        viewModel = viewModel,
                        onNavigateToGallery = {
                            permissionResyncToken++
                            hasCompletedOnboarding = true
                        },
                    )
                }
            }

            // Secondary pages. Each destination paints its own opaque surface above the shell, so
            // the shell keeps its state, scroll position and rendered tiles untouched.
            val motionScheme = MaterialTheme.motionScheme
            NavHost(
                navController = navController,
                startDestination = QingRoute.OVERLAY_EMPTY,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { navForwardEnterTransition(motionScheme) },
                // The covered page stays fully opaque underneath while the incoming surface grows
                // over it (see navForwardEnterTransition): fading or shrinking it out would punch a
                // hole straight through to the shell underneath.
                exitTransition = { ExitTransition.None },
                // Predictive back reveals the page underneath: another secondary page scales in from
                // 110% with the official hand-off fade, while the transparent OVERLAY_EMPTY stays
                // invisible so the shell is simply uncovered without a black frame.
                popEnterTransition = {
                    if (targetState.isTransparentOverlayRoute()) {
                        EnterTransition.None
                    } else {
                        navPopRevealTransition()
                    }
                },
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
                            preferencesRepository = appContainer.preferencesRepository,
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
            }

            // Reading the session inside this host keeps opening or closing the viewer out of the
            // graph's recompose scope, so the secondary `NavHost` is never rebuilt for it.
            ViewerSessionHost(
                sessionState = viewerSessionState,
                editorNavController = editorNavController,
                appContainer = appContainer,
                boundsRegistry = boundsRegistry,
            )

            // Editor-only layer above the viewer. Its transparent start route lets the viewer show
            // through whenever no editor is open; pushing an editor fades its opaque surface in over
            // the still-mounted viewer, and a predictive back shrinks/fades it onto that same viewer
            // instead of the album grid the secondary `NavHost` would reveal.
            NavHost(
                navController = editorNavController,
                startDestination = QingRoute.OVERLAY_EMPTY,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(motionScheme.defaultEffectsSpec()) },
                exitTransition = { ExitTransition.None },
                popEnterTransition = {
                    if (targetState.isTransparentOverlayRoute()) {
                        EnterTransition.None
                    } else {
                        navPopRevealTransition()
                    }
                },
                popExitTransition = { navPopDismissTransition() },
            ) {
                composable(
                    route = QingRoute.OVERLAY_EMPTY,
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    // Intentionally empty and fully transparent: the viewer underneath owns the
                    // pixels and the touches while no editor is open.
                }
                addCreationToolboxRoutes(
                    navController = editorNavController,
                    appContainer = appContainer,
                )
            }
        }
    }
}

/**
 * Mounts (and unmounts) the media viewer overlay. Isolated so the session flag is only read here.
 */
@Composable
private fun ViewerSessionHost(
    sessionState: MutableState<ViewerOverlaySession?>,
    editorNavController: NavHostController,
    appContainer: QingAppContainer,
    boundsRegistry: ViewerSharedBoundsRegistry,
) {
    val session = sessionState.value ?: return
    ViewerSessionOverlay(
        session = session,
        editorNavController = editorNavController,
        appContainer = appContainer,
        boundsRegistry = boundsRegistry,
        onClose = { closedSessionId ->
            if (sessionState.value?.sessionId == closedSessionId) {
                sessionState.value = null
            }
        },
        onDisposed = { disposedSessionId ->
            // A newer session may already be showing the same grid: only the last one closing
            // decides when the hidden thumbnail comes back.
            val current = sessionState.value
            if (current == null || current.sessionId == disposedSessionId) {
                boundsRegistry.hiddenMediaId = null
            }
        },
    )
}

/**
 * Accessibility gate for the shell.
 *
 * Reads the overlay flag in its own recompose scope so the shell below only ever receives stable
 * arguments. When a secondary page covers it the shell content leaves the semantics tree (TalkBack
 * cannot reach the hidden grid); the modifier swap stays local to this wrapper.
 */
@Composable
private fun ShellOverlayGate(
    overlayActive: State<Boolean>,
    content: @Composable () -> Unit,
) {
    val hiddenByOverlay = overlayActive.value
    Box(
        modifier = if (hiddenByOverlay) {
            Modifier
                .fillMaxSize()
                .clearAndSetSemantics {}
        } else {
            Modifier.fillMaxSize()
        },
    ) {
        content()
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
    editorNavController: NavHostController,
    appContainer: QingAppContainer,
    boundsRegistry: ViewerSharedBoundsRegistry,
    onClose: (Long) -> Unit,
    onDisposed: (Long) -> Unit,
) {
    val context = LocalContext.current
    val editorRoute = editorNavController.currentBackStackEntryAsState().value?.destination?.route
    val isEditorOnTop = editorRoute == QingToolboxRoute.IMAGE_EDITOR_PATTERN ||
        editorRoute == QingToolboxRoute.VIDEO_EDITOR_PATTERN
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
            // The viewer is never unmounted for the editor detour: it stays composed underneath
            // the editor `NavHost`, so the editor cross-dissolves over the already-decoded photo
            // (no see-through to the grid, no empty-canvas flash while the editor decodes) and a
            // predictive back from the editor shrinks onto this exact surface, pager state intact.
            // While covered, its own back handling and playback are suspended (see
            // `isCoveredByEditor` in MediaViewerScreen) and it leaves the semantics tree, exactly
            // like the shell gate does under a secondary page.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isEditorOnTop) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                MediaViewerScreen(
                    viewModel = viewerViewModel,
                    skipEnterAnimation = false,
                    isCoveredByEditor = isEditorOnTop,
                    onNavigateBack = { onClose(session.sessionId) },
                    onEditMedia = { targetId, mediaType ->
                        if (mediaType == MediaType.VIDEO) {
                            editorNavController.navigate(QingToolboxRoute.videoEditor(targetId))
                        } else {
                            editorNavController.navigate(QingToolboxRoute.imageEditor(targetId))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * Forward push: the incoming surface grows from 94% *fully opaque* over the page it covers, which
 * reads as an M3E layer arriving instead of a hard cut. The spring comes from the theme's motion
 * scheme so the transition follows the same spatial physics as the rest of the UI.
 *
 * Deliberately no fade-in. Fading the incoming page in over a still-opaque covered page composites
 * two half-readable texts for the whole effects tween (the double-text ghost on About -> Licenses
 * and friends), while fading the covered page out instead would punch a hole through to the shell
 * underneath this `NavHost`. An opaque spatial-only entrance can do neither: the covered page is
 * only ever visible in the shrinking margin outside the incoming surface, never through it. This
 * mirrors [navPopRevealTransition], which keeps the revealed surface opaque for the same reason.
 */
private fun navForwardEnterTransition(motionScheme: MotionScheme): EnterTransition =
    scaleIn(
        initialScale = QingMotionTokens.NAV_FORWARD_ENTER_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = motionScheme.defaultSpatialSpec(),
    )

/**
 * Predictive back reveal: the page behind the leaving one scales `110% -> 100%` on the official
 * `(.1, .1, 0, 1)` curve.
 *
 * It deliberately does not fade in. Every secondary route here sits directly above
 * [QingRoute.OVERLAY_EMPTY], so while the leaving page fades out (fully by the 35% hand-off
 * threshold) an alpha-faded revealed page would expose the shell's photo grid through it - the
 * "flash of the Albums tab" this graph was built to avoid. Keeping the revealed surface opaque is
 * exactly the official intent: the two surfaces are never visible at the same time, the leaving one
 * dissolves onto an already solid page that is still settling into its final scale.
 */
private fun navPopRevealTransition(): EnterTransition =
    scaleIn(
        initialScale = QingMotionTokens.NAV_REVEAL_ENTER_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    )

// Pop back to the shell (or to the previous secondary page) only animates the leaving surface: the
// revealed destination is already opaque underneath, exactly like a predictive back hand-off.
private fun navPopDismissTransition(): ExitTransition =
    scaleOut(
        targetScale = QingPredictiveBackDefaults.MIN_CARD_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeOut(QingMotionTokens.navPredictiveFadeOut())

/** The transparent route that owns no pixels, and therefore never animates on the way back. */
private fun NavBackStackEntry?.isTransparentOverlayRoute(): Boolean =
    this?.destination?.route == QingRoute.OVERLAY_EMPTY
