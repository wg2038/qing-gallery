package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.PartialAccessBanner
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.MediaThumbnailModel
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.viewer.registerViewerThumbnailBounds
import java.util.Locale

private val BadgeScrimColor = Color(0x8A000000)

@Composable
fun TimelineDateHeaderRow(
    title: String,
    showSelectionControl: Boolean,
    isGroupSelected: Boolean,
    onToggleGroup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = QingTextStyles.timelineDateHeader(),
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
    val targetPx = if (compactMode) 240 else 360
    val altPx = if (compactMode) 360 else 240
    val imageRequest = remember(media.id, media.dateModifiedSeconds, targetPx) {
        val cacheKey = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_$targetPx"
        val fallbackKey = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_$altPx"
        ImageRequest.Builder(context)
            .data(
                MediaThumbnailModel(
                    mediaId = media.id,
                    contentUri = media.contentUri,
                    mediaType = media.mediaType,
                    dateModifiedSeconds = media.dateModifiedSeconds,
                    targetPx = targetPx,
                ),
            )
            .size(targetPx, targetPx)
            .precision(Precision.INEXACT)
            .memoryCacheKey(cacheKey)
            .placeholderMemoryCacheKey(fallbackKey)
            .diskCacheKey(cacheKey)
            .crossfade(false)
            .build()
    }

    val tileTransformModifier = if (isSelectionMode && isSelected) {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 0.88f
                scaleY = 0.88f
            }
            .clip(QingShapeTokens.GridTileSelected)
    } else {
        Modifier.fillMaxSize()
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .registerViewerThumbnailBounds(media.id)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = media.displayName,
            contentScale = ContentScale.Crop,
            modifier = tileTransformModifier,
        )

        if (!compactMode) {
            if (media.mediaType == MediaType.VIDEO) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .background(BadgeScrimColor, QingShapeTokens.Pill)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = QingIcons.Play,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                    if (media.durationMillis > 0L) {
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = formatVideoDuration(media.durationMillis),
                            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                            color = Color.White,
                        )
                    }
                }
            } else if (stackCount > 1) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .background(BadgeScrimColor, QingShapeTokens.Pill)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = QingIcons.Stack,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = stackCount.toString(),
                        style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                        color = Color.White,
                    )
                }
            }

            if (media.isRaw) {
                Text(
                    text = "RAW",
                    style = MaterialTheme.typography.labelSmall.emphasized(),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .background(BadgeScrimColor, QingShapeTokens.Pill)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }

            if (media.isFavorite && !isSelectionMode) {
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
        }

        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Black.copy(alpha = 0.35f)
                        },
                        shape = QingShapeTokens.Pill,
                    )
                    .padding(2.dp),
            ) {
                Icon(
                    imageVector = if (isSelected) QingIcons.CheckCircle else QingIcons.UncheckedCircle,
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        Color.White
                    },
                    modifier = Modifier.size(18.dp),
                )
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
