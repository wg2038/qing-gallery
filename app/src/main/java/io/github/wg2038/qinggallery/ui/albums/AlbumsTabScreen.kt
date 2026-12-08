@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.usecase.AlbumPinchGridStateMachine
import io.github.wg2038.qinggallery.ui.collections.AlbumBucketCard
import io.github.wg2038.qinggallery.ui.collections.CollectionsIntent
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet
import io.github.wg2038.qinggallery.ui.components.quickCountOf
import io.github.wg2038.qinggallery.ui.components.rememberGridPinchScaleState
import io.github.wg2038.qinggallery.ui.photos.components.timelinePinchZoom

private const val ALBUM_BUCKET_GRID_OFFSET = 2

private data class AlbumScrollAnchor(
    val bucketId: Long,
    val wasAtTop: Boolean,
    val scrollOffsetPx: Int,
)

/**
 * Primary Albums tab (Tab 2) without dividers or chevrons:
 * 1. Top 2x3 capsule pill quick entry grid:
 *    Row 1: Favorites | Videos
 *    Row 2: Screenshots | Places
 *    Row 3: Downloads | Trash
 * 2. Pinchable 2 / 3 / 4-column device folders grid with header toggle & pin/hide controls
 */
@Composable
fun AlbumsTabScreen(
    viewModel: CollectionsViewModel,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    onOpenPlaces: () -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val throttleController = LocalScrollThrottleController.current
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BindGridScrollThrottle(gridState = gridState, controller = throttleController)

    val pinchMachine = remember { AlbumPinchGridStateMachine(state.albumGridColumns) }
    val pinchScaleState = rememberGridPinchScaleState(coroutineScope = coroutineScope)
    var pendingScrollAnchor by remember { mutableStateOf<AlbumScrollAnchor?>(null) }

    LaunchedEffect(state.albumGridColumns) {
        pinchMachine.syncExternalState(state.albumGridColumns)
        val anchor = pendingScrollAnchor ?: return@LaunchedEffect
        pendingScrollAnchor = null
        if (anchor.wasAtTop) {
            gridState.requestScrollToItem(0, 0)
        } else {
            val idx = state.visibleAlbums.indexOfFirst { it.bucketId == anchor.bucketId }
            if (idx >= 0) {
                // Applied during the next measure pass so the anchored card lands without the
                // extra frame (and visual jump) of a suspend scrollToItem.
                gridState.requestScrollToItem(
                    index = ALBUM_BUCKET_GRID_OFFSET + idx,
                    scrollOffset = anchor.scrollOffsetPx,
                )
            }
        }
    }

    val (horizontalSpacing, verticalSpacing) = when (state.albumGridColumns) {
        AlbumGridColumns.TWO -> 12.dp to 14.dp
        AlbumGridColumns.THREE -> 10.dp to 12.dp
        AlbumGridColumns.FOUR -> 8.dp to 10.dp
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(state.albumGridColumns.columns),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = navBottomPadding + 104.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            modifier = Modifier
                .fillMaxSize()
                .timelinePinchZoom(
                    enabled = true,
                    onZoomDelta = { zoom, pivot ->
                        val previousColumns = pinchMachine.currentState.columns
                        val next = pinchMachine.onPinchDelta(zoom)
                        if (next != null) {
                            pendingScrollAnchor = captureAlbumScrollAnchor(
                                gridState = gridState,
                                visibleAlbums = state.visibleAlbums,
                            )
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            pinchScaleState.animateTransition(
                                previousColumns = previousColumns,
                                nextColumns = next.columns,
                                pivotOrigin = pivot,
                            )
                            viewModel.onIntent(CollectionsIntent.AlbumGridColumnsChanged(next))
                            true
                        } else {
                            pinchScaleState.snapPreview(
                                visualScale = pinchMachine.visualScale,
                                pivotOrigin = pivot,
                            )
                            false
                        }
                    },
                    onPinchEnd = {
                        pinchMachine.onPinchEnd()
                        pinchScaleState.settleOnPinchEnd()
                    },
                )
                .graphicsLayer {
                    val scale = pinchScaleState.scale
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = pinchScaleState.pivot
                },
        ) {
            item(
                key = "quick_collections_grid",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_favorites),
                            count = quickCountOf(state.quickCards, QuickCollectionType.FAVORITES),
                            icon = QingIcons.Favorite,
                            badgeShape = MaterialShapes.Sunny.toShape(),
                            badgeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = { onOpenQuickCollection(QuickCollectionType.FAVORITES) },
                            modifier = Modifier.weight(1f),
                        )
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_videos),
                            count = quickCountOf(state.quickCards, QuickCollectionType.VIDEOS),
                            icon = QingIcons.VideoCam,
                            badgeShape = MaterialShapes.Clover4Leaf.toShape(),
                            badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = { onOpenQuickCollection(QuickCollectionType.VIDEOS) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_screenshots),
                            count = quickCountOf(state.quickCards, QuickCollectionType.SCREENSHOTS),
                            icon = QingIcons.Screenshot,
                            badgeShape = MaterialShapes.Diamond.toShape(),
                            badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            onClick = { onOpenQuickCollection(QuickCollectionType.SCREENSHOTS) },
                            modifier = Modifier.weight(1f),
                        )
                        AlbumsQuickPill(
                            title = stringResource(R.string.map_places_title),
                            count = state.placesCount,
                            icon = QingIcons.Location,
                            badgeShape = MaterialShapes.Gem.toShape(),
                            badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            onClick = onOpenPlaces,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_downloads),
                            count = quickCountOf(state.quickCards, QuickCollectionType.DOWNLOADS),
                            icon = QingIcons.Download,
                            badgeShape = MaterialShapes.Clover4Leaf.toShape(),
                            badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = { onOpenQuickCollection(QuickCollectionType.DOWNLOADS) },
                            modifier = Modifier.weight(1f),
                        )
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_trash),
                            count = quickCountOf(state.quickCards, QuickCollectionType.TRASH),
                            icon = QingIcons.Delete,
                            badgeShape = MaterialShapes.Circle.toShape(),
                            badgeContainerColor = MaterialTheme.colorScheme.errorContainer,
                            badgeContentColor = MaterialTheme.colorScheme.onErrorContainer,
                            countColor = MaterialTheme.colorScheme.error,
                            onClick = { onOpenQuickCollection(QuickCollectionType.TRASH) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item(
                key = "device_folders_header",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                DeviceFoldersSectionHeader(
                    albumGridColumns = state.albumGridColumns,
                    onCycleColumns = {
                        val currentCols = state.albumGridColumns
                        val nextCols = currentCols.nextCycle()
                        pendingScrollAnchor = captureAlbumScrollAnchor(
                            gridState = gridState,
                            visibleAlbums = state.visibleAlbums,
                        )
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        pinchScaleState.animateTransition(
                            previousColumns = currentCols.columns,
                            nextColumns = nextCols.columns,
                            pivotOrigin = TransformOrigin.Center,
                        )
                        viewModel.onIntent(CollectionsIntent.CycleAlbumGridColumns)
                    },
                    hiddenCount = state.hiddenAlbums.size,
                    onOpenHiddenClick = { viewModel.onIntent(CollectionsIntent.OpenHiddenSheet) },
                )
            }

            items(
                items = state.visibleAlbums,
                key = { album -> "bucket_${album.bucketId}" },
            ) { album ->
                AlbumBucketCard(
                    album = album,
                    gridColumns = state.albumGridColumns,
                    modifier = Modifier.animateItem(
                        fadeInSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        placementSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    ),
                    onClick = { onOpenAlbumBucket(album) },
                    onTogglePin = {
                        viewModel.onIntent(
                            CollectionsIntent.TogglePinBucket(album.bucketId, album.isPinned),
                        )
                    },
                    onToggleHide = {
                        viewModel.onIntent(
                            CollectionsIntent.ToggleHideBucket(album.bucketId, album.isHidden),
                        )
                    },
                )
            }
        }
    }

    if (state.showHiddenSheet) {
        HiddenFoldersSheet(
            hiddenAlbums = state.hiddenAlbums,
            onUnhide = { bucketId ->
                viewModel.onIntent(CollectionsIntent.ToggleHideBucket(bucketId, currentlyHidden = true))
            },
            onDismiss = { viewModel.onIntent(CollectionsIntent.CloseHiddenSheet) },
        )
    }
}

private fun captureAlbumScrollAnchor(
    gridState: LazyGridState,
    visibleAlbums: List<AlbumBucket>,
): AlbumScrollAnchor? {
    if (visibleAlbums.isEmpty()) return null
    val wasAtTop = !gridState.canScrollBackward ||
        (gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0)
    if (wasAtTop) {
        return AlbumScrollAnchor(
            bucketId = visibleAlbums.first().bucketId,
            wasAtTop = true,
            scrollOffsetPx = 0,
        )
    }
    val visible = gridState.layoutInfo.visibleItemsInfo
    val firstAlbumInfo = visible.firstOrNull { info ->
        val albumIdx = info.index - ALBUM_BUCKET_GRID_OFFSET
        albumIdx in visibleAlbums.indices && (info.offset.y + info.size.height) > 0
    } ?: return null
    val albumIdx = firstAlbumInfo.index - ALBUM_BUCKET_GRID_OFFSET
    return AlbumScrollAnchor(
        bucketId = visibleAlbums[albumIdx].bucketId,
        wasAtTop = false,
        scrollOffsetPx = (-firstAlbumInfo.offset.y).coerceAtLeast(0),
    )
}
