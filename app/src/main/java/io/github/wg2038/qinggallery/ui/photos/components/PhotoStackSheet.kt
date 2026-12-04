package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.MediaItem

/**
 * Filmstrip inspector sheet for collapsed Photo Stacks, allowing users to compare shots,
 * mark the best moment(s) to keep, open in fullscreen viewer, or trash redundant burst frames.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoStackSheet(
    stackItems: List<MediaItem>,
    bestPickId: Long,
    onOpenInViewer: (MediaItem) -> Unit,
    onKeepSelectedTrashRest: (keepIds: Set<Long>, trashItems: List<MediaItem>) -> Unit,
    onDismiss: () -> Unit,
) {
    if (stackItems.isEmpty()) {
        onDismiss()
        return
    }
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val initialIdx = stackItems.indexOfFirst { it.id == bestPickId }.coerceAtLeast(0)
    var focusedIndex by remember(stackItems) { mutableIntStateOf(initialIdx) }
    var keepIds by remember(stackItems, bestPickId) { mutableStateOf(setOf(bestPickId)) }
    val focusedItem = stackItems.getOrElse(focusedIndex) { stackItems.first() }
    val toTrash = stackItems.filter { it.id !in keepIds }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = QingShapeTokens.SheetTop,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = QingIcons.Burst,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.photo_stack_sheet_title, stackItems.size),
                    style = MaterialTheme.typography.titleMedium.emphasized().tabularNumbers(),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .clip(QingShapeTokens.Pill)
                        .clickable {
                            val id = focusedItem.id
                            keepIds = if (id in keepIds) {
                                if (keepIds.size > 1) keepIds - id else keepIds
                            } else {
                                keepIds + id
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val isKept = focusedItem.id in keepIds
                        Icon(
                            imageVector = if (isKept) QingIcons.CheckCircle else QingIcons.UncheckedCircle,
                            contentDescription = null,
                            tint = if (isKept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                if (isKept) R.string.photo_stack_keeping else R.string.photo_stack_mark_keep,
                            ),
                            style = MaterialTheme.typography.labelMedium.emphasized(),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.3f)
                    .clip(QingShapeTokens.AlbumCard)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable { onOpenInViewer(focusedItem) },
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(focusedItem.contentUri)
                        .size(1080)
                        .build(),
                    contentDescription = focusedItem.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                if (focusedItem.id == bestPickId) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp),
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(QingIcons.Sparkle, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text(
                                text = stringResource(R.string.photo_stack_best_pick),
                                style = MaterialTheme.typography.labelSmall.emphasized(),
                            )
                        }
                    }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                itemsIndexed(stackItems, key = { _, item -> item.id }) { idx, item ->
                    val isFocused = idx == focusedIndex
                    val isKept = item.id in keepIds
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(QingShapeTokens.ThumbnailChip)
                            .then(
                                if (isFocused) {
                                    Modifier.border(
                                        2.5.dp,
                                        MaterialTheme.colorScheme.primary,
                                        QingShapeTokens.ThumbnailChip,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { focusedIndex = idx },
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(item.contentUri).size(200).build(),
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isKept) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp),
                                shape = QingShapeTokens.Pill,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Icon(
                                    imageVector = QingIcons.Check,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .padding(2.dp)
                                        .size(12.dp),
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.25f)),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = { onOpenInViewer(focusedItem) },
                    shape = QingShapeTokens.Pill,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.photo_stack_open_viewer),
                        style = MaterialTheme.typography.labelLarge.emphasized(),
                    )
                }

                Button(
                    onClick = { onKeepSelectedTrashRest(keepIds, toTrash) },
                    enabled = toTrash.isNotEmpty(),
                    shape = QingShapeTokens.Pill,
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp),
                ) {
                    Icon(QingIcons.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.photo_stack_trash_others, toTrash.size),
                        style = MaterialTheme.typography.labelLarge.emphasized(),
                    )
                }
            }
        }
    }
}
