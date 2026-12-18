@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.photos

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.ui.shell.LocalQingNavigationBottomInset
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.PartialAccessBanner
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.mvi.resolveUiMessage
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.COMPACT_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.GRID_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.PinchGridStateMachine
import io.github.wg2038.qinggallery.domain.usecase.TimelineFeed
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.ui.components.gridPinchVisualLayer
import io.github.wg2038.qinggallery.ui.components.ThumbnailGridPrefetchEffect
import io.github.wg2038.qinggallery.ui.components.rememberGridPinchScaleState
import io.github.wg2038.qinggallery.ui.photos.components.EmptyTimelineState
import io.github.wg2038.qinggallery.ui.photos.components.MediaGridTile
import io.github.wg2038.qinggallery.ui.photos.components.TimelineDateHeaderRow
import io.github.wg2038.qinggallery.ui.photos.components.TimelineFastScroller
import io.github.wg2038.qinggallery.ui.photos.components.dragToSelectTimeline
import io.github.wg2038.qinggallery.ui.photos.components.timelinePinchZoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private data class PendingSystemAction(
    val action: MediaActionType,
    val targetIds: List<Long>,
)

private val PendingSystemActionSaver = Saver<MutableState<PendingSystemAction?>, String>(
    save = { state ->
        state.value?.let { pending -> "${pending.action.name}|${pending.targetIds.joinToString(",")}" }
    },
    restore = { saved ->
        val parts = saved.split('|')
        val action = MediaActionType.entries.firstOrNull { it.name == parts.firstOrNull() }
        mutableStateOf(
            action?.let { resolvedAction ->
                PendingSystemAction(
                    action = resolvedAction,
                    targetIds = parts.getOrNull(1).orEmpty().split(',').mapNotNull { it.toLongOrNull() },
                )
            },
        )
    },
)

private data class TimelineScrollAnchor(
    val mediaId: Long,
    val wasAtTop: Boolean,
    val scrollOffsetPx: Int,
    val headerVisibleAbove: Boolean,
)

private data class CommittedGroupingFeed(
    val mode: GridDensityMode,
    val feed: TimelineFeed,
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
    isTabActive: () -> Boolean = { true },
    onShowUndoSnackbar: (message: String, actionLabel: String, onUndo: () -> Unit) -> Unit = { _, _, _ -> },
    onPinchInteractionChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val throttleController = LocalScrollThrottleController.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val activeLocale = remember(configuration) {
        val locales = configuration.locales
        if (!locales.isEmpty) locales[0] else Locale.getDefault()
    }
    val todayLabel = stringResource(R.string.timeline_today)
    val yesterdayLabel = stringResource(R.string.timeline_yesterday)
    LaunchedEffect(activeLocale, todayLabel, yesterdayLabel) {
        viewModel.onIntent(
            PhotosIntent.RefreshDateFormatter(
                todayLabel = todayLabel,
                yesterdayLabel = yesterdayLabel,
                locale = activeLocale,
            ),
        )
    }

    BindGridScrollThrottle(gridState = gridState, controller = throttleController)

    var pendingAction by rememberSaveable(saver = PendingSystemActionSaver) {
        mutableStateOf<PendingSystemAction?>(null)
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
    val pinchScaleState = rememberGridPinchScaleState(coroutineScope = coroutineScope)
    val groupingUseCase = remember { TimelineGroupingUseCase() }
    var pendingScrollAnchor by remember { mutableStateOf<TimelineScrollAnchor?>(null) }
    var isPinching by remember { mutableStateOf(false) }
    var isRestoringAnchor by remember { mutableStateOf(false) }
    var committedGroupingFeed by remember { mutableStateOf<CommittedGroupingFeed?>(null) }
    val timelineFeed = committedGroupingFeed?.feed ?: state.timelineFeed
    var alternateTimelineFeed by remember { mutableStateOf<TimelineFeed?>(null) }
    var alternateFeedJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(state.timelineFeed, todayLabel, yesterdayLabel, activeLocale) {
        if (!isPinching) {
            alternateFeedJob?.cancel()
            alternateFeedJob = null
            alternateTimelineFeed = null
        }
    }
    val suppressScrollUi = isPinching ||
        pinchScaleState.isSettling ||
        isRestoringAnchor ||
        pendingScrollAnchor != null

    LaunchedEffect(suppressScrollUi) {
        onPinchInteractionChanged(suppressScrollUi)
    }
    DisposableEffect(Unit) {
        onDispose {
            alternateFeedJob?.cancel()
            alternateFeedJob = null
            onPinchInteractionChanged(false)
        }
    }

    var displayedColumns by remember { mutableIntStateOf(state.densityMode.columns) }

    LaunchedEffect(state.densityMode, state.timelineFeed) {
        pinchMachine.syncExternalMode(state.densityMode)
        val targetColumns = state.densityMode.columns
        val feedMatches = state.timelineFeed.isEmpty ||
            state.timelineFeed.isMonthlyGrouped == (state.densityMode == GridDensityMode.MONTHLY_5)
        if (!pinchScaleState.isSettling &&
            committedGroupingFeed == null &&
            feedMatches &&
            displayedColumns != targetColumns
        ) {
            displayedColumns = targetColumns
        }
    }

    LaunchedEffect(state.timelineFeed, state.densityMode, committedGroupingFeed) {
        val override = committedGroupingFeed ?: return@LaunchedEffect
        val targetMonthly = override.mode == GridDensityMode.MONTHLY_5
        if (
            state.densityMode == override.mode &&
            (state.timelineFeed.isEmpty || state.timelineFeed.isMonthlyGrouped == targetMonthly)
        ) {
            committedGroupingFeed = null
        }
    }

    val gridIndexOffset = if (showPartialAccessBanner) 1 else 0
    val prefetchTargetPx = if (displayedColumns >= 5) {
        COMPACT_THUMBNAIL_TARGET_PX
    } else {
        GRID_THUMBNAIL_TARGET_PX
    }
    ThumbnailGridPrefetchEffect(
        gridState = gridState,
        targetPx = prefetchTargetPx,
        resetKey = displayedColumns,
    ) { gridIndex ->
        val entryIndex = gridIndex - gridIndexOffset
        val entries = timelineFeed.entries
        if (entryIndex in entries.indices) {
            (entries[entryIndex] as? TimelineEntry.MediaTile)?.media
        } else {
            null
        }
    }

    LaunchedEffect(displayedColumns, timelineFeed) {
        val anchor = pendingScrollAnchor ?: return@LaunchedEffect
        if (timelineFeed.isEmpty) {
            pendingScrollAnchor = null
            return@LaunchedEffect
        }
        isRestoringAnchor = true
        try {
            if (anchor.wasAtTop) {
                gridState.requestScrollToItem(0, 0)
            } else {
                val entries = timelineFeed.entries
                // O(1) map lookup instead of a full linear scan of the whole timeline on the main thread.
                val targetEntryIdx = timelineFeed.entryIndexById[anchor.mediaId] ?: -1
                if (targetEntryIdx >= 0) {
                    val shouldScrollToHeader = anchor.headerVisibleAbove &&
                        targetEntryIdx > 0 &&
                        entries[targetEntryIdx - 1] is TimelineEntry.DateHeader
                    val targetGridIdx = if (shouldScrollToHeader) {
                        targetEntryIdx - 1 + gridIndexOffset
                    } else {
                        targetEntryIdx + gridIndexOffset
                    }
                    val offset = if (shouldScrollToHeader) 0 else anchor.scrollOffsetPx
                    // Applied during the next measure pass, so the anchor lands without an extra
                    // frame and without the second visual jump of a suspend scrollToItem.
                    gridState.requestScrollToItem(targetGridIdx, offset)
                }
            }
            withFrameNanos { }
        } finally {
            pendingScrollAnchor = null
            isRestoringAnchor = false
        }
    }

    LaunchedEffect(state.selectedIds, timelineFeed) {
        val selected = state.selectedIds
        if (selected.isEmpty()) {
            onSelectionModeChanged(0, false)
        } else {
            val entries = timelineFeed.entries
            val indexById = timelineFeed.entryIndexById
            val allFav = selected.all { id ->
                val idx = indexById[id] ?: return@all true
                val tile = entries.getOrNull(idx) as? TimelineEntry.MediaTile
                tile?.media?.isFavorite ?: true
            }
            onSelectionModeChanged(selected.size, allFav)
        }
    }

    SelectionBackHandler(
        isTabActive = isTabActive,
        enabled = state.isSelectionMode,
        onBack = { viewModel.onIntent(PhotosIntent.ClearSelectionClicked) },
    )

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is PhotosEffect.OpenMediaViewer -> onOpenMediaViewer(effect.mediaId)

                is PhotosEffect.LaunchShareChooser -> {
                    val shareIntent = SystemMediaRequests.createShareChooserIntent(
                        items = effect.items,
                        overrideUris = effect.uris,
                    )
                    if (shareIntent == null || !SystemMediaRequests.launchShareChooserSafely(context, shareIntent)) {
                        onShowMessage(resources.getString(R.string.share_prepare_failed))
                    }
                }
                is PhotosEffect.LaunchSystemIntentSender -> {
                    pendingAction = PendingSystemAction(effect.action, effect.targetIds)
                    runCatching {
                        intentSenderLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                    }.onFailure {
                        pendingAction = null
                        viewModel.onIntent(
                            PhotosIntent.SystemWriteCompleted(
                                action = effect.action,
                                targetIds = effect.targetIds,
                                approved = false,
                            ),
                        )
                    }
                }
                is PhotosEffect.ShowTrashUndoSnackbar -> {
                    onShowUndoSnackbar(
                        resources.getString(R.string.msg_moved_to_trash),
                        resources.getString(R.string.action_undo),
                    ) {
                        viewModel.onIntent(PhotosIntent.UndoTrash(effect.items))
                    }
                }
                is PhotosEffect.ShowMessage -> {
                    val msg = resources.resolveUiMessage(
                        resId = effect.messageRes,
                        arg = effect.arg,
                        isPlural = effect.isPlural,
                    )
                    onShowMessage(msg)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        when {
            state.isInitialLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    QingMorphingIndicator(modifier = Modifier.size(44.dp))
                }
            }

            timelineFeed.isEmpty -> {
                EmptyTimelineState(
                    showPartialBanner = showPartialAccessBanner,
                    onRequestMorePartialAccess = onRequestMorePartialAccess,
                    isSyncing = state.isSyncing,
                    onRescanClick = { viewModel.onIntent(PhotosIntent.ForceSyncRequested) },
                )
            }

            else -> {
                val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val floatingNavInset = LocalQingNavigationBottomInset.current
                val gridBottomPadding = navBottomPadding + floatingNavInset + 12.dp
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .timelinePinchZoom(
                            enabled = !state.isSelectionMode,
                            onPinchStart = { pivotX, pivotY ->
                                isPinching = true
                                pinchMachine.onPinchStart()
                                pinchScaleState.begin(pivotX = pivotX, pivotY = pivotY)
                                val baseFeed = state.timelineFeed
                                if (!baseFeed.isEmpty) {
                                    val alternateMode = if (baseFeed.isMonthlyGrouped) {
                                        GridDensityMode.STANDARD_3
                                    } else {
                                        GridDensityMode.MONTHLY_5
                                    }
                                    alternateFeedJob?.cancel()
                                    alternateFeedJob = coroutineScope.launch(Dispatchers.Default) {
                                        val built = buildTimelineFeedForMode(
                                            currentFeed = baseFeed,
                                            targetMode = alternateMode,
                                            groupingUseCase = groupingUseCase,
                                            todayLabel = todayLabel,
                                            yesterdayLabel = yesterdayLabel,
                                            locale = activeLocale,
                                        )
                                        withContext(Dispatchers.Main.immediate) {
                                            if (isPinching && state.timelineFeed === baseFeed) {
                                                alternateTimelineFeed = built
                                            }
                                        }
                                    }
                                }
                            },
                            onZoomDelta = { zoom ->
                                if (!pinchMachine.isLocked) {
                                    val update = pinchMachine.onPinchDelta(zoom)
                                    val target = update.committedMode
                                    if (target != null) {
                                        haptics.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove,
                                        )
                                        val anchor = captureTimelineScrollAnchor(
                                            gridState = gridState,
                                            entries = timelineFeed.entries,
                                            gridIndexOffset = gridIndexOffset,
                                        )
                                        val targetMonthly = target == GridDensityMode.MONTHLY_5
                                        if (!state.timelineFeed.isEmpty &&
                                            state.timelineFeed.isMonthlyGrouped != targetMonthly
                                        ) {
                                            val readyAlt = alternateTimelineFeed
                                                ?.takeIf { it.isMonthlyGrouped == targetMonthly }
                                            committedGroupingFeed = readyAlt?.let {
                                                CommittedGroupingFeed(
                                                    mode = target,
                                                    feed = it,
                                                )
                                            }
                                        } else {
                                            committedGroupingFeed = null
                                        }
                                        pendingScrollAnchor = anchor
                                        displayedColumns = target.columns
                                        viewModel.onIntent(PhotosIntent.DensityModeChanged(target))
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
                                alternateFeedJob?.cancel()
                                alternateFeedJob = null
                                alternateTimelineFeed = null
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
                            .dragToSelectTimeline(
                                gridState = gridState,
                                entries = timelineFeed.entries,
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
                            )
                            .gridPinchVisualLayer(pinchScaleState),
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

                    val entries = timelineFeed.entries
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
                                    compactMode = displayedColumns >= 5,
                                    onClick = {
                                        viewModel.onIntent(PhotosIntent.MediaTapped(media = entry.media))
                                    },
                                )
                            }
                        }
                    }
                }
                }

                TimelineFastScroller(
                    gridState = gridState,
                    sections = timelineFeed.sections,
                    gridIndexOffset = gridIndexOffset,
                    totalEntriesCount = timelineFeed.entries.size,
                    onFastScrubbingChanged = { dragging ->
                        throttleController?.updateFastScrubbing(dragging, token = gridState)
                    },
                    autoShowSuppressed = suppressScrollUi,
                )
            }
        }

        AnimatedVisibility(
            visible = state.isSyncing && !state.isInitialLoading,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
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

}

private fun buildTimelineFeedForMode(
    currentFeed: TimelineFeed,
    targetMode: GridDensityMode,
    groupingUseCase: TimelineGroupingUseCase,
    todayLabel: String,
    yesterdayLabel: String,
    locale: Locale,
): TimelineFeed {
    val targetMonthly = targetMode == GridDensityMode.MONTHLY_5
    if (currentFeed.isEmpty || currentFeed.isMonthlyGrouped == targetMonthly) return currentFeed
    val items = currentFeed.entries.mapNotNull { entry ->
        (entry as? TimelineEntry.MediaTile)?.media
    }
    return groupingUseCase.buildTimeline(
        items = items,
        densityMode = if (targetMonthly) GridDensityMode.MONTHLY_5 else GridDensityMode.STANDARD_3,
        today = LocalDate.now(),
        zoneId = ZoneId.systemDefault(),
        formatter = DefaultTimelineDateFormatter(
            todayLabel = todayLabel,
            yesterdayLabel = yesterdayLabel,
            locale = locale,
        ),
    )
}

private fun captureTimelineScrollAnchor(
    gridState: LazyGridState,
    entries: List<TimelineEntry>,
    gridIndexOffset: Int,
): TimelineScrollAnchor? {
    if (entries.isEmpty()) return null
    val wasAtTop = gridState.firstVisibleItemIndex <= gridIndexOffset &&
        gridState.firstVisibleItemScrollOffset == 0
    val visible = gridState.layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return null

    val firstTileInfo = visible.firstOrNull { info ->
        val entryIdx = info.index - gridIndexOffset
        entryIdx in entries.indices &&
            entries[entryIdx] is TimelineEntry.MediaTile &&
            (info.offset.y + info.size.height) > 0
    }
    if (firstTileInfo != null) {
        val entryIdx = firstTileInfo.index - gridIndexOffset
        val tile = entries[entryIdx] as TimelineEntry.MediaTile
        val prevIdx = entryIdx - 1
        val headerVisibleAbove = prevIdx >= 0 &&
            entries[prevIdx] is TimelineEntry.DateHeader &&
            visible.any { it.index == prevIdx + gridIndexOffset }
        return TimelineScrollAnchor(
            mediaId = tile.media.id,
            wasAtTop = wasAtTop,
            scrollOffsetPx = (-firstTileInfo.offset.y).coerceAtLeast(0),
            headerVisibleAbove = headerVisibleAbove,
        )
    }

    val firstHeaderInfo = visible.firstOrNull { info ->
        val entryIdx = info.index - gridIndexOffset
        entryIdx in entries.indices && entries[entryIdx] is TimelineEntry.DateHeader
    }
    val header = firstHeaderInfo?.let { entries[it.index - gridIndexOffset] as? TimelineEntry.DateHeader }
    val fallbackId = header?.itemIds?.firstOrNull() ?: return null
    return TimelineScrollAnchor(
        mediaId = fallbackId,
        wasAtTop = wasAtTop,
        scrollOffsetPx = 0,
        headerVisibleAbove = true,
    )
}

/**
 * Isolates the "is this tab in the foreground" read from [PhotosScreen]: the screen itself only
 * passes a provider, so covering the shell never recomposes the timeline grid.
 */
@Composable
private fun SelectionBackHandler(
    isTabActive: () -> Boolean,
    enabled: Boolean,
    onBack: () -> Unit,
) {
    val tabActive = isTabActive()
    BackHandler(enabled = tabActive && enabled, onBack = onBack)
}
