package io.github.wg2038.qinggallery.ui.cleaner

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.DuplicateGroup
import io.github.wg2038.qinggallery.domain.usecase.DuplicateGroupKind
import io.github.wg2038.qinggallery.ui.viewer.registerViewerThumbnailBounds

@Composable
internal fun DuplicateGroupCard(
    group: DuplicateGroup,
    selectedDeleteIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onPreviewMedia: (Long) -> Unit,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        if (group.kind == DuplicateGroupKind.EXACT_OR_NEAR) R.string.cleaner_group_exact
                        else R.string.cleaner_group_similar,
                        group.items.size,
                    ),
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                )
                Text(
                    text = ExifFormatter.formatFileSize(group.reclaimableBytes),
                    style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items = group.items, key = { it.id }) { item ->
                    DuplicatePhotoTile(
                        item = item,
                        isBest = item.id == group.bestItemId,
                        isSelectedForTrash = item.id in selectedDeleteIds,
                        onToggleSelect = { onToggleSelect(item.id) },
                        onPreview = { onPreviewMedia(item.id) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun DuplicatePhotoTile(
    item: MediaItem,
    isBest: Boolean,
    isSelectedForTrash: Boolean,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.width(126.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .registerViewerThumbnailBounds(item.id)
                .clip(QingShapeTokens.ThumbnailChip)
                .then(
                    if (isSelectedForTrash) {
                        Modifier.border(2.5.dp, MaterialTheme.colorScheme.error, QingShapeTokens.ThumbnailChip)
                    } else if (isBest) {
                        Modifier.border(2.dp, MaterialTheme.colorScheme.primary, QingShapeTokens.ThumbnailChip)
                    } else {
                        Modifier
                    },
                )
                .clickable(onClick = onPreview),
        ) {
            val req = remember(item.contentUri) {
                ImageRequest.Builder(context)
                    .data(item.contentUri)
                    .crossfade(true)
                    .size(360)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (isBest) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.cleaner_best_badge),
                        style = MaterialTheme.typography.labelSmall.emphasized(),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = if (isSelectedForTrash) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clickable(onClick = onToggleSelect),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isSelectedForTrash) QingIcons.Check else QingIcons.UncheckedCircle,
                        contentDescription = null,
                        tint = if (isSelectedForTrash) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Text(
            text = "${item.width}×${item.height} · ${ExifFormatter.formatFileSize(item.sizeBytes)}",
            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CleanerBottomBar(
    selectedCount: Int,
    reclaimBytes: Long,
    isTrashing: Boolean,
    onTrashClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.SheetTop,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            Column {
                Text(
                    text = pluralStringResource(R.plurals.cleaner_selected_count, selectedCount, selectedCount),
                    style = MaterialTheme.typography.titleSmall.emphasized().tabularNumbers(),
                )
                Text(
                    text = stringResource(R.string.cleaner_reclaim_fmt, ExifFormatter.formatFileSize(reclaimBytes)),
                    style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Button(
                enabled = selectedCount > 0 && !isTrashing,
                onClick = onTrashClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Icon(QingIcons.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_move_to_trash))
            }
        }
    }
}
