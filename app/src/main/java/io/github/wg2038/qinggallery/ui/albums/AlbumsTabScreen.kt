package io.github.wg2038.qinggallery.ui.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.ui.collections.AlbumAppearanceSheet
import io.github.wg2038.qinggallery.ui.collections.AlbumBucketCard
import io.github.wg2038.qinggallery.ui.collections.CollectionsIntent
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.collections.CreateOrRenameAlbumDialog
import io.github.wg2038.qinggallery.ui.collections.CustomAlbumCard
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet

/**
 * Primary Albums tab (Tab 2) dedicated purely to custom virtual albums with M3E polygon covers
 * and sortable device folders with pin/hide controls.
 */
@Composable
fun AlbumsTabScreen(
    viewModel: CollectionsViewModel,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    onOpenCustomAlbum: (CustomAlbum) -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val throttleController = LocalScrollThrottleController.current

    BindGridScrollThrottle(gridState = gridState, controller = throttleController)

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(
            key = "albums_overview_card",
            span = { GridItemSpan(2) },
        ) {
            AlbumsOverviewHeaderCard(
                customCount = state.customAlbums.size,
                folderCount = state.visibleAlbums.size,
                hiddenCount = state.hiddenAlbums.size,
                onCreateAlbumClick = { viewModel.onIntent(CollectionsIntent.OpenCreateAlbumDialog) },
                onOpenHiddenClick = { viewModel.onIntent(CollectionsIntent.OpenHiddenSheet) },
            )
        }

        if (state.customAlbums.isEmpty()) {
            item(
                key = "custom_albums_empty",
                span = { GridItemSpan(2) },
            ) {
                AlbumsEmptyVirtualPrompt(
                    onCreateClick = { viewModel.onIntent(CollectionsIntent.OpenCreateAlbumDialog) },
                )
            }
        } else {
            itemsIndexed(
                items = state.customAlbums,
                key = { _, album -> "custom_${album.id}" },
            ) { index, album ->
                CustomAlbumCard(
                    album = album,
                    canMoveUp = index > 0,
                    canMoveDown = index < state.customAlbums.lastIndex,
                    onClick = { onOpenCustomAlbum(album) },
                    onRename = { viewModel.onIntent(CollectionsIntent.OpenRenameAlbumDialog(album)) },
                    onCustomize = { viewModel.onIntent(CollectionsIntent.OpenCustomizeAlbumSheet(album)) },
                    onTogglePin = {
                        viewModel.onIntent(CollectionsIntent.TogglePinCustomAlbum(album.id, album.isPinned))
                    },
                    onMoveUp = { viewModel.onIntent(CollectionsIntent.MoveCustomAlbum(album.id, -1)) },
                    onMoveDown = { viewModel.onIntent(CollectionsIntent.MoveCustomAlbum(album.id, 1)) },
                    onDelete = { viewModel.onIntent(CollectionsIntent.DeleteCustomAlbum(album.id)) },
                )
            }
        }

        item(
            key = "device_folders_header",
            span = { GridItemSpan(2) },
        ) {
            DeviceFoldersSectionHeader(
                sortOrder = state.sortOrder,
                onSortOrderSelected = { order ->
                    viewModel.onIntent(CollectionsIntent.SortOrderChanged(order))
                },
            )
        }

        items(
            items = state.visibleAlbums,
            key = { album -> "bucket_${album.bucketId}" },
        ) { album ->
            AlbumBucketCard(
                album = album,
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

    if (state.showHiddenSheet) {
        HiddenFoldersSheet(
            hiddenAlbums = state.hiddenAlbums,
            onUnhide = { bucketId ->
                viewModel.onIntent(CollectionsIntent.ToggleHideBucket(bucketId, currentlyHidden = true))
            },
            onDismiss = { viewModel.onIntent(CollectionsIntent.CloseHiddenSheet) },
        )
    }

    if (state.showCreateAlbumDialog) {
        CreateOrRenameAlbumDialog(
            onConfirm = { name -> viewModel.onIntent(CollectionsIntent.CreateCustomAlbum(name)) },
            onDismiss = { viewModel.onIntent(CollectionsIntent.CloseCreateAlbumDialog) },
        )
    }

    state.renamingAlbum?.let { album ->
        CreateOrRenameAlbumDialog(
            initialName = album.name,
            isRename = true,
            onConfirm = { name -> viewModel.onIntent(CollectionsIntent.RenameCustomAlbum(album.id, name)) },
            onDismiss = { viewModel.onIntent(CollectionsIntent.CloseRenameAlbumDialog) },
        )
    }

    state.customizingAlbum?.let { album ->
        AlbumAppearanceSheet(
            album = album,
            candidateMedia = state.customizingAlbumMedia,
            onShapeSelected = { shape ->
                viewModel.onIntent(CollectionsIntent.UpdateAlbumShape(album.id, shape))
            },
            onCoverSelected = { mediaId ->
                viewModel.onIntent(CollectionsIntent.UpdateAlbumCoverMedia(album.id, mediaId))
            },
            onDismiss = { viewModel.onIntent(CollectionsIntent.CloseCustomizeAlbumSheet) },
        )
    }
}
