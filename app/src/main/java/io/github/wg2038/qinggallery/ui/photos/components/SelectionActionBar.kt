package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

/**
 * Top selection header replacing the standard app bar during multi-select mode.
 */
@Composable
fun SelectionTopBar(
    selectedCount: Int,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
    onCollageClick: (() -> Unit)? = null,
    onStitchClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClearSelection) {
                Icon(
                    imageVector = QingIcons.Close,
                    contentDescription = stringResource(R.string.selection_clear),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.selection_count, selectedCount),
                style = MaterialTheme.typography.titleLarge.emphasized().tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selectedCount >= 2 && onCollageClick != null) {
                IconButton(onClick = onCollageClick) {
                    Icon(
                        imageVector = QingIcons.Collage,
                        contentDescription = stringResource(R.string.toolbox_item_collage),
                    )
                }
            }
            if (selectedCount >= 2 && onStitchClick != null) {
                IconButton(onClick = onStitchClick) {
                    Icon(
                        imageVector = QingIcons.StitchVertical,
                        contentDescription = stringResource(R.string.toolbox_item_stitch),
                    )
                }
            }
            TextButton(onClick = onSelectAll) {
                Icon(
                    imageVector = QingIcons.SelectAll,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.selection_select_all),
                    style = MaterialTheme.typography.labelLarge.emphasized(),
                )
            }
        }
    }
}

/**
 * M3E floating capsule action bar substituting the bottom navigation bar in selection mode.
 */
@Composable
fun SelectionFloatingActionBar(
    areAllSelectedFavorite: Boolean,
    onShareClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onTrashClick: () -> Unit,
    modifier: Modifier = Modifier,
    onAddToAlbumClick: (() -> Unit)? = null,
    onRemoveFromAlbumClick: (() -> Unit)? = null,
    onMoveToVaultClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier,
        shape = QingShapeTokens.FloatingNavBar,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionActionPill(
                icon = QingIcons.Share,
                label = stringResource(R.string.action_share),
                onClick = onShareClick,
            )
            SelectionActionPill(
                icon = if (areAllSelectedFavorite) QingIcons.Favorite else QingIcons.FavoriteBorder,
                label = stringResource(
                    if (areAllSelectedFavorite) R.string.action_unfavorite else R.string.action_favorite,
                ),
                onClick = onFavoriteClick,
            )
            if (onAddToAlbumClick != null) {
                SelectionActionPill(
                    icon = QingIcons.AddToAlbum,
                    label = stringResource(R.string.action_album_short),
                    onClick = onAddToAlbumClick,
                )
            }
            if (onRemoveFromAlbumClick != null) {
                SelectionActionPill(
                    icon = QingIcons.RemoveFromAlbum,
                    label = stringResource(R.string.action_remove_short),
                    onClick = onRemoveFromAlbumClick,
                )
            }
            if (onMoveToVaultClick != null) {
                SelectionActionPill(
                    icon = QingIcons.Lock,
                    label = stringResource(R.string.action_lock_short),
                    onClick = onMoveToVaultClick,
                )
            }
            SelectionActionPill(
                icon = QingIcons.Delete,
                label = stringResource(R.string.action_move_to_trash),
                isDestructive = true,
                onClick = onTrashClick,
            )
        }
    }
}

@Composable
private fun SelectionActionPill(
    icon: ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = Modifier
            .clip(QingShapeTokens.ThumbnailChip)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.emphasized(),
            color = contentColor,
        )
    }
}
