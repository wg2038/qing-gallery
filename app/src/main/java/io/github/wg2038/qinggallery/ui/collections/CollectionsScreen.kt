package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

/**
 * Google Photos-inspired Collections tab featuring 2x2 expressive shortcut cards,
 * user-created virtual albums with M3E cover shapes, and a sortable 2-column device folder grid.
 */
@Composable
fun CollectionsScreen(
    viewModel: CollectionsViewModel,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    onOpenCustomAlbum: (CustomAlbum) -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenPlacesMap: () -> Unit,
    onOpenPeopleDirectory: () -> Unit,
    onOpenImageEditor: () -> Unit,
    onOpenVideoEditor: () -> Unit,
    onOpenCollage: () -> Unit,
    onOpenLongStitch: () -> Unit,
    onOpenCleaner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(
            key = "quick_shortcuts_2x2",
            span = { GridItemSpan(2) },
        ) {
            QuickShortcutGrid(
                cards = state.quickCards,
                onCardClick = onOpenQuickCollection,
            )
        }

        item(
            key = "locked_vault_entry",
            span = { GridItemSpan(2) },
        ) {
            ProtectedVaultEntryCard(onClick = onOpenLockedVault)
        }

        item(
            key = "places_map_entry",
            span = { GridItemSpan(2) },
        ) {
            PlacesEntryCard(onClick = onOpenPlacesMap)
        }

        item(
            key = "people_faces_entry",
            span = { GridItemSpan(2) },
        ) {
            PeopleEntryCard(onClick = onOpenPeopleDirectory)
        }

        item(
            key = "creative_toolbox_strip",
            span = { GridItemSpan(2) },
        ) {
            CreativeToolboxStrip(
                onOpenImageEditor = onOpenImageEditor,
                onOpenVideoEditor = onOpenVideoEditor,
                onOpenCollage = onOpenCollage,
                onOpenLongStitch = onOpenLongStitch,
                onOpenCleaner = onOpenCleaner,
            )
        }

        item(
            key = "custom_albums_header",
            span = { GridItemSpan(2) },
        ) {
            CustomAlbumsHeader(
                onNewAlbumClick = { viewModel.onIntent(CollectionsIntent.OpenCreateAlbumDialog) },
            )
        }

        if (state.customAlbums.isEmpty()) {
            item(
                key = "custom_albums_empty",
                span = { GridItemSpan(2) },
            ) {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(QingShapeTokens.AlbumCard)
                        .clickable { viewModel.onIntent(CollectionsIntent.OpenCreateAlbumDialog) },
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = QingIcons.NewAlbum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.custom_album_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
            key = "albums_section_header",
            span = { GridItemSpan(2) },
        ) {
            AlbumsSectionHeader(
                sortOrder = state.sortOrder,
                hiddenCount = state.hiddenAlbums.size,
                onSortOrderSelected = { order ->
                    viewModel.onIntent(CollectionsIntent.SortOrderChanged(order))
                },
                onHiddenClick = { viewModel.onIntent(CollectionsIntent.OpenHiddenSheet) },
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
