package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.MorphPolygonShape
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.MediaItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumAppearanceSheet(
    album: CustomAlbum,
    candidateMedia: List<MediaItem>,
    onShapeSelected: (AlbumCoverShape) -> Unit,
    onCoverSelected: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var prevShape by remember { mutableStateOf(album.shapeStyle) }
    var targetShape by remember { mutableStateOf(album.shapeStyle) }
    val morphProgress = remember { Animatable(1f) }

    LaunchedEffect(album.shapeStyle) {
        if (album.shapeStyle != targetShape) {
            prevShape = targetShape
            targetShape = album.shapeStyle
            morphProgress.snapTo(0f)
            morphProgress.animateTo(1f, QingMotionTokens.spatialExpressive())
        }
    }

    val (startPoly, startRot) = remember(prevShape) {
        QingExpressiveShapes.polygonAndRotation(prevShape)
    }
    val (endPoly, endRot) = remember(targetShape) {
        QingExpressiveShapes.polygonAndRotation(targetShape)
    }
    val morph = remember(startPoly, endPoly) { Morph(startPoly, endPoly) }
    val blendedRotation = startRot + (endRot - startRot) * morphProgress.value
    val liveShape = remember(morph, morphProgress.value, blendedRotation) {
        MorphPolygonShape(morph, morphProgress.value, blendedRotation)
    }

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.custom_album_customize),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
            )

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .clip(liveShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!album.coverUri.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(album.coverUri).size(360).build(),
                            contentDescription = album.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = QingIcons.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.custom_album_shape_title),
                style = MaterialTheme.typography.titleSmall.emphasized(),
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(AlbumCoverShape.entries) { style ->
                    val selected = album.shapeStyle == style
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(QingShapeTokens.ThumbnailChip)
                            .clickable { onShapeSelected(style) }
                            .padding(6.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            2.5.dp,
                                            MaterialTheme.colorScheme.primary,
                                            QingExpressiveShapes.shapeForAlbumCover(style),
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            shape = QingExpressiveShapes.shapeForAlbumCover(style),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {}
                        Text(
                            text = stringResource(shapeLabelRes(style)),
                            style = MaterialTheme.typography.labelSmall.emphasized(),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            if (candidateMedia.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.custom_album_cover_pick),
                        style = MaterialTheme.typography.titleSmall.emphasized(),
                        modifier = Modifier.weight(1f),
                    )
                    if (album.customCoverMediaId != null) {
                        TextButton(onClick = { onCoverSelected(null) }) {
                            Text(stringResource(R.string.custom_album_cover_auto))
                        }
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(candidateMedia.take(24), key = { it.id }) { item ->
                        val isCurrent = album.customCoverMediaId == item.id
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(QingShapeTokens.ThumbnailChip)
                                .then(
                                    if (isCurrent) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.primary,
                                            QingShapeTokens.ThumbnailChip,
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { onCoverSelected(item.id) },
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(item.contentUri).size(180).build(),
                                contentDescription = item.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToAlbumBottomSheet(
    albums: List<CustomAlbum>,
    onSelectAlbum: (CustomAlbum) -> Unit,
    onCreateNewAlbum: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateDialog by remember { mutableStateOf(false) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.action_add_to_album),
                    style = MaterialTheme.typography.headlineSmall.emphasized(),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = { showCreateDialog = true },
                    shape = QingShapeTokens.Pill,
                ) {
                    Icon(QingIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.custom_album_new_button))
                }
            }

            if (albums.isEmpty()) {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.custom_album_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(albums, key = { it.id }) { album ->
                        Surface(
                            shape = QingShapeTokens.AlbumCard,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(QingShapeTokens.AlbumCard)
                                .clickable { onSelectAlbum(album) },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(QingExpressiveShapes.shapeForAlbumCover(album.shapeStyle))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!album.coverUri.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(album.coverUri)
                                                .size(160)
                                                .build(),
                                            contentDescription = album.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(QingIcons.Album, contentDescription = null)
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.name,
                                        style = MaterialTheme.typography.titleSmall.emphasized(),
                                    )
                                    Text(
                                        text = stringResource(R.string.album_items_count, album.itemCount),
                                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateOrRenameAlbumDialog(
            onConfirm = { name ->
                showCreateDialog = false
                onCreateNewAlbum(name)
            },
            onDismiss = { showCreateDialog = false },
        )
    }
}

private fun shapeLabelRes(style: AlbumCoverShape): Int = when (style) {
    AlbumCoverShape.ROUNDED_RECT -> R.string.shape_rounded_rect
    AlbumCoverShape.CIRCLE -> R.string.shape_circle
    AlbumCoverShape.CLOVER -> R.string.shape_clover
    AlbumCoverShape.DIAMOND -> R.string.shape_diamond
    AlbumCoverShape.STAR -> R.string.shape_star
}
