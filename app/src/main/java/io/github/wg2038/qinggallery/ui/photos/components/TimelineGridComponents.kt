package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.PartialAccessBanner
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.navigation.qingSharedMedia
import java.util.Locale

@Composable
fun TimelineDateHeaderRow(
    title: String,
    showSelectionControl: Boolean,
    isGroupSelected: Boolean,
    onToggleGroup: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        AnimatedVisibility(visible = showSelectionControl) {
            Icon(
                imageVector = if (isGroupSelected) QingIcons.CheckCircle else QingIcons.UncheckedCircle,
                contentDescription = null,
                tint = if (isGroupSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier
                    .size(28.dp)
                    .clip(QingShapeTokens.Pill)
                    .clickable(onClick = onToggleGroup)
                    .padding(3.dp),
            )
        }
    }
}

@Composable
fun MediaGridTile(
    media: MediaItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    compactMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stackCount: Int = 1,
) {
    val context = LocalContext.current
    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) 16.dp else 3.dp,
        animationSpec = QingMotionTokens.spatialFast(),
        label = "tile_corner",
    )
    val contentScaleFactor by animateFloatAsState(
        targetValue = if (isSelected) 0.86f else 1f,
        animationSpec = QingMotionTokens.spatialFast(),
        label = "tile_scale",
    )

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(media.contentUri)
                .size(if (compactMode) 240 else 360)
                .build(),
            contentDescription = media.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .qingSharedMedia(mediaId = media.id)
                .graphicsLayer {
                    scaleX = contentScaleFactor
                    scaleY = contentScaleFactor
                }
                .clip(RoundedCornerShape(cornerRadius)),
        )

        if (media.mediaType == MediaType.VIDEO && !compactMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                shape = QingShapeTokens.Pill,
                color = Color.Black.copy(alpha = 0.52f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = QingIcons.Play,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                    )
                    if (media.durationMillis > 0L) {
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = formatVideoDuration(media.durationMillis),
                            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                        )
                    }
                }
            }
        } else if (stackCount > 1 && !compactMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                shape = QingShapeTokens.Pill,
                color = Color.Black.copy(alpha = 0.56f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = QingIcons.Stack,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = stackCount.toString(),
                        style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    )
                }
            }
        }

        if (media.isRaw && !compactMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
                shape = QingShapeTokens.Pill,
                color = Color.Black.copy(alpha = 0.56f),
                contentColor = Color.White,
            ) {
                Text(
                    text = "RAW",
                    style = MaterialTheme.typography.labelSmall.emphasized(),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        if (media.isFavorite && !isSelectionMode && !compactMode) {
            Icon(
                imageVector = QingIcons.Favorite,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .size(15.dp),
            )
        }

        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            ) {
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.Black.copy(alpha = 0.35f)
                    },
                    contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        Color.White
                    },
                ) {
                    Icon(
                        imageVector = if (isSelected) QingIcons.CheckCircle else QingIcons.UncheckedCircle,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(2.dp)
                            .size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyTimelineState(
    showPartialBanner: Boolean,
    onRequestMorePartialAccess: () -> Unit,
    isSyncing: Boolean,
    onRescanClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (showPartialBanner) {
            PartialAccessBanner(
                onAddMoreClick = onRequestMorePartialAccess,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }

        Surface(
            modifier = Modifier.size(88.dp),
            shape = QingExpressiveShapes.cloverEmblem(),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isSyncing) {
                    QingExpressiveLoadingIndicator(modifier = Modifier.size(36.dp))
                } else {
                    Icon(
                        imageVector = QingIcons.PhotosLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.timeline_empty_title),
            style = MaterialTheme.typography.headlineSmall.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.timeline_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onRescanClick,
            shape = QingShapeTokens.Pill,
        ) {
            Icon(
                imageVector = QingIcons.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.timeline_rescan),
                style = MaterialTheme.typography.labelLarge.emphasized(),
            )
        }
    }
}

internal fun formatVideoDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
