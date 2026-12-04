package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

@Composable
fun ViewerTopOverlayBar(
    dateText: String,
    counterText: String,
    isMotionPhoto: Boolean,
    isMotionPlaying: Boolean,
    isImage: Boolean,
    isCustomAlbumScope: Boolean,
    onBackClick: () -> Unit,
    onToggleMotionPlay: () -> Unit,
    onEditClick: () -> Unit,
    onInfoClick: () -> Unit,
    onCopyImageClick: () -> Unit,
    onPrintClick: () -> Unit,
    onSetWallpaperClick: () -> Unit,
    onExportMotionVideoClick: () -> Unit,
    onExtractStillFrameClick: () -> Unit,
    onMoveToVaultClick: () -> Unit,
    onRemoveFromAlbumClick: () -> Unit,
) {
    var showOverflow by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.65f),
                    1.0f to Color.Transparent,
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBackClick) {
            Icon(
                imageVector = QingIcons.Back,
                contentDescription = stringResource(R.string.viewer_back),
                tint = Color.White,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = dateText,
                style = MaterialTheme.typography.titleSmall.emphasized().tabularNumbers(),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (counterText.isNotEmpty()) {
                Text(
                    text = counterText,
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = Color.White.copy(alpha = 0.76f),
                )
            }
        }
        if (isMotionPhoto) {
            Surface(
                shape = QingShapeTokens.Pill,
                color = if (isMotionPlaying) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.White.copy(alpha = 0.2f)
                },
                contentColor = Color.White,
                modifier = Modifier
                    .padding(end = 4.dp)
                    .clip(QingShapeTokens.Pill)
                    .clickable(onClick = onToggleMotionPlay),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (isMotionPlaying) QingIcons.Pause else QingIcons.MotionPhoto,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.viewer_motion_badge),
                        style = MaterialTheme.typography.labelSmall.emphasized(),
                    )
                }
            }
        }
        IconButton(onClick = onEditClick) {
            Icon(
                imageVector = QingIcons.Edit,
                contentDescription = stringResource(R.string.editor_title),
                tint = Color.White,
            )
        }
        IconButton(onClick = onInfoClick) {
            Icon(
                imageVector = QingIcons.Info,
                contentDescription = stringResource(R.string.viewer_info),
                tint = Color.White,
            )
        }
        Box {
            IconButton(onClick = { showOverflow = true }) {
                Icon(
                    imageVector = QingIcons.MoreVert,
                    contentDescription = null,
                    tint = Color.White,
                )
            }
            DropdownMenu(
                expanded = showOverflow,
                onDismissRequest = { showOverflow = false },
            ) {
                if (isImage) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_copy_image)) },
                        leadingIcon = { Icon(QingIcons.Copy, contentDescription = null) },
                        onClick = {
                            showOverflow = false
                            onCopyImageClick()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_print_image)) },
                        leadingIcon = { Icon(QingIcons.Print, contentDescription = null) },
                        onClick = {
                            showOverflow = false
                            onPrintClick()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.exif_set_wallpaper)) },
                        leadingIcon = { Icon(QingIcons.Wallpaper, contentDescription = null) },
                        onClick = {
                            showOverflow = false
                            onSetWallpaperClick()
                        },
                    )
                }
                if (isMotionPhoto) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.motion_export_video)) },
                        leadingIcon = { Icon(QingIcons.Download, contentDescription = null) },
                        onClick = {
                            showOverflow = false
                            onExportMotionVideoClick()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.motion_extract_still)) },
                        leadingIcon = { Icon(QingIcons.Photos, contentDescription = null) },
                        onClick = {
                            showOverflow = false
                            onExtractStillFrameClick()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_move_to_vault)) },
                    leadingIcon = { Icon(QingIcons.Lock, contentDescription = null) },
                    onClick = {
                        showOverflow = false
                        onMoveToVaultClick()
                    },
                )
                if (isCustomAlbumScope) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.custom_album_remove_item)) },
                        leadingIcon = { Icon(QingIcons.RemoveFromAlbum, contentDescription = null) },
                        onClick = {
                            showOverflow = false
                            onRemoveFromAlbumClick()
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun ViewerBottomActionCapsule(
    isFavorite: Boolean,
    onShareClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onAddToAlbumClick: () -> Unit,
    onInfoClick: () -> Unit,
    onTrashClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.FloatingNavBar,
        color = Color(0xCC1B1D22),
        contentColor = Color.White,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerCapsuleButton(
                icon = QingIcons.Share,
                label = stringResource(R.string.action_share),
                onClick = onShareClick,
            )
            ViewerCapsuleButton(
                icon = if (isFavorite) QingIcons.Favorite else QingIcons.FavoriteBorder,
                label = stringResource(
                    if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
                ),
                tint = if (isFavorite) Color(0xFFFF6B81) else Color.White,
                onClick = onFavoriteClick,
            )
            ViewerCapsuleButton(
                icon = QingIcons.AddToAlbum,
                label = stringResource(R.string.action_album_short),
                onClick = onAddToAlbumClick,
            )
            ViewerCapsuleButton(
                icon = QingIcons.Info,
                label = stringResource(R.string.viewer_info),
                onClick = onInfoClick,
            )
            ViewerCapsuleButton(
                icon = QingIcons.Delete,
                label = stringResource(R.string.action_move_to_trash),
                onClick = onTrashClick,
            )
        }
    }
}

@Composable
private fun ViewerCapsuleButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(QingShapeTokens.ThumbnailChip)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.9f),
        )
    }
}
