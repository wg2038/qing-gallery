package io.github.wg2038.qinggallery.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.photos.components.formatVideoDuration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingleMediaPickerSheet(
    title: String,
    items: List<MediaItem>,
    onSelect: (MediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = QingShapeTokens.SheetTop,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.emphasized(),
            )
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.toolbox_no_media_available),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                ) {
                    items(items = items, key = { it.id }) { item ->
                        MediaPickerTile(
                            item = item,
                            orderIndex = null,
                            context = context,
                            onClick = { onSelect(item) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiMediaPickerSheet(
    title: String,
    items: List<MediaItem>,
    minCount: Int,
    maxCount: Int,
    initialSelectedIds: List<Long>,
    onConfirmIds: (List<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val orderedIds = remember(initialSelectedIds) {
        mutableStateListOf<Long>().apply { addAll(initialSelectedIds.take(maxCount)) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = QingShapeTokens.SheetTop,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.emphasized(),
                    )
                    Text(
                        text = stringResource(
                            R.string.toolbox_picker_count_hint,
                            orderedIds.size,
                            minCount,
                            maxCount,
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    enabled = orderedIds.size in minCount..maxCount,
                    onClick = { onConfirmIds(orderedIds.toList()) },
                ) {
                    Text(stringResource(R.string.toolbox_confirm_count, orderedIds.size))
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
            ) {
                items(items = items, key = { it.id }) { item ->
                    val existingIdx = orderedIds.indexOf(item.id)
                    MediaPickerTile(
                        item = item,
                        orderIndex = if (existingIdx >= 0) existingIdx + 1 else null,
                        context = context,
                        onClick = {
                            if (existingIdx >= 0) {
                                orderedIds.removeAt(existingIdx)
                            } else if (orderedIds.size < maxCount) {
                                orderedIds.add(item.id)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaPickerTile(
    item: MediaItem,
    orderIndex: Int?,
    context: android.content.Context,
    onClick: () -> Unit,
) {
    val selected = orderIndex != null
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(QingShapeTokens.ThumbnailChip)
            .then(
                if (selected) {
                    Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, QingShapeTokens.ThumbnailChip)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
    ) {
        val request = remember(item.contentUri) {
            ImageRequest.Builder(context)
                .data(item.contentUri)
                .crossfade(true)
                .size(320)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = orderIndex.toString(),
                        style = MaterialTheme.typography.labelSmall.emphasized().tabularNumbers(),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
        if (item.mediaType == MediaType.VIDEO) {
            Surface(
                shape = QingShapeTokens.GridTileDefault,
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp),
            ) {
                Text(
                    text = formatVideoDuration(item.durationMillis),
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
    }
}
