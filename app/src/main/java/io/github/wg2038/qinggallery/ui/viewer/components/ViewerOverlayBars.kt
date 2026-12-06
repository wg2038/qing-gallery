package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

private const val TopOverlayScrimAlpha = 0.38f
private val OverlayTonalButtonBackdrop = Color.Black.copy(alpha = 0.36f)
private val OverlaySubtleBorderColor = Color.White.copy(alpha = 0.08f)
private val TopCircleVisualSize = 40.dp
private val ActionTouchTargetSize = 48.dp
private val BottomToolbarHeight = 56.dp
private val FavoriteMorphSize = 44.dp
private val FavoriteExpandedRadius = 16.dp
private val CompanionFabSize = 56.dp
private val CompanionFabShape = RoundedCornerShape(18.dp)

@Composable
fun ViewerTopOverlayBar(
    dateText: String,
    counterText: String,
    isMotionPhoto: Boolean,
    isMotionPlaying: Boolean,
    isImage: Boolean,
    onBackClick: () -> Unit,
    onToggleMotionPlay: () -> Unit,
    onInfoClick: () -> Unit,
    onCopyImageClick: () -> Unit,
    onPrintClick: () -> Unit,
    onSetWallpaperClick: () -> Unit,
    onExportMotionVideoClick: () -> Unit,
    onExtractStillFrameClick: () -> Unit,
    onMoveToVaultClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showOverflow by remember { mutableStateOf(false) }
    val titleStyle = MaterialTheme.typography.titleSmall
        .emphasized()
        .tabularNumbers()
        .copy(
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.38f),
                offset = Offset(0f, 1f),
                blurRadius = 4f,
            ),
        )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = TopOverlayScrimAlpha),
                    1.0f to Color.Transparent,
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ViewerTopTonalCircleButton(
            icon = QingIcons.Back,
            contentDescription = stringResource(R.string.viewer_back),
            onClick = onBackClick,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = dateText,
                style = titleStyle,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 11.sp,
                    maxFontSize = titleStyle.fontSize,
                    stepSize = 0.5.sp,
                ),
            )
            if (counterText.isNotEmpty()) {
                Text(
                    text = counterText,
                    style = MaterialTheme.typography.labelSmall.tabularNumbers().copy(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.35f),
                            offset = Offset(0f, 1f),
                            blurRadius = 3f,
                        ),
                    ),
                    color = Color.White.copy(alpha = 0.80f),
                    maxLines = 1,
                )
            }
        }
        if (isMotionPhoto) {
            val motionContainerColor by animateColorAsState(
                targetValue = if (isMotionPlaying) {
                    MaterialTheme.colorScheme.primary
                } else {
                    OverlayTonalButtonBackdrop
                },
                animationSpec = QingTheme.motion.defaultEffectsSpec(),
                label = "viewer_motion_badge_bg",
            )
            val motionContentColor by animateColorAsState(
                targetValue = if (isMotionPlaying) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    Color.White
                },
                animationSpec = QingTheme.motion.defaultEffectsSpec(),
                label = "viewer_motion_badge_fg",
            )
            Surface(
                shape = QingShapeTokens.Pill,
                color = motionContainerColor,
                contentColor = motionContentColor,
                border = if (isMotionPlaying) null else BorderStroke(1.dp, OverlaySubtleBorderColor),
                modifier = Modifier
                    .padding(end = 4.dp)
                    .clip(QingShapeTokens.Pill)
                    .qingSpringPress(
                        pressedScale = 0.94f,
                        role = Role.Button,
                        onClick = onToggleMotionPlay,
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        ViewerTopTonalCircleButton(
            icon = QingIcons.Info,
            contentDescription = stringResource(R.string.viewer_info),
            onClick = onInfoClick,
        )
        Box {
            ViewerTopTonalCircleButton(
                icon = QingIcons.MoreVert,
                contentDescription = stringResource(R.string.viewer_more),
                onClick = { showOverflow = true },
            )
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
            }
        }
    }
}

/**
 * M3E Horizontal Floating Toolbar (Share / Favorite / Trash) paired with a detached
 * primary-container Companion Squircle FAB for editing photos or trimming videos.
 */
@Composable
fun ViewerBottomActionCapsule(
    isFavorite: Boolean,
    isImage: Boolean,
    onShareClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onTrashClick: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.height(BottomToolbarHeight),
            shape = QingShapeTokens.Pill,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.88f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, OverlaySubtleBorderColor),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ViewerToolbarIconButton(
                    icon = QingIcons.Share,
                    contentDescription = stringResource(R.string.action_share),
                    onClick = onShareClick,
                )
                ViewerFavoriteMorphButton(
                    isFavorite = isFavorite,
                    onClick = onFavoriteClick,
                )
                ViewerToolbarIconButton(
                    icon = QingIcons.Delete,
                    contentDescription = stringResource(R.string.action_move_to_trash),
                    onClick = onTrashClick,
                )
            }
        }

        ViewerCompanionEditFab(
            isImage = isImage,
            onClick = onEditClick,
        )
    }
}

@Composable
private fun ViewerTopTonalCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    ViewerActionTooltip(
        label = contentDescription,
        above = false,
    ) {
        Box(
            modifier = Modifier
                .size(ActionTouchTargetSize)
                .qingSpringPress(
                    pressedScale = 0.90f,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.size(TopCircleVisualSize),
                shape = QingShapeTokens.Pill,
                color = OverlayTonalButtonBackdrop,
                contentColor = Color.White,
                border = BorderStroke(1.dp, OverlaySubtleBorderColor),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = contentDescription,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewerToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    ViewerActionTooltip(
        label = contentDescription,
        above = true,
    ) {
        Box(
            modifier = Modifier
                .size(ActionTouchTargetSize)
                .clip(QingShapeTokens.Pill)
                .qingSpringPress(
                    pressedScale = 0.88f,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ViewerFavoriteMorphButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(
        if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
    )
    val morphCornerRadius by animateDpAsState(
        targetValue = if (isFavorite) FavoriteExpandedRadius else FavoriteMorphSize / 2,
        animationSpec = QingTheme.motion.defaultSpatialSpec(),
        label = "viewer_fav_corner_radius",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isFavorite) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0f)
        },
        animationSpec = QingTheme.motion.defaultEffectsSpec(),
        label = "viewer_fav_container_color",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isFavorite) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = QingTheme.motion.defaultEffectsSpec(),
        label = "viewer_fav_content_color",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (isFavorite) 1.06f else 1f,
        animationSpec = QingTheme.motion.fastSpatialSpec(),
        label = "viewer_fav_icon_scale",
    )
    val morphShape = RoundedCornerShape(morphCornerRadius)

    ViewerActionTooltip(
        label = label,
        above = true,
    ) {
        Box(
            modifier = Modifier
                .size(ActionTouchTargetSize)
                .qingSpringPress(
                    pressedScale = 0.88f,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.size(FavoriteMorphSize),
                shape = morphShape,
                color = containerColor,
                contentColor = contentColor,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Crossfade(
                        targetState = isFavorite,
                        animationSpec = QingTheme.motion.fastEffectsSpec(),
                        label = "viewer_fav_icon_crossfade",
                    ) { favorited ->
                        Icon(
                            imageVector = if (favorited) QingIcons.Favorite else QingIcons.FavoriteBorder,
                            contentDescription = label,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerCompanionEditFab(
    isImage: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(
        if (isImage) R.string.action_edit else R.string.viewer_edit_video,
    )
    ViewerActionTooltip(
        label = label,
        above = true,
    ) {
        Surface(
            modifier = Modifier
                .size(CompanionFabSize)
                .clip(CompanionFabShape)
                .qingSpringPress(
                    pressedScale = 0.92f,
                    role = Role.Button,
                    onClick = onClick,
                ),
            shape = CompanionFabShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = QingIcons.Edit,
                    contentDescription = label,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerActionTooltip(
    label: String,
    above: Boolean = true,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            positioning = if (above) TooltipAnchorPosition.Above else TooltipAnchorPosition.Below,
        ),
        tooltip = {
            PlainTooltip {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        },
        state = rememberTooltipState(),
        content = content,
    )
}
