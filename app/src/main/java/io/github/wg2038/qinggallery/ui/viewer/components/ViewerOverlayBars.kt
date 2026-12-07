package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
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

private const val TopOverlayScrimAlpha = 0.48f
private val ActionTouchTargetSize = 48.dp
private val ConnectedTrayPadding = 6.dp
private val ConnectedButtonSpacing = 4.dp
private val ConnectedButtonWidth = 60.dp
private val ConnectedButtonHeight = 50.dp
private val ConnectedOuterCornerRadius = 25.dp
private val ConnectedInnerCornerRadius = 10.dp

private val ConnectedStartShape = RoundedCornerShape(
    topStart = ConnectedOuterCornerRadius,
    bottomStart = ConnectedOuterCornerRadius,
    topEnd = ConnectedInnerCornerRadius,
    bottomEnd = ConnectedInnerCornerRadius,
)
private val ConnectedMiddleShape = RoundedCornerShape(ConnectedInnerCornerRadius)
private val ConnectedEndShape = RoundedCornerShape(
    topStart = ConnectedInnerCornerRadius,
    bottomStart = ConnectedInnerCornerRadius,
    topEnd = ConnectedOuterCornerRadius,
    bottomEnd = ConnectedOuterCornerRadius,
)

/**
 * Frameless M3E fullscreen viewer top bar with a center-aligned single-line date/time title,
 * motion-photo badge toggle, and overflow actions.
 */
@Composable
fun ViewerTopOverlayBar(
    dateText: String,
    isMotionPhoto: Boolean,
    isMotionPlaying: Boolean,
    isImage: Boolean,
    onBackClick: () -> Unit,
    onToggleMotionPlay: () -> Unit,
    onSetWallpaperClick: () -> Unit,
    onExportMotionVideoClick: () -> Unit,
    onExtractStillFrameClick: () -> Unit,
    onMoveToVaultClick: () -> Unit,
    modifier: Modifier = Modifier,
    showOverflowMenu: Boolean = true,
) {
    var showOverflow by remember { mutableStateOf(false) }
    val titleStyle = MaterialTheme.typography.titleMedium
        .emphasized()
        .tabularNumbers()
        .copy(
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.38f),
                offset = Offset(0f, 1f),
                blurRadius = 4f,
            ),
        )

    Box(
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
    ) {
        ViewerTopIconButton(
            icon = QingIcons.Back,
            contentDescription = stringResource(R.string.viewer_back),
            onClick = onBackClick,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Text(
            text = dateText,
            style = titleStyle,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 12.sp,
                maxFontSize = titleStyle.fontSize,
                stepSize = 0.5.sp,
            ),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = if (isMotionPhoto) 108.dp else 56.dp),
        )
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isMotionPhoto) {
                val motionContainerColor by animateColorAsState(
                    targetValue = if (isMotionPlaying) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                    },
                    animationSpec = QingTheme.motion.defaultEffectsSpec(),
                    label = "viewer_motion_badge_bg",
                )
                val motionContentColor by animateColorAsState(
                    targetValue = if (isMotionPlaying) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = QingTheme.motion.defaultEffectsSpec(),
                    label = "viewer_motion_badge_fg",
                )
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = motionContainerColor,
                    contentColor = motionContentColor,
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
            if (showOverflowMenu) {
                Box {
                    ViewerTopIconButton(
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
    }
}

/**
 * M3E 4-key Connected Button Group floating capsule (Share -> Edit -> Favorite -> Delete)
 * featuring outer-pill / inner-squircle geometry, shape-morphing Favorite activation,
 * semantic error-tinted Trash action, native M3 ripple, and tactile spring press scale.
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
    Surface(
        modifier = modifier,
        shape = QingShapeTokens.Pill,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(ConnectedTrayPadding),
            horizontalArrangement = Arrangement.spacedBy(ConnectedButtonSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerConnectedIconButton(
                icon = QingIcons.Share,
                label = stringResource(R.string.action_share),
                shape = ConnectedStartShape,
                contentColor = MaterialTheme.colorScheme.onSurface,
                onClick = onShareClick,
            )
            ViewerConnectedIconButton(
                icon = if (isImage) QingIcons.Tune else QingIcons.Trim,
                label = stringResource(
                    if (isImage) R.string.action_edit else R.string.viewer_edit_video,
                ),
                shape = ConnectedMiddleShape,
                contentColor = MaterialTheme.colorScheme.onSurface,
                onClick = onEditClick,
            )
            ViewerFavoriteMorphButton(
                isFavorite = isFavorite,
                onClick = onFavoriteClick,
            )
            ViewerConnectedIconButton(
                icon = QingIcons.Delete,
                label = stringResource(R.string.action_move_to_trash),
                shape = ConnectedEndShape,
                contentColor = MaterialTheme.colorScheme.error,
                onClick = onTrashClick,
            )
        }
    }
}

/**
 * M3E 2-key Connected Button Group capsule for Trash items (Restore & Permanent Delete).
 */
@Composable
fun ViewerTrashBottomCapsule(
    onRestoreClick: () -> Unit,
    onDeleteForeverClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = QingShapeTokens.Pill,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(ConnectedTrayPadding),
            horizontalArrangement = Arrangement.spacedBy(ConnectedButtonSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerTrashCapsuleButton(
                icon = QingIcons.Restore,
                label = stringResource(R.string.trash_restore_action),
                shape = ConnectedStartShape,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = onRestoreClick,
            )
            ViewerTrashCapsuleButton(
                icon = QingIcons.DeleteForever,
                label = stringResource(R.string.trash_delete_forever_action),
                shape = ConnectedEndShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.error,
                onClick = onDeleteForeverClick,
            )
        }
    }
}

@Composable
private fun ViewerTrashCapsuleButton(
    icon: ImageVector,
    label: String,
    shape: Shape,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = QingTheme.motion.fastSpatialSpec(),
        label = "viewer_trash_btn_press_scale",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier
            .height(ConnectedButtonHeight)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.emphasized(),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ViewerTopIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ViewerActionTooltip(
        label = contentDescription,
        above = false,
        modifier = modifier,
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(ActionTouchTargetSize),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun ViewerConnectedIconButton(
    icon: ImageVector,
    label: String,
    shape: Shape,
    contentColor: Color,
    onClick: () -> Unit,
) {
    ViewerConnectedActionButton(
        label = label,
        shape = shape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = contentColor,
        onClick = onClick,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(22.dp),
        )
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
        targetValue = if (isFavorite) ConnectedOuterCornerRadius else ConnectedInnerCornerRadius,
        animationSpec = QingTheme.motion.defaultSpatialSpec(),
        label = "viewer_fav_corner_radius",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isFavorite) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = QingTheme.motion.defaultEffectsSpec(),
        label = "viewer_fav_container_color",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isFavorite) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = QingTheme.motion.defaultEffectsSpec(),
        label = "viewer_fav_content_color",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (isFavorite) 1.08f else 1f,
        animationSpec = QingTheme.motion.fastSpatialSpec(),
        label = "viewer_fav_icon_scale",
    )

    ViewerConnectedActionButton(
        label = label,
        shape = RoundedCornerShape(morphCornerRadius.coerceAtLeast(0.dp)),
        containerColor = containerColor,
        contentColor = contentColor,
        onClick = onClick,
    ) {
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

@Composable
private fun ViewerConnectedActionButton(
    label: String,
    shape: Shape,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = QingTheme.motion.fastSpatialSpec(),
        label = "viewer_connected_btn_press_scale",
    )

    ViewerActionTooltip(
        label = label,
        above = true,
    ) {
        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            modifier = Modifier
                .size(width = ConnectedButtonWidth, height = ConnectedButtonHeight)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                iconContent()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerActionTooltip(
    label: String,
    modifier: Modifier = Modifier,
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
        modifier = modifier,
        content = content,
    )
}
