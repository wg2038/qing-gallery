package io.github.wg2038.qinggallery.ui.shell

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import io.github.wg2038.qinggallery.ui.toolbox.ToolsCollectionsScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Primary 3-tab M3E navigation architecture:
 * - Tab 1: Photos (pure timeline grid)
 * - Tab 2: Albums (quick collections & device folders)
 * - Tab 3: Tools & Collections (Bento quick shortcuts, privacy/places entries & creative toolbox)
 */
enum class QingMainTab(
    @param:StringRes val labelRes: Int,
    @param:StringRes val heroTitleRes: Int,
    val icon: ImageVector,
) {
    PHOTOS(R.string.nav_photos, R.string.hero_title_photos, QingIcons.Photos),
    ALBUMS(R.string.nav_albums, R.string.hero_title_albums, QingIcons.Album),
    TOOLS(R.string.nav_tools, R.string.hero_title_toolbox, QingIcons.Toolbox),
}

@Composable
fun QingMainShell(
    photosViewModel: PhotosViewModel,
    collectionsViewModel: CollectionsViewModel,
    onOpenMediaViewer: (mediaId: Long, scope: String) -> Unit,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenPlacesMap: () -> Unit,
    onOpenImageEditor: (Long) -> Unit,
    onOpenVideoEditor: (Long) -> Unit,
    onOpenCollage: (List<Long>) -> Unit,
    onOpenLongStitch: (List<Long>) -> Unit,
    onOpenCleaner: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val photosState by photosViewModel.uiState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(QingMainTab.PHOTOS) }
    var selectionCount by remember { mutableIntStateOf(0) }
    var selectionAllFavorites by remember { mutableStateOf(false) }

    var permissionSnapshot by remember {
        mutableStateOf(MediaPermissionChecker.readSnapshot(context))
    }

    val photosGridState = rememberLazyGridState()
    val albumsGridState = rememberLazyGridState()
    val toolsListState = rememberLazyListState()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val throttleController = LocalScrollThrottleController.current
    var isNavBarScrollVisible by remember { mutableStateOf(true) }
    val scrollThresholdPx = with(density) { 16.dp.toPx() }

    LaunchedEffect(selectedTab, selectionCount) {
        isNavBarScrollVisible = true
    }

    LaunchedEffect(photosGridState, albumsGridState, toolsListState, selectedTab) {
        snapshotFlow {
            when (selectedTab) {
                QingMainTab.PHOTOS -> !photosGridState.canScrollBackward
                QingMainTab.ALBUMS -> !albumsGridState.canScrollBackward
                QingMainTab.TOOLS -> !toolsListState.canScrollBackward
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

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionSnapshot = MediaPermissionChecker.readSnapshot(context)
                photosViewModel.onIntent(PhotosIntent.SyncRequested)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val inSelectionMode = selectedTab == QingMainTab.PHOTOS && selectionCount > 0

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { QingM3eSnackbarHost(hostState = snackbarHostState) },
        topBar = {
            AnimatedContent(
                targetState = inSelectionMode,
                transitionSpec = {
                    fadeIn(QingMotionTokens.effectsFast()) togetherWith
                        fadeOut(QingMotionTokens.effectsFast())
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
                        onCollageClick = {
                            val ids = photosState.selectedIds.toList()
                            photosViewModel.onIntent(PhotosIntent.ClearSelectionClicked)
                            onOpenCollage(ids)
                        },
                        onStitchClick = {
                            val ids = photosState.selectedIds.toList()
                            photosViewModel.onIntent(PhotosIntent.ClearSelectionClicked)
                            onOpenLongStitch(ids)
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
                visible = inSelectionMode || isNavBarScrollVisible,
                enter = fadeIn(QingMotionTokens.effectsFast()) + slideInVertically(
                    animationSpec = QingMotionTokens.OffsetExpressiveSpring,
                    initialOffsetY = { it / 2 },
                ),
                exit = fadeOut(QingMotionTokens.effectsFast()) + slideOutVertically(
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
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
                            fadeIn(QingMotionTokens.effectsFast()) togetherWith
                                fadeOut(QingMotionTokens.effectsFast())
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
                                onMoveToVaultClick = {
                                    photosViewModel.onIntent(PhotosIntent.MoveSelectedToVaultClicked)
                                },
                                onTrashClick = {
                                    photosViewModel.onIntent(PhotosIntent.TrashSelectedClicked)
                                },
                            )
                        } else {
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                )
                .nestedScroll(nestedScrollConnection),
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (
                        slideInHorizontally(animationSpec = QingMotionTokens.spatialNoBouncy()) { fullWidth ->
                            direction * (fullWidth * 0.08f).roundToInt()
                        } + fadeIn(animationSpec = QingMotionTokens.effectsFast()) + scaleIn(
                            initialScale = 0.98f,
                            animationSpec = QingMotionTokens.spatialNoBouncy(),
                        )
                    ) togetherWith (
                        slideOutHorizontally(animationSpec = QingMotionTokens.spatialNoBouncy()) { fullWidth ->
                            -direction * (fullWidth * 0.08f).roundToInt()
                        } + fadeOut(animationSpec = QingMotionTokens.effectsFast())
                    ) using SizeTransform(clip = false)
                },
                label = "main_tab_content",
            ) { tab ->
                when (tab) {
                    QingMainTab.PHOTOS -> {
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
                        )
                    }

                    QingMainTab.ALBUMS -> {
                        AlbumsTabScreen(
                            viewModel = collectionsViewModel,
                            onOpenQuickCollection = onOpenQuickCollection,
                            onOpenAlbumBucket = onOpenAlbumBucket,
                            gridState = albumsGridState,
                        )
                    }

                    QingMainTab.TOOLS -> {
                        ToolsCollectionsScreen(
                            viewModel = collectionsViewModel,
                            onOpenQuickCollection = onOpenQuickCollection,
                            onOpenLockedVault = onOpenLockedVault,
                            onOpenPlacesMap = onOpenPlacesMap,
                            onOpenImageEditor = { onOpenImageEditor(-1L) },
                            onOpenVideoEditor = { onOpenVideoEditor(-1L) },
                            onOpenCollage = { onOpenCollage(emptyList()) },
                            onOpenLongStitch = { onOpenLongStitch(emptyList()) },
                            onOpenCleaner = onOpenCleaner,
                            onOpenSearch = onOpenSearch,
                            listState = toolsListState,
                        )
                    }
                }
            }
        }
    }
}
