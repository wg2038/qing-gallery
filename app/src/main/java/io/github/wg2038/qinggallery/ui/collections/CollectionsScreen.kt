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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

/**
 * Google Photos-inspired Collections tab featuring 2x2 expressive shortcut cards
 * (Favorites, Trash, Videos, Screenshots) and a sortable 2-column device folder grid.
 */
@Composable
fun CollectionsScreen(
    viewModel: CollectionsViewModel,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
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
}

@Composable
private fun QuickShortcutGrid(
    cards: List<QuickCollectionSummary>,
    onCardClick: (QuickCollectionType) -> Unit,
) {
    val rows = cards.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { rowCards ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowCards.forEach { summary ->
                    QuickShortcutCard(
                        summary = summary,
                        onClick = { onCardClick(summary.type) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowCards.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuickShortcutCard(
    summary: QuickCollectionSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (labelRes, icon, containerColor, contentColor) = when (summary.type) {
        QuickCollectionType.FAVORITES -> Quadruple(
            R.string.collection_favorites,
            QingIcons.Favorite,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        QuickCollectionType.TRASH -> Quadruple(
            R.string.collection_trash,
            QingIcons.Delete,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurface,
        )

        QuickCollectionType.VIDEOS -> Quadruple(
            R.string.collection_videos,
            QingIcons.VideoCam,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )

        QuickCollectionType.SCREENSHOTS -> Quadruple(
            R.string.collection_screenshots,
            QingIcons.Screenshot,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        QuickCollectionType.GIFS -> Quadruple(
            R.string.collection_gifs,
            QingIcons.Gif,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurface,
        )

        QuickCollectionType.DOCUMENTS -> Quadruple(
            R.string.collection_documents,
            QingIcons.Document,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurface,
        )
    }

    Surface(
        modifier = modifier
            .clip(QingShapeTokens.AlbumCard)
            .clickable(onClick = onClick),
        shape = QingShapeTokens.AlbumCard,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = summary.count.toString(),
                    style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    color = contentColor.copy(alpha = 0.78f),
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
private fun AlbumsSectionHeader(
    sortOrder: AlbumSortOrder,
    hiddenCount: Int,
    onSortOrderSelected: (AlbumSortOrder) -> Unit,
    onHiddenClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.collections_albums_title),
                style = MaterialTheme.typography.titleMedium.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onHiddenClick) {
                Icon(
                    imageVector = QingIcons.VisibilityOff,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.collections_hidden_folders, hiddenCount),
                    style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                )
            }
        }

        val sortOptions = listOf(
            AlbumSortOrder.RECENT to R.string.collections_sort_recent,
            AlbumSortOrder.COUNT_DESC to R.string.collections_sort_count,
            AlbumSortOrder.NAME_ASC to R.string.collections_sort_name,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sortOptions) { (order, labelRes) ->
                FilterChip(
                    selected = sortOrder == order,
                    onClick = { onSortOrderSelected(order) },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium.emphasized(),
                        )
                    },
                    shape = QingShapeTokens.Pill,
                )
            }
        }
    }
}
