@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.collections

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.core.mvi.resolveUiMessage
import io.github.wg2038.qinggallery.domain.usecase.PinchGridStateMachine
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.COMPACT_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.GRID_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.ui.components.PermanentDeleteConfirmDialog
import io.github.wg2038.qinggallery.ui.components.QingM3eSnackbarHost
import io.github.wg2038.qinggallery.ui.components.ThumbnailGridPrefetchEffect
import io.github.wg2038.qinggallery.ui.components.gridPinchVisualLayer
import io.github.wg2038.qinggallery.ui.components.rememberGridPinchScaleState
import io.github.wg2038.qinggallery.ui.photos.components.MediaGridTile
import io.github.wg2038.qinggallery.ui.photos.components.SelectionFloatingActionBar
import io.github.wg2038.qinggallery.ui.photos.components.SelectionTopBar
import io.github.wg2038.qinggallery.ui.photos.components.TimelineFastScroller
import io.github.wg2038.qinggallery.ui.photos.components.dragToSelectMediaGrid
import io.github.wg2038.qinggallery.ui.photos.components.timelinePinchZoom
import java.util.Locale
import kotlinx.coroutines.launch

private data class PendingDetailWrite(
    val action: DetailWriteAction,
    val targetIds: List<Long>,
)

private data class DetailScrollAnchor(
    val itemIndex: Int,
    val scrollOffsetPx: Int,
)

private val PendingDetailWriteSaver = Saver<MutableState<PendingDetailWrite?>, String>(
    save = { state ->
        state.value?.let { pending -> "${pending.action.name}|${pending.targetIds.joinToString(",")}" }
    },
    restore = { saved ->
        val parts = saved.split('|')
        val action = DetailWriteAction.entries.firstOrNull { it.name == parts.firstOrNull() }
        mutableStateOf(
            action?.let { resolvedAction ->
                PendingDetailWrite(
                    action = resolvedAction,
                    targetIds = parts.getOrNull(1).orEmpty().split(',').mapNotNull { it.toLongOrNull() },
                )
            },
        )
    },
)

/**
 * Detail grid for any device folder, smart collection, or system Trash (with Restore / Empty Trash).
 */
@Composable
fun AlbumDetailScreen(
    viewModel: AlbumDetailViewModel,
    onNavigateBack: () -> Unit,
    onOpenViewer: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val todayLabel = stringResource(R.string.timeline_today)
    val yesterdayLabel = stringResource(R.string.timeline_yesterday)
    LaunchedEffect(configuration, todayLabel, yesterdayLabel) {
        val locales = configuration.locales
        viewModel.onIntent(
            AlbumDetailIntent.RefreshDateFormatter(
                todayLabel = todayLabel,
                yesterdayLabel = yesterdayLabel,
                locale = if (locales.isEmpty) Locale.getDefault() else locales[0],
            ),
        )
    }
    val gridState = rememberLazyGridState()
    val throttleController = LocalScrollThrottleController.current
    val haptics = LocalHapticFeedback.current

    BindGridScrollThrottle(gridState = gridState, controller = throttleController)

    val pinchMachine = remember { PinchGridStateMachine(state.densityMode) }
    val pinchScaleState = rememberGridPinchScaleState(coroutineScope = coroutineScope)
    var pendingScrollAnchor by remember { mutableStateOf<DetailScrollAnchor?>(null) }
    var isPinching by remember { mutableStateOf(false) }
    var isRestoringAnchor by remember { mutableStateOf(false) }
    val suppressScrollUi = isPinching ||
        pinchScaleState.isSettling ||
        isRestoringAnchor ||
        pendingScrollAnchor != null
    var displayedColumns by remember { mutableIntStateOf(state.densityMode.columns) }
    val prefetchTargetPx = if (displayedColumns >= 5) {
        COMPACT_THUMBNAIL_TARGET_PX
    } else {
        GRID_THUMBNAIL_TARGET_PX
    }
    ThumbnailGridPrefetchEffect(
        gridState = gridState,
        targetPx = prefetchTargetPx,
        resetKey = state.items.size,
    ) { index ->
        state.items.getOrNull(index)
    }

    LaunchedEffect(state.densityMode) {
        pinchMachine.syncExternalMode(state.densityMode)
        val targetColumns = state.densityMode.columns
        if (!pinchScaleState.isSettling &&
            displayedColumns != targetColumns
        ) {
            displayedColumns = targetColumns
        }
    }

    LaunchedEffect(displayedColumns) {
        val anchor = pendingScrollAnchor ?: return@LaunchedEffect
        isRestoringAnchor = true
        try {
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

    var pendingWrite by rememberSaveable(saver = PendingDetailWriteSaver) {
        mutableStateOf<PendingDetailWrite?>(null)
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = pendingWrite
        pendingWrite = null
        if (pending != null) {
            viewModel.onIntent(
                AlbumDetailIntent.SystemWriteCompleted(
                    action = pending.action,
                    targetIds = pending.targetIds,
                    approved = result.resultCode == Activity.RESULT_OK,
                ),
            )
        }
    }

    BackHandler(enabled = state.isSelectionMode) {
        viewModel.onIntent(AlbumDetailIntent.ClearSelectionClicked)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AlbumDetailEffect.OpenViewer -> onOpenViewer(effect.mediaId)

                is AlbumDetailEffect.LaunchShareChooser -> {
                    val shareIntent = SystemMediaRequests.createShareChooserIntent(
                        items = effect.items,
                        overrideUris = effect.uris,
                    )
                    if (shareIntent == null || !SystemMediaRequests.launchShareChooserSafely(context, shareIntent)) {
                        coroutineScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(resources.getString(R.string.share_prepare_failed))
                        }
                    }
                }

                is AlbumDetailEffect.LaunchSystemIntentSender -> {
                    pendingWrite = PendingDetailWrite(effect.action, effect.targetIds)
                    runCatching {
                        intentSenderLauncher.launch(
                            IntentSenderRequest.Builder(effect.intentSender).build(),
                        )
                    }.onFailure {
                        pendingWrite = null
                        viewModel.onIntent(
                            AlbumDetailIntent.SystemWriteCompleted(
                                action = effect.action,
                                targetIds = effect.targetIds,
                                approved = false,
                            ),
                        )
                    }
                }


                is AlbumDetailEffect.ShowTrashUndoSnackbar -> {
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = resources.getString(R.string.msg_moved_to_trash),
                            actionLabel = resources.getString(R.string.action_undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.onIntent(AlbumDetailIntent.UndoTrash(effect.items))
                        }
                    }
                }

                is AlbumDetailEffect.ShowMessage -> {
                    val msg = resources.resolveUiMessage(
                        resId = effect.messageRes,
                        arg = effect.arg,
                        isPlural = effect.isPlural,
                    )
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = {
            QingM3eSnackbarHost(
                hostState = snackbarHostState,
                bottomClearance = if (state.isSelectionMode) 88.dp else 0.dp,
            )
        },
        topBar = {
            if (state.isSelectionMode) {
                SelectionTopBar(
                    selectedCount = state.selectedIds.size,
                    onClearSelection = { viewModel.onIntent(AlbumDetailIntent.ClearSelectionClicked) },
                    onSelectAll = { viewModel.onIntent(AlbumDetailIntent.SelectAllClicked) },
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .heightIn(min = 68.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = QingIcons.Back,
                            contentDescription = stringResource(R.string.viewer_back),
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleLarge.emphasized(),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (state.hasLoaded && !state.isPartialPreview) {
                                pluralStringResource(R.plurals.album_items_count, state.items.size, state.items.size)
                            } else {
                                ""
                            },
                            style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.isTrash && state.items.isNotEmpty()) {
                        TextButton(onClick = { viewModel.onIntent(AlbumDetailIntent.EnterSelectionModeClicked) }) {
                            Text(
                                text = stringResource(R.string.action_select),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge.emphasized(),
                            )
                        }
                        TextButton(onClick = { viewModel.onIntent(AlbumDetailIntent.EmptyTrashClicked) }) {
                            Text(
                                text = stringResource(R.string.trash_empty_action),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelLarge.emphasized(),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                !state.hasLoaded -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    )
                }

                state.items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(
                                if (state.isTrash) R.string.trash_empty_state else R.string.collection_empty_state,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val gridBottomPadding = navBottomPadding + if (state.isSelectionMode) 88.dp else 12.dp
                    Box(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val count = state.items.size
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                    top = innerPadding.calculateTopPadding(),
                                    end = innerPadding.calculateEndPadding(layoutDirection),
                                )
                                .clipToBounds()
                                .timelinePinchZoom(
                                    enabled = !state.isSelectionMode,
                                    onPinchStart = { pivotX, pivotY ->
                                        isPinching = true
                                        pinchMachine.onPinchStart()
                                        pinchScaleState.begin(pivotX = pivotX, pivotY = pivotY)
                                    },
                                    onZoomDelta = { zoom ->
                                        if (!pinchMachine.isLocked) {
                                            val update = pinchMachine.onPinchDelta(zoom)
                                            val target = update.committedMode
                                            if (target != null) {
                                                haptics.performHapticFeedback(
                                                    HapticFeedbackType.TextHandleMove,
                                                )
                                                pendingScrollAnchor = captureDetailScrollAnchor(gridState)
                                                displayedColumns = target.columns
                                                viewModel.onIntent(
                                                    AlbumDetailIntent.DensityModeChanged(target),
                                                )
                                                pinchScaleState.animateCommitTransition(
                                                    fromColumns = update.committedFromColumns,
                                                    nextColumns = target.columns,
                                                )
                                            } else {
                                                pinchScaleState.update(
                                                    visualScale = update.visualScale,
                                                    shrinkFraction = update.shrinkFraction,
                                                )
                                            }
                                        }
                                    },
                                    onPinchEnd = {
                                        isPinching = false
                                        if (!pinchMachine.hasCommittedInGesture) {
                                            pinchScaleState.animateCancelBack()
                                        }
                                        pinchMachine.onPinchEnd()
                                    },
                                ),
                        ) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(displayedColumns),
                                state = gridState,
                                contentPadding = PaddingValues(bottom = gridBottomPadding),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .dragToSelectMediaGrid(
                                        gridState = gridState,
                                        items = state.items,
                                        currentSelectedIds = state.selectedIds,
                                        coroutineScope = coroutineScope,
                                        onApplyRangeSelection = { rangeIds, baseline ->
                                            viewModel.onIntent(
                                                AlbumDetailIntent.ApplyDragSelection(
                                                    rangeIds = rangeIds,
                                                    baselineSelectedIds = baseline,
                                                ),
                                            )
                                        },
                                    )
                                    .gridPinchVisualLayer(pinchScaleState),
                            ) {
                            items(
                                items = state.items,
                                key = { it.id },
                                contentType = { "media_tile" },
                            ) { media ->
                                MediaGridTile(
                                    media = media,
                                    isSelectionMode = state.isSelectionMode,
                                    isSelected = media.id in state.selectedIds,
                                    compactMode = displayedColumns >= 5,
                                    onClick = { viewModel.onIntent(AlbumDetailIntent.ItemTapped(media)) },
                                    onLongClick = { viewModel.onIntent(AlbumDetailIntent.ToggleSelection(media.id)) },
                                )
                            }
                        }
                        }

                        // The grid viewport starts below the top bar, so the track has to be inset the same
                        // way; a full-height track put the thumb above the first row and stretched its travel.
                        TimelineFastScroller(
                            gridState = gridState,
                            sections = state.fastScrollSections,
                            gridIndexOffset = 0,
                            totalEntriesCount = state.items.size,
                            modifier = Modifier.padding(
                                start = innerPadding.calculateStartPadding(layoutDirection),
                                top = innerPadding.calculateTopPadding(),
                                end = innerPadding.calculateEndPadding(layoutDirection),
                            ),
                            onFastScrubbingChanged = { dragging ->
                                throttleController?.updateFastScrubbing(dragging, token = gridState)
                            },
                            autoShowSuppressed = suppressScrollUi,
                        )
                    }
                }
            }

            // Overlaid outside Scaffold.bottomBar so exiting selection mode on Trash never leaves
            // an invisible bar propping the Undo snackbar up before collapsing to 0dp.
            AnimatedVisibility(
                visible = state.isSelectionMode,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>(),
                    initialOffsetY = { it / 2 },
                ),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    targetOffsetY = { it },
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isTrash) {
                        TrashActionBar(
                            enabled = state.selectedIds.isNotEmpty(),
                            onRestoreClick = { viewModel.onIntent(AlbumDetailIntent.RestoreSelectedClicked) },
                            onDeleteForeverClick = {
                                viewModel.onIntent(AlbumDetailIntent.DeleteSelectedForeverClicked)
                            },
                        )
                    } else {
                        val allFav = remember(state.items, state.selectedIds) {
                            state.items
                                .filter { it.id in state.selectedIds }
                                .all { it.isFavorite }
                        }
                        SelectionFloatingActionBar(
                            areAllSelectedFavorite = allFav,
                            onShareClick = { viewModel.onIntent(AlbumDetailIntent.ShareSelectedClicked) },
                            onFavoriteClick = { viewModel.onIntent(AlbumDetailIntent.FavoriteSelectedClicked) },
                            onTrashClick = { viewModel.onIntent(AlbumDetailIntent.TrashSelectedClicked) },
                        )
                    }
                }
            }
        }
    }


    if (state.pendingPermanentDeleteItems.isNotEmpty()) {
        PermanentDeleteConfirmDialog(
            items = state.pendingPermanentDeleteItems,
            onConfirm = { viewModel.onIntent(AlbumDetailIntent.ConfirmPermanentDelete) },
            onDismiss = { viewModel.onIntent(AlbumDetailIntent.DismissPermanentDeleteDialog) },
        )
    }
}

private fun captureDetailScrollAnchor(gridState: LazyGridState): DetailScrollAnchor? {
    if (gridState.layoutInfo.totalItemsCount == 0) return null
    return DetailScrollAnchor(
        itemIndex = gridState.firstVisibleItemIndex,
        scrollOffsetPx = gridState.firstVisibleItemScrollOffset,
    )
}
