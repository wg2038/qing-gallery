@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.shell

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.core.permission.MediaPermissionEvaluator
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val MIN_RESUME_SYNC_COOLDOWN_MS = 3_000L
private val NavigationRailBreakpoint = 600.dp

internal fun shouldUseNavigationRail(width: Dp): Boolean = width >= NavigationRailBreakpoint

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
    photosGridState: LazyGridState = rememberLazyGridState(),
    albumsGridState: LazyGridState = rememberLazyGridState(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableStateOf(QingMainTab.PHOTOS) }
    var hasVisitedAlbums by rememberSaveable { mutableStateOf(selectedTab == QingMainTab.ALBUMS) }
    var selectionCount by remember { mutableIntStateOf(0) }
    var selectionAllFavorites by remember { mutableStateOf(false) }

    var permissionSnapshot by remember {
        mutableStateOf(MediaPermissionChecker.readSnapshot(context))
    }

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val throttleController = LocalScrollThrottleController.current
    var isNavBarScrollVisible by remember { mutableStateOf(true) }
    val scrollThresholdPx = with(density) { 16.dp.toPx() }

    LaunchedEffect(selectedTab, selectionCount) {
        isNavBarScrollVisible = true
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == QingMainTab.ALBUMS) {
            hasVisitedAlbums = true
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
                if (atTop) isNavBarScrollVisible = true
            }
    }

    val nestedScrollConnection = remember(throttleController, scrollThresholdPx) {
        object : NestedScrollConnection {
            private var accumulatedDelta = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (selectionCount > 0) {
                    accumulatedDelta = 0f
                    return Offset.Zero
                }
                val dy = available.y
                if (dy == 0f) return Offset.Zero
                if ((accumulatedDelta > 0f && dy < 0f) || (accumulatedDelta < 0f && dy > 0f)) {
                    accumulatedDelta = 0f
                }
                accumulatedDelta += dy
                if (accumulatedDelta <= -scrollThresholdPx && isNavBarScrollVisible) {
                    isNavBarScrollVisible = false
                    accumulatedDelta = 0f
                } else if (accumulatedDelta >= scrollThresholdPx && !isNavBarScrollVisible) {
                    isNavBarScrollVisible = true
                    accumulatedDelta = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                throttleController?.onPreFling(available.y)
                return Velocity.Zero
            }
        }
    }

    val partialPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        permissionSnapshot = MediaPermissionEvaluator.fromGrantResults(
            results = results,
            sdkInt = Build.VERSION.SDK_INT,
        )
        photosViewModel.onIntent(PhotosIntent.SyncRequested)
    }

    var hasSkippedInitialResume by remember { mutableStateOf(false) }
    var lastResumeSyncElapsedMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val previousLevel = permissionSnapshot.accessLevel
                val refreshed = MediaPermissionChecker.readSnapshot(context)
                permissionSnapshot = refreshed
                val permissionChanged = refreshed.accessLevel != previousLevel
                if (!hasSkippedInitialResume) {
                    hasSkippedInitialResume = true
                    if (permissionChanged) {
                        lastResumeSyncElapsedMs = SystemClock.elapsedRealtime()
                        photosViewModel.onIntent(PhotosIntent.SyncRequested)
                    }
                    return@LifecycleEventObserver
                }
                val now = SystemClock.elapsedRealtime()
                if (permissionChanged || now - lastResumeSyncElapsedMs >= MIN_RESUME_SYNC_COOLDOWN_MS) {
                    lastResumeSyncElapsedMs = now
                    photosViewModel.onIntent(PhotosIntent.SyncRequested)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
        snackbarHost = { QingM3eSnackbarHost(hostState = snackbarHostState) },
        topBar = {
            AnimatedContent(
                targetState = inSelectionMode,
                transitionSpec = {
                    fadeIn(MotionScheme.expressive().fastEffectsSpec()) togetherWith
                        fadeOut(MotionScheme.expressive().fastEffectsSpec())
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
                        activeTab = selectedTab,
                        onSettingsClick = onOpenSettings,
                    )
                }
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = inSelectionMode || (!useNavigationRail && isNavBarScrollVisible),
                enter = fadeIn(MotionScheme.expressive().fastEffectsSpec()) + slideInVertically(
                    animationSpec = MotionScheme.expressive().defaultSpatialSpec<IntOffset>(),
                    initialOffsetY = { it / 2 },
                ),
                exit = fadeOut(MotionScheme.expressive().fastEffectsSpec()) + slideOutVertically(
                    animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                    targetOffsetY = { it },
                ),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = inSelectionMode,
                        transitionSpec = {
                            fadeIn(MotionScheme.expressive().fastEffectsSpec()) togetherWith
                                fadeOut(MotionScheme.expressive().fastEffectsSpec())
                        },
                        label = "bottom_bar_mode",
                    ) { selecting ->
                        if (selecting) {
                            SelectionFloatingActionBar(
                                areAllSelectedFavorite = selectionAllFavorites,
                                onShareClick = {
                                    photosViewModel.onIntent(PhotosIntent.ShareSelectedClicked)
                                },
                                onFavoriteClick = {
                                    photosViewModel.onIntent(PhotosIntent.FavoriteSelectedClicked)
                                },
                                onTrashClick = {
                                    photosViewModel.onIntent(PhotosIntent.TrashSelectedClicked)
                                },
                            )
                        } else if (!useNavigationRail) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                QingFloatingNavBar(
                                    selectedTab = selectedTab,
                                    onTabSelected = { selectedTab = it },
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                QingFloatingSearchButton(onClick = onOpenSearch)
                            }
                        }
                    }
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
                    isTabActive = isPhotosActive,
                )
            }

            if (hasVisitedAlbums) {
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
                    )
                }
            }
            }
        }
        }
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
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (isActive) 1f else 0f)
            .graphicsLayer {
                alpha = alphaProvider()
                translationX = translationXProvider()
            }
            .background(surfaceColor)
            .then(
                if (!isActive) Modifier.clearAndSetSemantics {} else Modifier,
            ),
    ) {
        content()
    }
}
