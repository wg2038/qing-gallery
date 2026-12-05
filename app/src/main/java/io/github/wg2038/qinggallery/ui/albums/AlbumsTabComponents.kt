package io.github.wg2038.qinggallery.ui.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder

@Composable
internal fun AlbumsOverviewHeaderCard(
    customCount: Int,
    folderCount: Int,
    hiddenCount: Int,
    onCreateAlbumClick: () -> Unit,
    onOpenHiddenClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = QingExpressiveShapes.cloverEmblem(),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.Album,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.custom_albums_section_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.albums_summary_badge, customCount, folderCount),
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onCreateAlbumClick,
                    shape = QingShapeTokens.Pill,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = QingIcons.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.custom_album_new_button),
                        style = MaterialTheme.typography.labelLarge.emphasized(),
                    )
                }

                QingExpressivePill(
                    text = stringResource(R.string.collections_hidden_folders, hiddenCount),
                    leadingIcon = QingIcons.VisibilityOff,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.qingSpringPress(onClick = onOpenHiddenClick),
                )
            }
        }
    }
}

@Composable
internal fun AlbumsEmptyVirtualPrompt(
    onCreateClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .qingSpringPress(onClick = onCreateClick),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = QingExpressiveShapes.sunnyBadge(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = QingIcons.NewAlbum,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.custom_album_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCreateClick) {
                Text(stringResource(R.string.custom_album_new_button))
            }
        }
    }
}

@Composable
internal fun DeviceFoldersSectionHeader(
    sortOrder: AlbumSortOrder,
    onSortOrderSelected: (AlbumSortOrder) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.collections_albums_title),
            style = MaterialTheme.typography.titleMedium.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
        )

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
