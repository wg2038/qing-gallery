package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.AlbumBucket

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumBucketCard(
    album: AlbumBucket,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHide: () -> Unit,
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 12.dp, bottomEnd = 12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = { showMenu = true },
            )
            .padding(bottom = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(QingShapeTokens.AlbumCard)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AsyncImage(
                model = remember(album.bucketId, album.coverUri) {
                    ImageRequest.Builder(context)
                        .data(album.coverUri)
                        .size(480)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .build()
                },
                contentDescription = album.bucketName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            if (album.isPinned) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Icon(
                        imageVector = QingIcons.Pin,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(14.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            ) {
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = Color.Black.copy(alpha = 0.36f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(QingShapeTokens.Pill)
                        .clickable { showMenu = true },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.MoreVert,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(
                                    if (album.isPinned) R.string.album_unpin else R.string.album_pin,
                                ),
                            )
                        },
                        leadingIcon = { Icon(imageVector = QingIcons.Pin, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onTogglePin()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(
                                    if (album.isHidden) R.string.album_unhide else R.string.album_hide,
                                ),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (album.isHidden) QingIcons.Visibility else QingIcons.VisibilityOff,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            showMenu = false
                            onToggleHide()
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.bucketName,
            style = MaterialTheme.typography.titleSmall.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Text(
            text = stringResource(R.string.album_items_count, album.itemCount),
            style = MaterialTheme.typography.bodySmall.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HiddenFoldersSheet(
    hiddenAlbums: List<AlbumBucket>,
    onUnhide: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.collections_hidden_sheet_title),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (hiddenAlbums.isEmpty()) {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.collections_hidden_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(hiddenAlbums, key = { it.bucketId }) { album ->
                        Surface(
                            shape = QingShapeTokens.AlbumCard,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.bucketName,
                                        style = MaterialTheme.typography.titleSmall.emphasized(),
                                    )
                                    Text(
                                        text = stringResource(R.string.album_items_count, album.itemCount),
                                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { onUnhide(album.bucketId) }) {
                                    Text(text = stringResource(R.string.album_unhide))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
