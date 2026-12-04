package io.github.wg2038.qinggallery.ui.shell

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.collections.CollectionsScreen
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.photos.PhotosIntent
import io.github.wg2038.qinggallery.ui.photos.PhotosScreen
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.photos.components.SelectionFloatingActionBar
import io.github.wg2038.qinggallery.ui.photos.components.SelectionTopBar
import io.github.wg2038.qinggallery.ui.search.SearchScreen
import io.github.wg2038.qinggallery.ui.search.SearchViewModel
import kotlinx.coroutines.launch

/**
 * Primary 3-tab information architecture modeled after modern Google Photos with pure M3E surfaces.
 */
enum class QingMainTab(
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    PHOTOS(R.string.nav_photos, QingIcons.Photos),
    COLLECTIONS(R.string.nav_collections, QingIcons.Collections),
    SEARCH(R.string.nav_search, QingIcons.Search),
}

/**
 * Main navigation shell hosting the scroll-aware floating M3E capsule bottom bar,
 * contextual multi-selection bars, Photos timeline, Collections, and offline Search.
 */
@Composable
fun QingMainShell(
    photosViewModel: PhotosViewModel,
    collectionsViewModel: CollectionsViewModel,
    searchViewModel: SearchViewModel,
    onOpenMediaViewer: (mediaId: Long, scope: String) -> Unit,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    onOpenCustomAlbum: (CustomAlbum) -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenPlacesMap: () -> Unit,
    onOpenPeopleDirectory: () -> Unit,
    onOpenPersonDetail: (Long) -> Unit,
    onOpenImageEditor: (Long) -> Unit,
    onOpenVideoEditor: (Long) -> Unit,
    onOpenCollage: (List<Long>) -> Unit,
    onOpenLongStitch: (List<Long>) -> Unit,
    onOpenCleaner: () -> Unit,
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
    var lastFirstVisibleIndex by remember { mutableIntStateOf(0) }
    var lastFirstVisibleOffset by remember { mutableIntStateOf(0) }
    var isNavBarScrollVisible by remember { mutableStateOf(true) }

    val scrollPosition by remember(photosGridState) {
        derivedStateOf {
            photosGridState.firstVisibleItemIndex to photosGridState.firstVisibleItemScrollOffset
        }
    }

    LaunchedEffect(scrollPosition, selectedTab, selectionCount) {
        if (selectedTab != QingMainTab.PHOTOS || selectionCount > 0) {
            isNavBarScrollVisible = true
            return@LaunchedEffect
        }
        val (idx, offset) = scrollPosition
        if (idx == 0 && offset < 40) {
            isNavBarScrollVisible = true
        } else if (idx > lastFirstVisibleIndex || (idx == lastFirstVisibleIndex && offset > lastFirstVisibleOffset + 24)) {
            isNavBarScrollVisible = false
        } else if (idx < lastFirstVisibleIndex || offset < lastFirstVisibleOffset - 24) {
            isNavBarScrollVisible = true
        }
        lastFirstVisibleIndex = idx
        lastFirstVisibleOffset = offset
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
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                        showDensityButton = selectedTab == QingMainTab.PHOTOS,
                        densityMode = photosState.densityMode,
                        onCycleDensityClick = {
                            photosViewModel.onIntent(PhotosIntent.CycleDensityClicked)
                        },
                        onSettingsClick = onOpenSettings,
                    )
                }
            }
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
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
                                onAddToAlbumClick = {
                                    photosViewModel.onIntent(PhotosIntent.OpenAddToAlbumSheet)
                                },
                                onMoveToVaultClick = {
                                    photosViewModel.onIntent(PhotosIntent.MoveSelectedToVaultClicked)
                                },
                                onTrashClick = {
                                    photosViewModel.onIntent(PhotosIntent.TrashSelectedClicked)
                                },
                            )
                        } else {
                            QingFloatingNavBar(
                                selectedTab = selectedTab,
                                onTabSelected = { selectedTab = it },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(animationSpec = QingMotionTokens.effectsDefault()) togetherWith
                        fadeOut(animationSpec = QingMotionTokens.effectsDefault())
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
                            onOpenMediaViewer = { mediaId ->
                                onOpenMediaViewer(mediaId, "timeline")
                            },
                            gridState = photosGridState,
                        )
                    }

                    QingMainTab.COLLECTIONS -> {
                        CollectionsScreen(
                            viewModel = collectionsViewModel,
                            onOpenQuickCollection = onOpenQuickCollection,
                            onOpenAlbumBucket = onOpenAlbumBucket,
                            onOpenCustomAlbum = onOpenCustomAlbum,
                            onOpenLockedVault = onOpenLockedVault,
                            onOpenPlacesMap = onOpenPlacesMap,
                            onOpenPeopleDirectory = onOpenPeopleDirectory,
                            onOpenImageEditor = { onOpenImageEditor(-1L) },
                            onOpenVideoEditor = { onOpenVideoEditor(-1L) },
                            onOpenCollage = { onOpenCollage(emptyList()) },
                            onOpenLongStitch = { onOpenLongStitch(emptyList()) },
                            onOpenCleaner = onOpenCleaner,
                        )
                    }

                    QingMainTab.SEARCH -> {
                        SearchScreen(
                            viewModel = searchViewModel,
                            onOpenMediaViewer = { mediaId ->
                                onOpenMediaViewer(mediaId, "all")
                            },
                            onOpenCategory = onOpenQuickCollection,
                            onOpenPlacesMap = onOpenPlacesMap,
                            onOpenPeopleDirectory = onOpenPeopleDirectory,
                            onOpenPersonDetail = onOpenPersonDetail,
                        )
                    }
                }
            }
        }
    }
}
