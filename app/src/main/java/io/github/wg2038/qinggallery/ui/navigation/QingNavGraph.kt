@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.util.lerp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.LocalEarlyBackPopSuppressor
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.component.QingBackAwarePredictiveBackRouteContainer
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackRouteContainer
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.ui.components.QingM3eSnackbarHost
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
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
import io.github.wg2038.qinggallery.ui.viewer.sharePointerInputWithSiblings
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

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
    val viewerSessionState = rememberSaveable(stateSaver = ViewerOverlaySessionSaver) {
        mutableStateOf<ViewerOverlaySession?>(null)
    }
    var nextSessionId by rememberSaveable { mutableLongStateOf(1L) }

    val initialSnapshot = remember { MediaPermissionChecker.readSnapshot(context) }
    var hasCompletedOnboarding by rememberSaveable {
        mutableStateOf(initialSnapshot.canBrowseLibrary)
    }
    var permissionResyncToken by remember { mutableLongStateOf(0L) }
    // Held as state and read only by the small scopes that need it. Painting a secondary page must
    // not recompose the shell or the graph root, and the shell must never rebuild its modifier
    // chain (that invalidated the whole grid layout on every push and pop).
    val overlayActiveState = remember { mutableStateOf(false) }
    val editorOverlayActiveState = remember { mutableStateOf(false) }
    val shellRevealState = remember { OverlayRevealState() }
    val viewerRevealState = remember { OverlayRevealState() }

    val openViewer: (Long, String) -> Unit = { mediaId, scope ->
        // The tapped tile stays visible underneath the viewer for the whole session: the hero
        // expands over it and flies back onto the still-drawn slot, so no black hole opens in
        // the grid while dragging out.
        viewerSessionState.value = ViewerOverlaySession(
            sessionId = nextSessionId++,
            mediaId = mediaId,
            scope = scope,
        )
    }
    val overlayNavGate = remember { OverlayNavigationGate() }
    LaunchedEffect(navController) {
        navController.visibleEntries.collect { entries ->
            val atRoot = navController.currentBackStackEntry?.destination?.route ==
                QingRoute.OVERLAY_EMPTY
            val transitioningOut = atRoot && entries.any { isOverlayRoute(it.destination.route) }
            overlayNavGate.transitionBusy = transitioningOut
            if (!transitioningOut) {
                val pending = overlayNavGate.pendingRoute
                overlayNavGate.pendingRoute = null
                if (pending != null &&
                    navController.currentBackStackEntry?.destination?.route == QingRoute.OVERLAY_EMPTY
                ) {
                    navController.navigateSingleTop(pending)
                }
            }
        }
    }

    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            val isOverlay = isOverlayRoute(destination.route)
            overlayActiveState.value = isOverlay
            if (isOverlay) {
                shellRevealState.suppressNextReveal = false
            }
        }
        navController.addOnDestinationChangedListener(listener)
        overlayActiveState.value = isOverlayRoute(navController.currentDestination?.route)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
        }
    }

    DisposableEffect(editorNavController) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            val isOverlay = isOverlayRoute(destination.route)
            editorOverlayActiveState.value = isOverlay
            if (isOverlay) {
                viewerRevealState.suppressNextReveal = false
            }
        }
        editorNavController.addOnDestinationChangedListener(listener)
        editorOverlayActiveState.value = isOverlayRoute(editorNavController.currentDestination?.route)
        onDispose {
            editorNavController.removeOnDestinationChangedListener(listener)
        }
    }

    // Root-destination reporting is a side channel for the lock overlay; observing it as a flow
    // keeps the read out of composition, so pushing or popping a page never recomposes the graph.
    LaunchedEffect(navController, editorNavController) {
        snapshotFlow {
            !overlayActiveState.value &&
                viewerSessionState.value == null &&
                !editorOverlayActiveState.value
        }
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
                    ShellOverlayGate(
                        overlayActive = overlayActiveState,
                        revealState = shellRevealState,
                    ) {
                        QingMainShell(
                            photosViewModel = photosViewModel,
                            collectionsViewModel = collectionsViewModel,
                            onOpenMediaViewer = { mediaId, scope ->
                                openViewer(mediaId, scope)
                            },
                            onOpenQuickCollection = { type ->
                                val title = resources.getString(quickCollectionTitleRes(type))
                                navController.navigateSingleTop(
                                    QingRoute.collectionDetail(
                                        target = CollectionTarget.fromQuickType(type),
                                        bucketId = -1L,
                                        title = title,
                                    ),
                                )
                            },
                            onOpenAlbumBucket = { bucket ->
                                val route = QingRoute.collectionDetail(
                                    target = CollectionTarget.BUCKET,
                                    bucketId = bucket.bucketId,
                                    title = bucket.bucketName,
                                )
                                if (overlayNavGate.transitionBusy) {
                                    overlayNavGate.pendingRoute = route
                                } else {
                                    navController.navigateSingleTop(route)
                                }
                            },
                            onOpenPlacesMap = { navController.navigateSingleTop(QingRoute.PLACES_MAP) },
                            onOpenSearch = { navController.navigateSingleTop(QingRoute.SEARCH) },
                            onOpenSettings = { navController.navigateSingleTop(QingRoute.SETTINGS) },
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
                            isForeground = {
                                !overlayActiveState.value &&
                                    viewerSessionState.value == null &&
                                    !editorOverlayActiveState.value
                            },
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
                            ReverseGeocodeWorker.enqueueIncremental(context.applicationContext)
                        },
                    )
                }
            }

            // Secondary pages. Each destination paints its own opaque surface above the shell, so
            // the shell keeps its state, scroll position and rendered tiles untouched.
            // When two non-transparent secondary routes hand off at the 35% threshold, this
            // isolated backdrop covers the shell so neither screen ghost-overlaps nor flashes
            // through to the shell while both surfaces are faded out.
            SecondaryNavBackdrop(navController = navController)
            val motionScheme = MaterialTheme.motionScheme
            CompositionLocalProvider(
                LocalEarlyBackPopSuppressor provides { suppress ->
                    shellRevealState.suppressNextReveal = suppress &&
                        navController.previousBackStackEntry?.destination?.route == QingRoute.OVERLAY_EMPTY
                },
            ) {
            NavHost(
                navController = navController,
                startDestination = QingRoute.OVERLAY_EMPTY,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { navForwardEnterTransition() },
                // The covered page stays fully opaque underneath while the incoming surface grows
                // over it (see navForwardEnterTransition): fading or shrinking it out would punch a
                // hole straight through to the shell underneath.
                exitTransition = { ExitTransition.None },
                // Official Full-Screen Surface predictive back (1:1): leaving screen scales
                // 100% -> 90% and fades out at 35%; revealed screen scales 110% -> 100% and fades
                // in starting at 35% (including QingMainShell via ShellOverlayGate when returning
                // to OVERLAY_EMPTY).
                popEnterTransition = {
                    if (targetState.isTransparentOverlayRoute()) {
                        EnterTransition.None
                    } else {
                        navPopRevealTransition()
                    }
                },
                popExitTransition = { navPopDismissTransition() },
                predictivePopEnterTransition = {
                    if (targetState.isTransparentOverlayRoute()) {
                        EnterTransition.None
                    } else {
                        navPopRevealTransition()
                    }
                },
                predictivePopExitTransition = { navPopDismissTransition() },
            ) {
                composable(
                    route = QingRoute.OVERLAY_EMPTY,
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    // Intentionally empty and fully transparent: no pixels, no touch targets.
                    // While popping back from a secondary page, syncs the 110% -> 100% scale and
                    // 35% fade-in onto ShellOverlayGate so returning to Photos/Albums matches
                    // returning between secondary pages 1:1.
                    SyncOverlayReveal(revealState = shellRevealState)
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
                        navArgument(QingRoute.DETAIL_ARG_SCOPE_KEY) {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                        navArgument(QingRoute.DETAIL_ARG_IDS) {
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
                    val scopeKey = entry.arguments?.getString(QingRoute.DETAIL_ARG_SCOPE_KEY).orEmpty()
                    val rawIds = entry.arguments?.getString(QingRoute.DETAIL_ARG_IDS).orEmpty()
                    val parsedIds = rawIds
                        .split(',')
                        .mapNotNull { it.trim().toLongOrNull() }
                    val registryMemoryIds = if (scopeKey.isNotBlank()) {
                        appContainer.memoryScopeRegistry.get(scopeKey)?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                    val memoryIds = registryMemoryIds ?: parsedIds
                    LaunchedEffect(target, scopeKey, rawIds) {
                        if (target == CollectionTarget.MEMORY_IDS &&
                            scopeKey.isNotBlank() &&
                            appContainer.memoryScopeRegistry.get(scopeKey).isNullOrEmpty() &&
                            parsedIds.isNotEmpty()
                        ) {
                            // Memory scopes are process-local; restore the route-backed ids after
                            // process death or registry eviction so the viewer never opens empty.
                            appContainer.memoryScopeRegistry.register(parsedIds, scopeKey)
                        }
                    }
                    fun resolveDetailViewerScope(): String = when (target) {
                        CollectionTarget.BUCKET -> "bucket_$bucketId"
                        CollectionTarget.PLACE -> "place_$placeKey"
                        CollectionTarget.MEMORY_IDS -> {
                            val registered = if (scopeKey.isNotBlank()) {
                                appContainer.memoryScopeRegistry.get(scopeKey)
                                    ?.takeIf { it.isNotEmpty() }
                            } else {
                                null
                            }
                            when {
                                registered != null -> "scope_$scopeKey"
                                memoryIds.isNotEmpty() -> "ids_${memoryIds.joinToString(",")}"
                                else -> "all"
                            }
                        }
                        else -> target.name
                    }
                    val detailViewModel = qingViewModel(
                        key = "album_detail_${target.name}_${bucketId}_${placeKey}_${scopeKey}_${rawIds.hashCode()}_$title",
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
                            memoryIds = memoryIds,
                        )
                    }
                    QingBackAwarePredictiveBackRouteContainer(
                        onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
                    ) { requestBack ->
                        AlbumDetailScreen(
                            viewModel = detailViewModel,
                            onNavigateBack = requestBack,
                            onOpenViewer = { mediaId ->
                                openViewer(mediaId, resolveDetailViewerScope())
                            },
                        )
                    }
                }

                composable(
                    route = QingRoute.SEARCH_QUERY_PATTERN,
                    arguments = listOf(
                        navArgument(QingRoute.SEARCH_QUERY_ARG_QUERY) { type = NavType.StringType },
                        navArgument(QingRoute.SEARCH_QUERY_ARG_TITLE) {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                    ),
                ) { entry ->
                    val query = entry.arguments?.getString(QingRoute.SEARCH_QUERY_ARG_QUERY).orEmpty()
                    val title = entry.arguments?.getString(QingRoute.SEARCH_QUERY_ARG_TITLE).orEmpty()
                    val detailViewModel = qingViewModel(
                        key = "album_detail_SEARCH_QUERY_${query}_$title",
                    ) {
                        AlbumDetailViewModel(
                            target = CollectionTarget.SEARCH_QUERY,
                            bucketId = -1L,
                            initialTitle = title.ifBlank { query },
                            appContext = context.applicationContext,
                            mediaRepository = appContainer.mediaRepository,
                            preferencesRepository = appContainer.preferencesRepository,
                            dispatchers = appContainer.dispatchers,
                            searchQuery = query,
                        )
                    }
                    QingBackAwarePredictiveBackRouteContainer(
                        onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
                    ) { requestBack ->
                        AlbumDetailScreen(
                            viewModel = detailViewModel,
                            onNavigateBack = requestBack,
                            onOpenViewer = { mediaId ->
                                val resultIds = detailViewModel.uiState.value.items.map { it.id }
                                val scope = if (resultIds.isNotEmpty()) {
                                    val scopeKey = appContainer.memoryScopeRegistry.register(
                                        ids = resultIds,
                                        key = "search_${entry.id}",
                                    )
                                    "scope_$scopeKey"
                                } else {
                                    "ids_$mediaId"
                                }
                                openViewer(mediaId, scope)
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
            }

            // Reading the session inside this host keeps opening or closing the viewer out of the
            // graph's recompose scope, so the secondary `NavHost` is never rebuilt for it.
            // The viewer (and the editor layer above it) must stay strictly above the shell's
            // floating bottom bar: explicit zIndex keeps the whole viewer surface on top of the
            // shell's own graphics layers mid drag-out, so the bar can never paint over the photo.
            // No elevation here — a shadowElevation on a fullscreen layer casts a visible shadow
            // band around the screen edges.
            val hoistedTrashUndoSnackbarHost = remember { SnackbarHostState() }
            val hoistedUndoScope = rememberCoroutineScope()
            var pendingHoistedUndoIds by remember { mutableStateOf<List<Long>>(emptyList()) }
            val hoistedUndoLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult(),
            ) { result ->
                val ids = pendingHoistedUndoIds
                pendingHoistedUndoIds = emptyList()
                if (result.resultCode == Activity.RESULT_OK && ids.isNotEmpty()) {
                    hoistedUndoScope.launch {
                        appContainer.mediaRepository.applyTrashedState(ids, isTrashed = false)
                        appContainer.mediaRepository.syncWithMediaStore(forceFullScan = false)
                    }
                }
            }
            val showClosingTrashUndo: (List<MediaItem>) -> Unit = { trashedItems ->
                if (trashedItems.isNotEmpty()) {
                    hoistedUndoScope.launch {
                        hoistedTrashUndoSnackbarHost.currentSnackbarData?.dismiss()
                        val result = hoistedTrashUndoSnackbarHost.showSnackbar(
                            message = resources.getString(R.string.msg_moved_to_trash),
                            actionLabel = resources.getString(R.string.action_undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            val appCtx = context.applicationContext
                            val uris = trashedItems.map { it.contentUri.toUri() }
                            val failedUris = if (SystemMediaRequests.canManageMedia(appCtx)) {
                                withContext(appContainer.dispatchers.io) {
                                    SystemMediaRequests.tryDirectTrashFailedUris(
                                        context = appCtx,
                                        uris = uris,
                                        isTrashed = false,
                                    )
                                }
                            } else {
                                uris
                            }
                            val failedSet = failedUris.toSet()
                            val succeededIds = trashedItems
                                .filter { it.contentUri.toUri() !in failedSet }
                                .map { it.id }
                            if (succeededIds.isNotEmpty()) {
                                appContainer.mediaRepository.applyTrashedState(succeededIds, isTrashed = false)
                                appContainer.mediaRepository.syncWithMediaStore(forceFullScan = false)
                            }
                            if (failedUris.isNotEmpty()) {
                                val failedIds = trashedItems
                                    .filter { it.contentUri.toUri() in failedSet }
                                    .map { it.id }
                                val intentSender = SystemMediaRequests.createTrashIntentSender(
                                    context = appCtx,
                                    uris = failedUris,
                                    isTrashed = false,
                                )
                                if (intentSender != null && failedIds.isNotEmpty()) {
                                    pendingHoistedUndoIds = failedIds
                                    runCatching {
                                        hoistedUndoLauncher.launch(
                                            IntentSenderRequest.Builder(intentSender).build(),
                                        )
                                    }.onFailure {
                                        pendingHoistedUndoIds = emptyList()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ViewerSessionHost(
                sessionState = viewerSessionState,
                editorNavController = editorNavController,
                appContainer = appContainer,
                boundsRegistry = boundsRegistry,
                revealState = viewerRevealState,
                memoryScopeRegistry = appContainer.memoryScopeRegistry,
                onShowClosingTrashUndo = showClosingTrashUndo,
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f),
            )

            QingM3eSnackbarHost(
                hostState = hoistedTrashUndoSnackbarHost,
                bottomClearance = 88.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2.5f)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp),
            )

            // Editor-only layer above the viewer. Its transparent start route lets the viewer show
            // through whenever no editor is open; pushing an editor fades its opaque surface in over
            // the still-mounted viewer, and a predictive back runs the exact same 1:1 Full-Screen
            // Surface transition back onto that viewer.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(3f),
            ) {
                SecondaryNavBackdrop(navController = editorNavController)
                CompositionLocalProvider(
                    LocalEarlyBackPopSuppressor provides { suppress ->
                        viewerRevealState.suppressNextReveal = suppress &&
                            editorNavController.previousBackStackEntry?.destination?.route == QingRoute.OVERLAY_EMPTY
                    },
                ) {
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
                    predictivePopEnterTransition = {
                        if (targetState.isTransparentOverlayRoute()) {
                            EnterTransition.None
                        } else {
                            navPopRevealTransition()
                        }
                    },
                    predictivePopExitTransition = { navPopDismissTransition() },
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
                        SyncOverlayReveal(revealState = viewerRevealState)
                    }
                    addCreationToolboxRoutes(
                        navController = editorNavController,
                        appContainer = appContainer,
                    )
                }
                }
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
    revealState: OverlayRevealState,
    memoryScopeRegistry: io.github.wg2038.qinggallery.domain.usecase.MemoryScopeRegistry,
    modifier: Modifier = Modifier,
    onShowClosingTrashUndo: (List<MediaItem>) -> Unit = {},
) {
    val session = sessionState.value ?: return
    var isClosing by remember(session.sessionId) { mutableStateOf(false) }
    var closingInterrupted by remember(session.sessionId) { mutableStateOf(false) }
    val closeSession = {
        if (sessionState.value?.sessionId == session.sessionId) {
            sessionState.value = null
        }
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (isClosing) {
                    // While the hero return runs, the first new pointer down on the gallery hands
                    // control back immediately: hide the return layer (keeping it composed so the
                    // active grid gesture is not cancelled) and close the session once that gesture
                    // lifts. Natural animation completion is suppressed once interrupted.
                    Modifier.sharePointerInputWithSiblings(
                        onPointerDown = { closingInterrupted = true },
                        onPointerUp = {
                            if (closingInterrupted) closeSession()
                        },
                    )
                } else {
                    Modifier
                },
            )
            .drawBehind {
                if (revealState.activeAlphaProvider != null) {
                    drawRect(Color.Black)
                }
            },
    ) {
        ViewerSessionOverlay(
            session = session,
            editorNavController = editorNavController,
            appContainer = appContainer,
            boundsRegistry = boundsRegistry,
            revealState = revealState,
            memoryScopeRegistry = memoryScopeRegistry,
            onShowClosingTrashUndo = onShowClosingTrashUndo,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (closingInterrupted) 0f else 1f },
            onClosingChanged = { isClosing = it },
            onDisplayedMediaChanged = { mediaId ->
                val current = sessionState.value
                if (current != null &&
                    current.sessionId == session.sessionId &&
                    current.mediaId != mediaId
                ) {
                    sessionState.value = current.copy(mediaId = mediaId)
                }
            },
            onClose = { closedSessionId ->
                if (!closingInterrupted && sessionState.value?.sessionId == closedSessionId) {
                    sessionState.value = null
                }
            },
        )
    }
}

/**
 * Accessibility and predictive-back reveal gate for the shell.
 *
 * Reads the overlay flag in its own recompose scope so the shell below only ever receives stable
 * arguments. When a secondary page covers it the shell content leaves the semantics tree (TalkBack
 * cannot reach the hidden grid), and when popping back to `OVERLAY_EMPTY` its `graphicsLayer`
 * applies the 1:1 full-screen surface reveal (`110% -> 100%` scale + 35% fade-in) without
 * recomposing the shell.
 */
@Composable
private fun ShellOverlayGate(
    overlayActive: State<Boolean>,
    revealState: OverlayRevealState,
    content: @Composable () -> Unit,
) {
    val hiddenByOverlay = overlayActive.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val scaleProgress = revealState.activeScaleProvider?.invoke()
                val revealAlpha = revealState.activeAlphaProvider?.invoke()
                if (scaleProgress != null && revealAlpha != null) {
                    val s = lerp(QingMotionTokens.NAV_REVEAL_ENTER_SCALE, 1f, scaleProgress)
                    scaleX = s
                    scaleY = s
                    alpha = revealAlpha.coerceIn(0f, 1f)
                } else {
                    scaleX = 1f
                    scaleY = 1f
                    alpha = 1f
                }
            }
            .then(if (hiddenByOverlay) Modifier.clearAndSetSemantics {} else Modifier),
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
    revealState: OverlayRevealState,
    memoryScopeRegistry: io.github.wg2038.qinggallery.domain.usecase.MemoryScopeRegistry,
    onClose: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onShowClosingTrashUndo: (List<MediaItem>) -> Unit = {},
    onClosingChanged: (Boolean) -> Unit = {},
    onDisplayedMediaChanged: (Long) -> Unit = {},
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
                    memoryScopeRegistry = memoryScopeRegistry,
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
                modifier = modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val scaleProgress = revealState.activeScaleProvider?.invoke()
                        val revealAlpha = revealState.activeAlphaProvider?.invoke()
                        if (scaleProgress != null && revealAlpha != null) {
                            val s = lerp(QingMotionTokens.NAV_REVEAL_ENTER_SCALE, 1f, scaleProgress)
                            scaleX = s
                            scaleY = s
                            alpha = revealAlpha.coerceIn(0f, 1f)
                        } else {
                            scaleX = 1f
                            scaleY = 1f
                            alpha = 1f
                        }
                    }
                    .then(if (isEditorOnTop) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                MediaViewerScreen(
                    viewModel = viewerViewModel,
                    skipEnterAnimation = false,
                    isCoveredByEditor = isEditorOnTop,
                    onClosingChanged = onClosingChanged,
                    onDisplayedMediaChanged = onDisplayedMediaChanged,
                    onNavigateBack = { onClose(session.sessionId) },
                    onEditMedia = { targetId, mediaType ->
                        if (mediaType == MediaType.VIDEO) {
                            editorNavController.navigateSingleTop(QingToolboxRoute.videoEditor(targetId))
                        } else {
                            editorNavController.navigateSingleTop(QingToolboxRoute.imageEditor(targetId))
                        }
                    },
                    onShowClosingTrashUndo = onShowClosingTrashUndo,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * Forward push: the incoming surface slides in gently from 6% screen width, scales from 97%
 * without overshoot on the emphasized-decelerate curve, and fades in quickly (140ms) over the
 * still-opaque covered page so the transition feels soft without lingering double-text ghosting.
 *
 * The covered page keeps [ExitTransition.None] so fading it out never punches a hole through to
 * the shell underneath this `NavHost`.
 */
private fun navForwardEnterTransition(): EnterTransition =
    slideInHorizontally(
        initialOffsetX = { fullWidth -> (fullWidth * QingMotionTokens.NAV_FORWARD_SLIDE_FRACTION).roundToInt() },
        animationSpec = QingMotionTokens.navForwardEnterSpatial(),
    ) + scaleIn(
        initialScale = QingMotionTokens.NAV_FORWARD_ENTER_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navForwardEnterSpatial(),
    ) + fadeIn(
        animationSpec = QingMotionTokens.navForwardFadeIn(),
    )

/**
 * Official Full-Screen Surface predictive back reveal: scales `110% -> 100%` on `(.1, .1, 0, 1)`
 * and fades `0% -> 100%` starting at the 35% hand-off threshold.
 */
private fun navPopRevealTransition(): EnterTransition =
    scaleIn(
        initialScale = QingMotionTokens.NAV_REVEAL_ENTER_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeIn(
        animationSpec = QingMotionTokens.navPredictiveFadeIn(),
    )

/**
 * Official Full-Screen Surface predictive back exit: scales `100% -> 90%` on `(.1, .1, 0, 1)`
 * and fades `100% -> 0%` at the 35% hand-off threshold.
 */
private fun navPopDismissTransition(): ExitTransition =
    scaleOut(
        targetScale = QingPredictiveBackDefaults.MIN_CARD_SCALE,
        transformOrigin = TransformOrigin.Center,
        animationSpec = QingMotionTokens.navPredictiveSpatial(),
    ) + fadeOut(QingMotionTokens.navPredictiveFadeOut())

private class OverlayNavigationGate {
    var transitionBusy: Boolean = false
    var pendingRoute: String? = null
}

@Stable
internal class OverlayRevealState {
    var activeScaleProvider by mutableStateOf<(() -> Float)?>(null)
    var activeAlphaProvider by mutableStateOf<(() -> Float)?>(null)
    var suppressNextReveal: Boolean = false
}

internal fun syncOverlayRevealState(
    revealState: OverlayRevealState,
    isPopReveal: Boolean,
    wasSuppressedForTransition: Boolean,
    scaleProvider: () -> Float,
    alphaProvider: () -> Float,
): Boolean {
    if (!isPopReveal) {
        revealState.activeScaleProvider = null
        revealState.activeAlphaProvider = null
        return false
    }
    val suppressed = if (!wasSuppressedForTransition && revealState.suppressNextReveal) {
        revealState.suppressNextReveal = false
        true
    } else {
        wasSuppressedForTransition
    }
    if (suppressed) {
        revealState.activeScaleProvider = null
        revealState.activeAlphaProvider = null
    } else {
        revealState.activeScaleProvider = scaleProvider
        revealState.activeAlphaProvider = alphaProvider
    }
    return suppressed
}

@Composable
private fun AnimatedVisibilityScope.SyncOverlayReveal(revealState: OverlayRevealState) {
    val isPopReveal = transition.currentState == EnterExitState.PreEnter &&
        transition.targetState == EnterExitState.Visible
    var suppressedForCurrentTransition by remember { mutableStateOf(false) }
    val scaleProgressState = transition.animateFloat(
        transitionSpec = { QingMotionTokens.navPredictiveSpatial() },
        label = "overlay_reveal_scale",
    ) { state ->
        if (state == EnterExitState.PreEnter) 0f else 1f
    }
    val revealAlphaState = transition.animateFloat(
        transitionSpec = { QingMotionTokens.navPredictiveFadeIn() },
        label = "overlay_reveal_alpha",
    ) { state ->
        if (state == EnterExitState.PreEnter) 0f else 1f
    }

    SideEffect {
        suppressedForCurrentTransition = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = isPopReveal,
            wasSuppressedForTransition = suppressedForCurrentTransition,
            scaleProvider = { scaleProgressState.value },
            alphaProvider = { revealAlphaState.value },
        )
    }

    DisposableEffect(revealState) {
        onDispose {
            revealState.activeScaleProvider = null
            revealState.activeAlphaProvider = null
        }
    }
}

/**
 * Isolated opaque surface backdrop behind an overlay `NavHost` when handing off between two
 * non-transparent destinations, preventing the 35% fade-through midpoint from exposing the layer
 * underneath without triggering recomposition in the graph root.
 */
@Composable
private fun SecondaryNavBackdrop(navController: NavHostController) {
    val currentEntry by navController.currentBackStackEntryFlow.collectAsStateWithLifecycle(
        initialValue = navController.currentBackStackEntry,
    )
    val visibleEntries by navController.visibleEntries.collectAsStateWithLifecycle()
    val currentRoute = currentEntry?.destination?.route
    val previousRoute = navController.previousBackStackEntry?.destination?.route
    val showBackdrop = remember(currentRoute, previousRoute, visibleEntries) {
        shouldRenderSecondaryNavBackdrop(
            currentRoute = currentRoute,
            previousRoute = previousRoute,
            visibleRoutes = visibleEntries.map { it.destination.route },
        )
    }
    val backdropColor = MaterialTheme.colorScheme.surface
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                if (showBackdrop) {
                    drawRect(backdropColor)
                }
            },
    )
}

internal fun shouldRenderSecondaryNavBackdrop(
    currentRoute: String?,
    previousRoute: String?,
    visibleRoutes: List<String?>,
): Boolean =
    (isOverlayRoute(currentRoute) && isOverlayRoute(previousRoute)) ||
        visibleRoutes.count(::isOverlayRoute) >= 2

/** The transparent route that owns no pixels, and therefore never animates on the way back. */
private fun NavBackStackEntry?.isTransparentOverlayRoute(): Boolean =
    this?.destination?.route == QingRoute.OVERLAY_EMPTY

private val ViewerOverlaySessionSaver = listSaver<ViewerOverlaySession?, Any>(
    save = { session ->
        if (session == null) emptyList() else listOf(session.sessionId, session.mediaId, session.scope)
    },
    restore = { saved ->
        if (saved.size == 3) {
            val sessionId = (saved[0] as? Number)?.toLong() ?: return@listSaver null
            val mediaId = (saved[1] as? Number)?.toLong() ?: return@listSaver null
            val scope = saved[2] as? String ?: return@listSaver null
            ViewerOverlaySession(sessionId = sessionId, mediaId = mediaId, scope = scope)
        } else {
            null
        }
    },
)

internal fun NavHostController.navigateSingleTop(route: String) {
    navigate(route) {
        launchSingleTop = true
    }
}

internal fun NavHostController.popOverlaySafely(requireResumed: Boolean = true): Boolean {
    val current = currentBackStackEntry ?: return false
    if (current.destination.route == QingRoute.OVERLAY_EMPTY) return false
    if (previousBackStackEntry == null) return false
    if (requireResumed && current.lifecycle.currentState != Lifecycle.State.RESUMED) return false
    return popBackStack()
}

/**
 * Pops the specific overlay [NavBackStackEntry] by its unique [expectedEntryId], safe to invoke
 * immediately while the route is still in its enter transition (`Lifecycle.State.STARTED`) without
 * ever risking a double-pop of an underlying route.
 */
internal fun NavHostController.popOverlayEntrySafely(expectedEntryId: String): Boolean {
    val current = currentBackStackEntry ?: return false
    if (current.id != expectedEntryId) return false
    if (current.destination.route == QingRoute.OVERLAY_EMPTY) return false
    if (previousBackStackEntry == null) return false
    return popBackStack()
}
