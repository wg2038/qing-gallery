@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.collections

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.core.mvi.resolveUiMessage
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.data.media.ScrollThrottleMath
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.ui.components.PermanentDeleteConfirmDialog
import io.github.wg2038.qinggallery.ui.components.QingM3eSnackbarHost
import io.github.wg2038.qinggallery.ui.photos.components.MediaGridTile
import io.github.wg2038.qinggallery.ui.photos.components.SelectionFloatingActionBar
import io.github.wg2038.qinggallery.ui.photos.components.SelectionTopBar
import io.github.wg2038.qinggallery.ui.photos.components.TimelineFastScroller
import java.util.Locale
import kotlinx.coroutines.launch

private data class PendingDetailWrite(
    val action: DetailWriteAction,
    val targetIds: List<Long>,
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
    val density = LocalDensity.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Drive header count and grid entrance from one unified M3E emphasized-decelerate timeline so
    // the folder contents glide and scale softly into place alongside the route transition.
    val contentRevealAlpha by animateFloatAsState(
        targetValue = if (state.hasLoaded) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = LinearOutSlowInEasing),
        label = "album_detail_content_alpha",
    )
    val contentSpatialProgress by animateFloatAsState(
        targetValue = if (state.hasLoaded) 1f else 0f,
        animationSpec = QingMotionTokens.navForwardEnterSpatial(),
        label = "album_detail_content_spatial",
    )
    val contentEntranceOffsetPx = with(density) { 16.dp.toPx() }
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

    BindGridScrollThrottle(gridState = gridState, controller = throttleController)

    // The route is revealed with a slide/scale/fade transition; staggering the first thumbnail
    // cache misses keeps the decode burst from landing inside those frames.
    LaunchedEffect(throttleController) {
        throttleController?.holdThumbnailBurst(ScrollThrottleMath.ROUTE_ENTRY_DELAY_MILLIS)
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
                        chooserTitle = resources.getString(R.string.share_chooser_title),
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
                    }.onFailure { pendingWrite = null }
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
                        .padding(horizontal = 8.dp, vertical = 10.dp),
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
                            text = if (state.hasLoaded) {
                                pluralStringResource(R.plurals.album_items_count, state.items.size, state.items.size)
                            } else {
                                ""
                            },
                            style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.graphicsLayer { alpha = contentRevealAlpha },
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
                            .padding(innerPadding)
                            .graphicsLayer {
                                alpha = contentRevealAlpha
                                translationY = (1f - contentSpatialProgress) * contentEntranceOffsetPx
                            },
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
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = contentRevealAlpha
                                val scale = lerp(QingMotionTokens.NAV_FORWARD_ENTER_SCALE, 1f, contentSpatialProgress)
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = TransformOrigin(0.5f, 0.2f)
                                translationY = (1f - contentSpatialProgress) * contentEntranceOffsetPx
                            },
                    ) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = gridState,
                            contentPadding = PaddingValues(bottom = gridBottomPadding),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                    top = innerPadding.calculateTopPadding(),
                                    end = innerPadding.calculateEndPadding(layoutDirection),
                                ),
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
                                    compactMode = false,
                                    onClick = { viewModel.onIntent(AlbumDetailIntent.ItemTapped(media)) },
                                    onLongClick = { viewModel.onIntent(AlbumDetailIntent.ToggleSelection(media.id)) },
                                )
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
                                throttleController?.updateFastScrubbing(dragging)
                            },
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
