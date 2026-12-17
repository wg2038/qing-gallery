@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.usecase.AlbumPinchGridStateMachine
import io.github.wg2038.qinggallery.ui.collections.AlbumBucketCard
import io.github.wg2038.qinggallery.ui.collections.CollectionsIntent
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.components.rememberGridPinchScaleState
import io.github.wg2038.qinggallery.ui.photos.components.timelinePinchZoom

private data class AlbumScrollAnchor(
    val itemIndex: Int,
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
    onPinchInteractionChanged: (Boolean) -> Unit = {},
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
    var isPinching by remember { mutableStateOf(false) }
    var isRestoringAnchor by remember { mutableStateOf(false) }
    val suppressScrollUi = isPinching ||
        pinchScaleState.isSettling ||
        isRestoringAnchor ||
        pendingScrollAnchor != null

    LaunchedEffect(suppressScrollUi) {
        onPinchInteractionChanged(suppressScrollUi)
    }
    DisposableEffect(Unit) {
        onDispose { onPinchInteractionChanged(false) }
    }

    LaunchedEffect(state.albumGridColumns) {
        pinchMachine.syncExternalState(state.albumGridColumns)
        val anchor = pendingScrollAnchor ?: return@LaunchedEffect
        isRestoringAnchor = true
        try {
            // Keep the exact first visible row (header, quick pills or album card) at the same
            // viewport offset. Anchoring to a below-top album card previously clamped its offset to 0
            // and dragged the header and quick pills upward on every column change.
            gridState.requestScrollToItem(
                index = anchor.itemIndex,
                scrollOffset = anchor.scrollOffsetPx,
            )
            withFrameNanos { }
        } finally {
            pendingScrollAnchor = null
            isRestoringAnchor = false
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
                            pendingScrollAnchor = captureAlbumScrollAnchor(gridState = gridState)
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
                    onPinchStart = { isPinching = true },
                    onPinchEnd = { velocity ->
                        isPinching = false
                        pinchMachine.onPinchEnd()
                        pinchScaleState.settleOnPinchEnd(velocity)
                    },
                )
                .graphicsLayer {
                    val scale = pinchScaleState.scale
                    scaleX = scale
                    scaleY = scale
                    alpha = pinchScaleState.contentAlpha
                    transformOrigin = pinchScaleState.pivot
                },
        ) {
            item(
                key = "quick_collections_grid",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            // Counter-scale the quick-entry pills so the parent grid pinch does
                            // not visibly pull them out of shape while the album cards follow.
                            val inverseScale = 1f / pinchScaleState.scale.coerceAtLeast(0.1f)
                            scaleX = inverseScale
                            scaleY = inverseScale
                            transformOrigin = TransformOrigin.Center
                        },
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
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = { onOpenQuickCollection(QuickCollectionType.FAVORITES) },
                            modifier = Modifier.weight(1f),
                        )
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_videos),
                            count = quickCountOf(state.quickCards, QuickCollectionType.VIDEOS),
                            icon = QingIcons.VideoCam,
                            iconTint = MaterialTheme.colorScheme.primary,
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
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = { onOpenQuickCollection(QuickCollectionType.SCREENSHOTS) },
                            modifier = Modifier.weight(1f),
                        )
                        AlbumsQuickPill(
                            title = stringResource(R.string.map_places_title),
                            count = state.placesCount,
                            icon = QingIcons.Location,
                            iconTint = MaterialTheme.colorScheme.primary,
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
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = { onOpenQuickCollection(QuickCollectionType.DOWNLOADS) },
                            modifier = Modifier.weight(1f),
                        )
                        AlbumsQuickPill(
                            title = stringResource(R.string.collection_trash),
                            count = quickCountOf(state.quickCards, QuickCollectionType.TRASH),
                            icon = QingIcons.Delete,
                            iconTint = MaterialTheme.colorScheme.error,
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
                        pendingScrollAnchor = captureAlbumScrollAnchor(gridState = gridState)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        pinchScaleState.animateTransition(
                            previousColumns = currentCols.columns,
                            nextColumns = nextCols.columns,
                            pivotOrigin = TransformOrigin.Center,
                        )
                        viewModel.onIntent(CollectionsIntent.CycleAlbumGridColumns)
                    },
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
                        placementSpec = null,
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

}

private fun captureAlbumScrollAnchor(
    gridState: LazyGridState,
): AlbumScrollAnchor? {
    if (gridState.layoutInfo.totalItemsCount == 0) return null
    return AlbumScrollAnchor(
        itemIndex = gridState.firstVisibleItemIndex,
        scrollOffsetPx = gridState.firstVisibleItemScrollOffset,
    )
}

private fun quickCountOf(
    cards: List<QuickCollectionSummary>,
    type: QuickCollectionType,
): Int = cards.firstOrNull { it.type == type }?.count ?: 0
