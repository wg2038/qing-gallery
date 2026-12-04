package io.github.wg2038.qinggallery.ui.collections

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.ui.photos.components.MediaGridTile
import io.github.wg2038.qinggallery.ui.photos.components.SelectionFloatingActionBar
import io.github.wg2038.qinggallery.ui.photos.components.SelectionTopBar
import kotlinx.coroutines.launch

private data class PendingDetailWrite(
    val action: DetailWriteAction,
    val targetIds: List<Long>,
)

/**
 * Detail grid for any device folder, smart collection, or system Trash (with Restore / Empty Trash).
 */
@OptIn(ExperimentalFoundationApi::class)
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

    var pendingWrite by remember { mutableStateOf<PendingDetailWrite?>(null) }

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
                    )
                    if (shareIntent != null) context.startActivity(shareIntent)
                }

                is AlbumDetailEffect.LaunchSystemIntentSender -> {
                    pendingWrite = PendingDetailWrite(effect.action, effect.targetIds)
                    intentSenderLauncher.launch(
                        IntentSenderRequest.Builder(effect.intentSender).build(),
                    )
                }

                is AlbumDetailEffect.ShowMessage -> {
                    val msg = if (effect.arg != null) {
                        resources.getString(effect.messageRes, effect.arg)
                    } else {
                        resources.getString(effect.messageRes)
                    }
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
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                            text = stringResource(R.string.album_items_count, state.items.size),
                            style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.isTrash && state.items.isNotEmpty()) {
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
        bottomBar = {
            AnimatedVisibility(
                visible = state.isSelectionMode,
                enter = fadeIn(QingMotionTokens.effectsFast()),
                exit = fadeOut(QingMotionTokens.effectsFast()),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isTrash) {
                        TrashActionBar(
                            onRestoreClick = { viewModel.onIntent(AlbumDetailIntent.RestoreSelectedClicked) },
                            onDeleteForeverClick = {
                                viewModel.onIntent(AlbumDetailIntent.DeleteSelectedForeverClicked)
                            },
                        )
                    } else {
                        val allFav = state.items.filter { it.id in state.selectedIds }.all { it.isFavorite }
                        SelectionFloatingActionBar(
                            areAllSelectedFavorite = allFav,
                            onShareClick = { viewModel.onIntent(AlbumDetailIntent.ShareSelectedClicked) },
                            onFavoriteClick = { viewModel.onIntent(AlbumDetailIntent.FavoriteSelectedClicked) },
                            onTrashClick = { viewModel.onIntent(AlbumDetailIntent.TrashSelectedClicked) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        if (state.items.isEmpty()) {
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
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                items(
                    items = state.items,
                    key = { it.id },
                ) { media ->
                    Box(
                        modifier = Modifier.combinedClickable(
                            onClick = { viewModel.onIntent(AlbumDetailIntent.ItemTapped(media)) },
                            onLongClick = { viewModel.onIntent(AlbumDetailIntent.ToggleSelection(media.id)) },
                        ),
                    ) {
                        MediaGridTile(
                            media = media,
                            isSelectionMode = state.isSelectionMode,
                            isSelected = media.id in state.selectedIds,
                            compactMode = false,
                            onClick = { viewModel.onIntent(AlbumDetailIntent.ItemTapped(media)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashActionBar(
    onRestoreClick: () -> Unit,
    onDeleteForeverClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.FloatingNavBar,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrashActionPill(
                icon = QingIcons.Restore,
                label = stringResource(R.string.trash_restore_action),
                tint = MaterialTheme.colorScheme.primary,
                onClick = onRestoreClick,
            )
            TrashActionPill(
                icon = QingIcons.DeleteForever,
                label = stringResource(R.string.trash_delete_forever_action),
                tint = MaterialTheme.colorScheme.error,
                onClick = onDeleteForeverClick,
            )
        }
    }
}

@Composable
private fun TrashActionPill(
    icon: ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(QingShapeTokens.ThumbnailChip)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall.emphasized(), color = tint)
    }
}
