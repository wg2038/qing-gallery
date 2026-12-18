@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.shell

import android.Manifest
import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.albums.AlbumsTabScreen
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.components.QingM3eSnackbarHost
import io.github.wg2038.qinggallery.ui.photos.PhotosIntent
import io.github.wg2038.qinggallery.ui.photos.PhotosScreen
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.photos.components.SelectionFloatingActionBar
import io.github.wg2038.qinggallery.ui.photos.components.SelectionTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_RESUME_SYNC_COOLDOWN_MS = 3_000L
private const val PERMISSION_PROMPT_PREFS = "qing_permission_prompts"
private const val KEY_MEDIA_LOCATION_PROMPTED = "media_location_prompted"

/** Settle time before the resume permission probe, so it never lands on a transition frame. */
private const val RESUME_PERMISSION_SETTLE_MS = 150L
private val NavigationRailBreakpoint = 600.dp

internal fun shouldUseNavigationRail(width: Dp): Boolean = width >= NavigationRailBreakpoint

/**
 * The shell may only stay mounted while some media access remains. Losing it
 * (revoked in system settings, possibly while the process was gone) sends the
 * user back to onboarding, which owns the re-request flow.
 */
internal fun shouldReturnToOnboarding(level: MediaAccessLevel): Boolean =
    level == MediaAccessLevel.DENIED

/**
 * Primary 2-tab M3E navigation architecture:
 * - Tab 1: Photos (pure timeline grid)
 * - Tab 2: Albums (quick collections, device folders, places, locked folder & trash)
 */
enum class QingMainTab(
    @param:StringRes val labelRes: Int,
    @param:StringRes val heroTitleRes: Int,
    val icon: ImageVector,
) {
    PHOTOS(R.string.nav_photos, R.string.hero_title_photos, QingIcons.Photos),
    ALBUMS(R.string.nav_albums, R.string.hero_title_albums, QingIcons.Album),
}

@Composable
fun QingMainShell(
    photosViewModel: PhotosViewModel,
    collectionsViewModel: CollectionsViewModel,
    onOpenMediaViewer: (mediaId: Long, scope: String) -> Unit,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    onOpenPlacesMap: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    hasUpdateBadge: Boolean = false,
    /** Called when the latest permission snapshot shows no media access left. */
    onPermissionRevoked: () -> Unit = {},
    /**
     * Incremented whenever onboarding completes (including mid-session permission revoke &
     * re-grant) so the reused Activity-scoped [PhotosViewModel] immediately resyncs MediaStore.
     */
    permissionResyncToken: Long = 0L,
    /**
     * Reads whether a secondary page covers the shell. A provider instead of a plain value so the
     * shell body is not recomposed when it flips: only the leaf that needs it (the photos
     * selection back handler) re-reads it.
     */
    isForeground: () -> Boolean = { true },
    photosGridState: LazyGridState = rememberLazyGridState(),
    albumsGridState: LazyGridState = rememberLazyGridState(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableStateOf(QingMainTab.PHOTOS) }
    // Tabs are mounted lazily and kept alive once visited. Persisting the visited set would make a
    // restored session cold-build a hidden grid in the same frame as the visible one.
    var visitedTabs by remember { mutableStateOf(setOf(selectedTab)) }
    var selectionCount by remember { mutableIntStateOf(0) }
    var selectionAllFavorites by remember { mutableStateOf(false) }

    var permissionSnapshot by remember {
        mutableStateOf(MediaPermissionChecker.readSnapshot(context))
    }

    // Fires for the initial snapshot too: a session restored after the process
    // was killed can mount the shell with access already revoked.
    LaunchedEffect(permissionSnapshot.accessLevel) {
        if (shouldReturnToOnboarding(permissionSnapshot.accessLevel)) {
            onPermissionRevoked()
        }
    }

    val mediaLocationSilentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            ReverseGeocodeWorker.enqueueIncremental(
                context = context.applicationContext,
                resetMissingGps = true,
            )
        }
    }

    // Covers upgrades from older builds that completed onboarding before ACCESS_MEDIA_LOCATION
    // was bundled into the initial visual media request. Ask at most once so a permanent denial
    // never triggers a silent permission request on every cold start.
    val permissionPromptPrefs = remember(context) {
        context.applicationContext
            .getSharedPreferences(PERMISSION_PROMPT_PREFS, Context.MODE_PRIVATE)
    }
    LaunchedEffect(permissionSnapshot.canBrowseLibrary) {
        if (permissionSnapshot.canBrowseLibrary) {
            val alreadyPrompted = permissionPromptPrefs
                .getBoolean(KEY_MEDIA_LOCATION_PROMPTED, false)
            val hasMediaLocation = withContext(Dispatchers.IO) {
                MediaPermissionChecker.hasMediaLocationPermission(context)
            }
            if (!hasMediaLocation && !alreadyPrompted) {
                permissionPromptPrefs.edit {
                    putBoolean(KEY_MEDIA_LOCATION_PROMPTED, true)
                }
                mediaLocationSilentLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
            }
        }
    }

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val throttleController = LocalScrollThrottleController.current
    val isNavBarScrollVisibleState = remember { mutableStateOf(true) }
    var isGridPinchScrollSuppressed by remember { mutableStateOf(false) }
    val scrollThresholdPx = with(density) { 16.dp.toPx() }

    LaunchedEffect(selectedTab, selectionCount) {
        isNavBarScrollVisibleState.value = true
        isGridPinchScrollSuppressed = false
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab !in visitedTabs) visitedTabs = visitedTabs + selectedTab
        if (selectedTab == QingMainTab.ALBUMS) {
            collectionsViewModel.activateIfNeeded()
        }
    }

    LaunchedEffect(photosGridState, albumsGridState, selectedTab) {
        snapshotFlow {
            when (selectedTab) {
                QingMainTab.PHOTOS -> !photosGridState.canScrollBackward
                QingMainTab.ALBUMS -> !albumsGridState.canScrollBackward
            }
        }
            .distinctUntilChanged()
            .collect { atTop ->
                if (atTop) isNavBarScrollVisibleState.value = true
            }
    }

    val nestedScrollConnection = remember(throttleController, scrollThresholdPx) {
        object : NestedScrollConnection {
            private var accumulatedDelta = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (selectionCount > 0 || isGridPinchScrollSuppressed) {
                    accumulatedDelta = 0f
                    return Offset.Zero
                }
                val dy = available.y
                if (dy == 0f) return Offset.Zero
                if ((accumulatedDelta > 0f && dy < 0f) || (accumulatedDelta < 0f && dy > 0f)) {
                    accumulatedDelta = 0f
                }
                accumulatedDelta += dy
                if (accumulatedDelta <= -scrollThresholdPx && isNavBarScrollVisibleState.value) {
                    isNavBarScrollVisibleState.value = false
                    accumulatedDelta = 0f
                } else if (accumulatedDelta >= scrollThresholdPx && !isNavBarScrollVisibleState.value) {
                    isNavBarScrollVisibleState.value = true
                    accumulatedDelta = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (selectionCount > 0 || isGridPinchScrollSuppressed) return Velocity.Zero
                throttleController?.onPreFling(available.y)
                return Velocity.Zero
            }
        }
    }

    val partialPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        // Re-read the real grants instead of trusting the result map: cancelling
        // the picker reports failures for the requested permissions even though
        // the previously granted access is still in place.
        coroutineScope.launch {
            val refreshed = withContext(Dispatchers.IO) {
                MediaPermissionChecker.readSnapshot(context)
            }
            permissionSnapshot = refreshed
            if (refreshed.canBrowseLibrary) {
                photosViewModel.onIntent(PhotosIntent.ForceSyncRequested)
            }
        }
    }

    var hasSkippedInitialResume by remember { mutableStateOf(false) }
    var lastResumeSyncElapsedMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(permissionResyncToken) {
        if (permissionResyncToken > 0L) {
            val refreshed = withContext(Dispatchers.IO) {
                MediaPermissionChecker.readSnapshot(context)
            }
            permissionSnapshot = refreshed
            if (refreshed.canBrowseLibrary) {
                lastResumeSyncElapsedMs = SystemClock.elapsedRealtime()
                photosViewModel.onIntent(PhotosIntent.ForceSyncRequested)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        var permissionProbeJob: Job? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            if (!hasSkippedInitialResume) {
                // Adding the observer right after composition dispatches a synthetic ON_RESUME; the
                // snapshot was read for the first frame moments ago, so probing again would only
                // repeat the same Binder round-trip on the frame that is about to be drawn.
                hasSkippedInitialResume = true
                return@LifecycleEventObserver
            }
            permissionProbeJob?.cancel()
            permissionProbeJob = coroutineScope.launch {
                delay(RESUME_PERMISSION_SETTLE_MS)
                val previousLevel = permissionSnapshot.accessLevel
                val refreshed = withContext(Dispatchers.IO) {
                    MediaPermissionChecker.readSnapshot(context)
                }
                permissionSnapshot = refreshed
                val now = SystemClock.elapsedRealtime()
                if (refreshed.canBrowseLibrary &&
                    (
                        refreshed.accessLevel != previousLevel ||
                            now - lastResumeSyncElapsedMs >= MIN_RESUME_SYNC_COOLDOWN_MS
                        )
                ) {
                    lastResumeSyncElapsedMs = now
                    val intent = if (refreshed.accessLevel != previousLevel) {
                        PhotosIntent.ForceSyncRequested
                    } else {
                        PhotosIntent.SyncRequested
                    }
                    photosViewModel.onIntent(intent)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            permissionProbeJob?.cancel()
        }
    }

    val inSelectionMode = selectedTab == QingMainTab.PHOTOS && selectionCount > 0

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useNavigationRail = shouldUseNavigationRail(maxWidth)
        CompositionLocalProvider(
            LocalQingNavigationBottomInset provides if (useNavigationRail) 0.dp else 96.dp,
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = {
            val hasVisibleBottomBar = inSelectionMode ||
                (!useNavigationRail && isNavBarScrollVisibleState.value)
            QingM3eSnackbarHost(
                hostState = snackbarHostState,
                bottomClearance = if (hasVisibleBottomBar) 92.dp else 0.dp,
            )
        },
        topBar = {
            AnimatedContent(
                targetState = inSelectionMode,
                transitionSpec = {
                    (
                        fadeIn(MotionScheme.expressive().fastEffectsSpec()) togetherWith
                            fadeOut(MotionScheme.expressive().fastEffectsSpec())
                    ) using SizeTransform(clip = false) { _, _ -> snap() }
                },
                label = "top_bar_transition",
            ) { selecting ->
                if (selecting) {
                    SelectionTopBar(
                        selectedCount = selectionCount,
                        onClearSelection = {
                            photosViewModel.onIntent(PhotosIntent.ClearSelectionClicked)
                        },
                        onSelectAll = {
                            photosViewModel.onIntent(PhotosIntent.SelectAllClicked)
                        },
                    )
                } else {
                    QingMainTopBar(
                        title = stringResource(selectedTab.heroTitleRes),
                        titleOrder = selectedTab.ordinal,
                        onSettingsClick = onOpenSettings,
                        hasUpdateBadge = hasUpdateBadge,
                        showSettingsButton = !useNavigationRail,
                    )
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                ),
        ) {
            if (useNavigationRail) {
                QingNavigationRail(
                    selectedTab = selectedTab,
                    onTabSelected = { selectedTab = it },
                    onSearchClick = onOpenSearch,
                    onSettingsClick = onOpenSettings,
                    hasUpdateBadge = hasUpdateBadge,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .nestedScroll(nestedScrollConnection),
            ) {
            val isPhotosActive = selectedTab == QingMainTab.PHOTOS
            val isAlbumsActive = selectedTab == QingMainTab.ALBUMS
            val tabShiftPx = with(density) { 24.dp.toPx() }
            // Tab switching must land exactly once: an overshooting spring would push the whole
            // grid past 0px and bounce it back before settling.
            val tabSlideProgressState = animateFloatAsState(
                targetValue = if (isPhotosActive) 0f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "main_tab_slide",
            )
            val photosAlphaState = animateFloatAsState(
                targetValue = if (isPhotosActive) 1f else 0f,
                animationSpec = MotionScheme.expressive().fastEffectsSpec(),
                label = "main_tab_photos_alpha",
            )
            val albumsAlphaState = animateFloatAsState(
                targetValue = if (isAlbumsActive) 1f else 0f,
                animationSpec = MotionScheme.expressive().fastEffectsSpec(),
                label = "main_tab_albums_alpha",
            )
            val surfaceColor = MaterialTheme.colorScheme.surface
            // Only the tab the user can see is composed on the first frame; the other one mounts when
            // it is first selected, so a returning shell never builds two LazyVerticalGrids at once.
            val isPhotosMounted = isPhotosActive || QingMainTab.PHOTOS in visitedTabs
            val isAlbumsMounted = isAlbumsActive || QingMainTab.ALBUMS in visitedTabs

            if (isPhotosMounted) {
                KeepAliveTabLayer(
                    isActive = isPhotosActive,
                    alphaProvider = { photosAlphaState.value },
                    translationXProvider = { -tabSlideProgressState.value * tabShiftPx },
                    surfaceColor = surfaceColor,
                ) {
                    PhotosScreen(
                        viewModel = photosViewModel,
                        showPartialAccessBanner = permissionSnapshot.accessLevel == MediaAccessLevel.PARTIAL,
                        onRequestMorePartialAccess = {
                            partialPickerLauncher.launch(MediaPermissionChecker.requiredPermissions())
                        },
                        onSelectionModeChanged = { count, allFav ->
                            selectionCount = count
                            selectionAllFavorites = allFav
                        },
                        onShowMessage = { msg ->
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(msg)
                            }
                        },
                        onShowUndoSnackbar = { message, actionLabel, onUndo ->
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                val result = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = actionLabel,
                                    duration = SnackbarDuration.Short,
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    onUndo()
                                }
                            }
                        },
                        onOpenMediaViewer = { mediaId ->
                            onOpenMediaViewer(mediaId, "timeline")
                        },
                        gridState = photosGridState,
                        // A covered shell keeps its grid mounted but drops its BackHandler, so back
                        // presses close the secondary page instead of leaving selection mode.
                        isTabActive = { isPhotosActive && isForeground() },
                        onPinchInteractionChanged = { suppressed ->
                            if (isPhotosActive) isGridPinchScrollSuppressed = suppressed
                        },
                    )
                }
            }

            if (isAlbumsMounted) {
                KeepAliveTabLayer(
                    isActive = isAlbumsActive,
                    alphaProvider = { albumsAlphaState.value },
                    translationXProvider = { (1f - tabSlideProgressState.value) * tabShiftPx },
                    surfaceColor = surfaceColor,
                ) {
                    AlbumsTabScreen(
                        viewModel = collectionsViewModel,
                        onOpenQuickCollection = onOpenQuickCollection,
                        onOpenAlbumBucket = onOpenAlbumBucket,
                        onOpenPlaces = onOpenPlacesMap,
                        gridState = albumsGridState,
                        onPinchInteractionChanged = { suppressed ->
                            if (isAlbumsActive) isGridPinchScrollSuppressed = suppressed
                        },
                    )
                }
            }

            // Overlaid inside the content box instead of Scaffold.bottomBar so exiting the
            // selection bar (e.g., on rail layouts after Trash) never props the snackbar up and
            // then drops it when the exit animation completes.
            MainShellFloatingBottomBar(
                isNavBarScrollVisible = isNavBarScrollVisibleState,
                inSelectionMode = inSelectionMode,
                useNavigationRail = useNavigationRail,
                selectedTab = selectedTab,
                selectionAllFavorites = selectionAllFavorites,
                onTabSelected = { selectedTab = it },
                onOpenSearch = onOpenSearch,
                onShareSelected = { photosViewModel.onIntent(PhotosIntent.ShareSelectedClicked) },
                onFavoriteSelected = { photosViewModel.onIntent(PhotosIntent.FavoriteSelectedClicked) },
                onTrashSelected = { photosViewModel.onIntent(PhotosIntent.TrashSelectedClicked) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f),
            )
            }
        }
        }
        }
    }
}

@Composable
private fun MainShellFloatingBottomBar(
    isNavBarScrollVisible: State<Boolean>,
    inSelectionMode: Boolean,
    useNavigationRail: Boolean,
    selectedTab: QingMainTab,
    selectionAllFavorites: Boolean,
    onTabSelected: (QingMainTab) -> Unit,
    onOpenSearch: () -> Unit,
    onShareSelected: () -> Unit,
    onFavoriteSelected: () -> Unit,
    onTrashSelected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = inSelectionMode || (!useNavigationRail && isNavBarScrollVisible.value)
    val spatialEnterSpec = MotionScheme.expressive().defaultSpatialSpec<IntOffset>()
    val spatialScaleEnterSpec = MotionScheme.expressive().defaultSpatialSpec<Float>()
    val spatialExitSpec = MotionScheme.expressive().fastSpatialSpec<IntOffset>()
    val spatialScaleExitSpec = MotionScheme.expressive().fastSpatialSpec<Float>()
    val effectsSpec = MotionScheme.expressive().fastEffectsSpec<Float>()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visible && !inSelectionMode && !useNavigationRail,
            enter = fadeIn(effectsSpec) +
                slideInVertically(animationSpec = spatialEnterSpec, initialOffsetY = { it / 2 }) +
                scaleIn(initialScale = 0.92f, animationSpec = spatialScaleEnterSpec),
            exit = fadeOut(effectsSpec) +
                slideOutVertically(animationSpec = spatialExitSpec, targetOffsetY = { it / 2 }) +
                scaleOut(targetScale = 0.92f, animationSpec = spatialScaleExitSpec),
            label = "bottom_nav_capsule",
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QingFloatingNavBar(
                    selectedTab = selectedTab,
                    onTabSelected = onTabSelected,
                    modifier = Modifier.weight(1f, fill = false),
                )
                QingFloatingSearchButton(onClick = onOpenSearch)
            }
        }

        AnimatedVisibility(
            visible = visible && inSelectionMode,
            enter = fadeIn(effectsSpec) +
                slideInVertically(animationSpec = spatialEnterSpec, initialOffsetY = { it / 2 }) +
                scaleIn(initialScale = 0.86f, animationSpec = spatialScaleEnterSpec),
            exit = fadeOut(effectsSpec) +
                slideOutVertically(animationSpec = spatialExitSpec, targetOffsetY = { it / 2 }) +
                scaleOut(targetScale = 0.86f, animationSpec = spatialScaleExitSpec),
            label = "bottom_selection_bar",
        ) {
            SelectionFloatingActionBar(
                areAllSelectedFavorite = selectionAllFavorites,
                onShareClick = onShareSelected,
                onFavoriteClick = onFavoriteSelected,
                onTrashClick = onTrashSelected,
            )
        }
    }
}

@Composable
private fun KeepAliveTabLayer(
    isActive: Boolean,
    alphaProvider: () -> Float,
    translationXProvider: () -> Float,
    surfaceColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit,
) {
    val latestIsActive by rememberUpdatedState(isActive)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (isActive) 1f else 0f)
            // Keep the modifier chain structurally identical across tab switches so flipping
            // isActive never detaches/re-attaches a full-screen pointerInput node on frame 1.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!latestIsActive) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .drawWithContent {
                if (alphaProvider() > 0.004f) {
                    drawContent()
                }
            }
            .graphicsLayer {
                alpha = alphaProvider()
                translationX = translationXProvider()
            }
            .background(surfaceColor)
            .then(if (!isActive) Modifier.clearAndSetSemantics {} else Modifier),
    ) {
        content()
    }
}
