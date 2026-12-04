package io.github.wg2038.qinggallery.ui.photos

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.PartialAccessBanner
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.usecase.PinchGridStateMachine
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.ui.collections.AddToAlbumBottomSheet
import io.github.wg2038.qinggallery.ui.photos.components.EmptyTimelineState
import io.github.wg2038.qinggallery.ui.photos.components.MediaGridTile
import io.github.wg2038.qinggallery.ui.photos.components.MemoriesCarousel
import io.github.wg2038.qinggallery.ui.photos.components.MemoryStoryOverlay
import io.github.wg2038.qinggallery.ui.photos.components.PhotoStackSheet
import io.github.wg2038.qinggallery.ui.photos.components.TimelineDateHeaderRow
import io.github.wg2038.qinggallery.ui.photos.components.TimelineFastScroller
import io.github.wg2038.qinggallery.ui.photos.components.dragToSelectTimeline
import io.github.wg2038.qinggallery.ui.photos.components.timelinePinchZoom
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove

private data class PendingSystemAction(
    val action: MediaActionType,
    val targetIds: List<Long>,
)

/**
 * Primary Photos Timeline screen featuring local Memories carousel, two-finger pinch density
 * switching, right-edge fast scroller with date bubble, and long-press drag-to-select.
 */
@Composable
fun PhotosScreen(
    viewModel: PhotosViewModel,
    showPartialAccessBanner: Boolean,
    onRequestMorePartialAccess: () -> Unit,
    onSelectionModeChanged: (selectedCount: Int, areAllFavorites: Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenMediaViewer: (Long) -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var pendingAction by remember { mutableStateOf<PendingSystemAction?>(null) }
    var pendingVaultMove by remember { mutableStateOf<PendingVaultMove?>(null) }

    val vaultDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = pendingVaultMove
        pendingVaultMove = null
        if (pending != null) {
            viewModel.onIntent(
                PhotosIntent.VaultMoveCompleted(
                    pending = pending,
                    approved = result.resultCode == Activity.RESULT_OK,
                ),
            )
        }
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val action = pendingAction
        pendingAction = null
        if (action != null) {
            viewModel.onIntent(
                PhotosIntent.SystemWriteCompleted(
                    action = action.action,
                    targetIds = action.targetIds,
                    approved = result.resultCode == Activity.RESULT_OK,
                ),
            )
        }
    }

    val pinchMachine = remember { PinchGridStateMachine(state.densityMode) }
    var pinchPreviewScale by remember { mutableFloatStateOf(1f) }
    val animatedPreviewScale by animateFloatAsState(
        targetValue = pinchPreviewScale,
        animationSpec = QingMotionTokens.spatialFast(),
        label = "pinch_preview_scale",
    )

    LaunchedEffect(state.densityMode) {
        pinchMachine.syncExternalMode(state.densityMode)
    }

    LaunchedEffect(state.selectedIds, state.timelineFeed) {
        val selected = state.selectedIds
        if (selected.isEmpty()) {
            onSelectionModeChanged(0, false)
        } else {
            val allFav = state.timelineFeed.entries
                .asSequence()
                .filterIsInstance<TimelineEntry.MediaTile>()
                .filter { it.media.id in selected }
                .all { it.media.isFavorite }
            onSelectionModeChanged(selected.size, allFav)
        }
    }

    BackHandler(enabled = state.isSelectionMode) {
        viewModel.onIntent(PhotosIntent.ClearSelectionClicked)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is PhotosEffect.OpenMediaViewer -> onOpenMediaViewer(effect.mediaId)

                is PhotosEffect.LaunchShareChooser -> {
                    SystemMediaRequests.createShareChooserIntent(
                        items = effect.items,
                        chooserTitle = resources.getString(R.string.share_chooser_title),
                    )?.let { context.startActivity(it) }
                }
                is PhotosEffect.LaunchSystemIntentSender -> {
                    pendingAction = PendingSystemAction(effect.action, effect.targetIds)
                    intentSenderLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                }
                is PhotosEffect.LaunchVaultDeleteIntentSender -> {
                    pendingVaultMove = effect.pending
                    vaultDeleteLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                }
                is PhotosEffect.ShowMessage -> {
                    val msg = effect.arg?.let { resources.getString(effect.messageRes, it) }
                        ?: resources.getString(effect.messageRes)
                    onShowMessage(msg)
                }
            }
        }
    }

    val gridIndexOffset = (if (showPartialAccessBanner) 1 else 0) +
        (if (state.memories.isNotEmpty()) 1 else 0)

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.isInitialLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    QingExpressiveLoadingIndicator(modifier = Modifier.size(44.dp))
                }
            }

            state.timelineFeed.isEmpty -> {
                EmptyTimelineState(
                    showPartialBanner = showPartialAccessBanner,
                    onRequestMorePartialAccess = onRequestMorePartialAccess,
                    isSyncing = state.isSyncing,
                    onRescanClick = { viewModel.onIntent(PhotosIntent.SyncRequested) },
                )
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(state.densityMode.columns),
                    state = gridState,
                    contentPadding = PaddingValues(bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = animatedPreviewScale
                            scaleY = animatedPreviewScale
                        }
                        .timelinePinchZoom(
                            enabled = !state.isSelectionMode,
                            onZoomDelta = { zoom ->
                                val next = pinchMachine.onPinchDelta(zoom)
                                pinchPreviewScale = pinchMachine.visualScale
                                if (next != null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.onIntent(PhotosIntent.DensityModeChanged(next))
                                }
                            },
                            onPinchEnd = {
                                pinchMachine.onPinchEnd()
                                pinchPreviewScale = 1f
                            },
                        )
                        .dragToSelectTimeline(
                            gridState = gridState,
                            entries = state.timelineFeed.entries,
                            gridIndexOffset = gridIndexOffset,
                            currentSelectedIds = state.selectedIds,
                            coroutineScope = coroutineScope,
                            onApplyRangeSelection = { rangeIds, baseline ->
                                viewModel.onIntent(
                                    PhotosIntent.ApplyDragSelection(
                                        rangeIds = rangeIds,
                                        baselineSelectedIds = baseline,
                                    ),
                                )
                            },
                        ),
                ) {
                    if (showPartialAccessBanner) {
                        item(
                            key = "partial_access_banner",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            PartialAccessBanner(
                                onAddMoreClick = onRequestMorePartialAccess,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }

                    if (state.memories.isNotEmpty()) {
                        item(
                            key = "memories_carousel",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            MemoriesCarousel(
                                memories = state.memories,
                                onMemoryClick = { cluster ->
                                    viewModel.onIntent(PhotosIntent.MemoryCardClicked(cluster))
                                },
                                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                            )
                        }
                    }

                    val entries = state.timelineFeed.entries
                    items(
                        count = entries.size,
                        key = { index -> entries[index].stableKey },
                        contentType = { index ->
                            when (entries[index]) {
                                is TimelineEntry.DateHeader -> "date_header"
                                is TimelineEntry.MediaTile -> "media_tile"
                            }
                        },
                        span = { index ->
                            when (entries[index]) {
                                is TimelineEntry.DateHeader -> GridItemSpan(maxLineSpan)
                                is TimelineEntry.MediaTile -> GridItemSpan(1)
                            }
                        },
                    ) { index ->
                        when (val entry = entries[index]) {
                            is TimelineEntry.DateHeader -> {
                                val groupAllSelected = state.isSelectionMode &&
                                    entry.itemIds.isNotEmpty() &&
                                    entry.itemIds.all { it in state.selectedIds }
                                TimelineDateHeaderRow(
                                    title = entry.title,
                                    showSelectionControl = state.isSelectionMode,
                                    isGroupSelected = groupAllSelected,
                                    onToggleGroup = {
                                        viewModel.onIntent(
                                            PhotosIntent.ToggleGroupSelection(entry.itemIds),
                                        )
                                    },
                                )
                            }

                            is TimelineEntry.MediaTile -> {
                                MediaGridTile(
                                    media = entry.media,
                                    isSelectionMode = state.isSelectionMode,
                                    isSelected = entry.media.id in state.selectedIds,
                                    compactMode = state.densityMode.columns >= 5,
                                    stackCount = entry.stackCount,
                                    onClick = {
                                        viewModel.onIntent(
                                            PhotosIntent.MediaTapped(
                                                media = entry.media,
                                                stackItems = entry.stackItems,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                TimelineFastScroller(
                    gridState = gridState,
                    sections = state.timelineFeed.sections,
                    gridIndexOffset = gridIndexOffset,
                    totalEntriesCount = state.timelineFeed.entries.size,
                )
            }
        }

        AnimatedVisibility(
            visible = state.isSyncing && !state.isInitialLoading,
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsDefault()),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp),
        ) {
            QingExpressivePill(
                text = stringResource(R.string.timeline_syncing),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
        }
    }

    state.activeMemoryStory?.let { storyCluster ->
        MemoryStoryOverlay(
            cluster = storyCluster,
            onDismiss = { viewModel.onIntent(PhotosIntent.CloseMemoryStory) },
        )
    }

    state.activePhotoStack?.let { stack ->
        PhotoStackSheet(
            stackItems = stack.items,
            bestPickId = stack.bestPickId,
            onOpenInViewer = { media ->
                viewModel.onIntent(PhotosIntent.OpenStackItemInViewer(media))
            },
            onKeepSelectedTrashRest = { _, trashItems ->
                viewModel.onIntent(PhotosIntent.TrashStackItems(trashItems))
            },
            onDismiss = { viewModel.onIntent(PhotosIntent.ClosePhotoStack) },
        )
    }

    if (state.showAddToAlbumSheet) {
        AddToAlbumBottomSheet(
            albums = state.customAlbums,
            onSelectAlbum = { album ->
                viewModel.onIntent(PhotosIntent.AddSelectedToAlbum(album.id))
            },
            onCreateNewAlbum = { name ->
                viewModel.onIntent(PhotosIntent.CreateAlbumAndAddSelected(name))
            },
            onDismiss = { viewModel.onIntent(PhotosIntent.CloseAddToAlbumSheet) },
        )
    }

    if (state.showPinSetupForVault) {
        PinSetupDialog(
            isChangingExisting = false,
            onPinConfirmed = { pin -> viewModel.onIntent(PhotosIntent.PinConfiguredForVault(pin)) },
            onDismiss = { viewModel.onIntent(PhotosIntent.DismissVaultPinSetup) },
        )
    }
}
