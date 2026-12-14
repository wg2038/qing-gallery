@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

private const val TopOverlayScrimAlpha = 0.52f
private const val TopOverlayScrimMidAlpha = 0.30f
private val ActionTouchTargetSize = 48.dp

/** Idle glass alpha of the motion-photo capsule; playing switches it to the accent container. */
private const val MotionBadgeIdleAlpha = 0.78f
private const val MotionBadgeIdleBorderAlpha = 0.16f

/** Resting scale of the lit (playing) capsule: a whisper of emphasis, never a bounce. */
private const val MotionBadgePlayingScale = 1.03f

/**
 * Inner corner radius of an M3E connected button group. The public defaults expose only the
 * leading/trailing resting shapes, so the middle segments use the small inner corner token that
 * keeps them visually joined to their neighbours.
 */
private val ConnectedButtonGroupMiddleShape = RoundedCornerShape(8.dp)

/** Connected-segment touch target: comfortable width, full-height segment per M3E minimum. */
private val ConnectedButtonWidth = 56.dp
private val ConnectedButtonHeight = 52.dp

/** Icon size inside a segment, scaled with the group so the glyph does not look lost. */
private val ConnectedButtonIconSize = 24.dp

/**
 * Overflow menu only exists when it has items: wallpaper for images, export/still actions for
 * motion photos. Plain videos get no three-dot button at all instead of an empty menu.
 */
internal fun shouldShowViewerOverflowMenu(
    showOverflowMenu: Boolean,
    isImage: Boolean,
    isMotionPhoto: Boolean,
): Boolean = showOverflowMenu && (isImage || isMotionPhoto)

/**
 * Frameless M3E fullscreen viewer top bar with a center-aligned single-line date/time title,
 * motion-photo badge toggle, and overflow actions.
 */
@OptIn(ExperimentalLayoutApi::class)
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
                    0.58f to Color.Black.copy(alpha = TopOverlayScrimMidAlpha),
                    1.0f to Color.Transparent,
                ),
            )
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        ViewerTopIconButton(
            icon = QingIcons.Back,
            contentDescription = stringResource(R.string.viewer_back),
            onClick = onBackClick,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        // Date above, motion capsule below: both are centered as one unit so the capsule never
        // competes with the action buttons that flank the title. The horizontal inset matches the
        // 48dp icon buttons on either side, which keeps long dates symmetric and untruncated.
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val dateShiftPx = with(LocalDensity.current) { 8.dp.roundToPx() }
            val dateSpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
            val dateEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(
                targetState = dateText,
                transitionSpec = {
                    (
                        slideInVertically(animationSpec = dateSpatialSpec) { dateShiftPx } +
                            fadeIn(animationSpec = dateEffectsSpec)
                        ) togetherWith (
                        slideOutVertically(animationSpec = dateSpatialSpec) { -dateShiftPx } +
                            fadeOut(animationSpec = dateEffectsSpec)
                        ) using SizeTransform(clip = false)
                },
                modifier = Modifier.fillMaxWidth(),
                label = "viewer_top_date",
            ) { targetDate ->
                Text(
                    text = targetDate,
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
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AnimatedVisibility(
                visible = isMotionPhoto,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + expandVertically(
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    expandFrom = Alignment.Top,
                ),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + shrinkVertically(
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    shrinkTowards = Alignment.Top,
                ),
            ) {
                ViewerMotionCapsule(
                    isMotionPlaying = isMotionPlaying,
                    onClick = onToggleMotionPlay,
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shouldShowViewerOverflowMenu(showOverflowMenu, isImage, isMotionPhoto)) {
                Box {
                    ViewerTopIconButton(
                        icon = QingIcons.MoreVert,
                        contentDescription = stringResource(R.string.viewer_more),
                        onClick = { showOverflow = true },
                    )
                    DropdownMenu(
                        expanded = showOverflow,
                        onDismissRequest = { showOverflow = false },
                        shape = MaterialTheme.shapes.large,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 2.dp,
                        shadowElevation = 6.dp,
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
                    }
                }
            }
        }
    }
}

/**
 * Motion-photo playback capsule.
 *
 * The icon and label never change while playing: the capsule itself lights up from a translucent
 * glass surface into the accent container, which is the whole playback affordance. The visual pill
 * stays compact while [minimumInteractiveComponentSize] keeps a full 48dp accessibility target
 * around it.
 */
@Composable
private fun ViewerMotionCapsule(
    isMotionPlaying: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (isMotionPlaying) {
            scheme.primary
        } else {
            scheme.surfaceContainerHigh.copy(alpha = MotionBadgeIdleAlpha)
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "viewer_motion_badge_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isMotionPlaying) scheme.onPrimary else scheme.onSurface,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "viewer_motion_badge_fg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isMotionPlaying) {
            Color.Transparent
        } else {
            scheme.onSurface.copy(alpha = MotionBadgeIdleBorderAlpha)
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "viewer_motion_badge_border",
    )
    val playingScale by animateFloatAsState(
        targetValue = if (isMotionPlaying) MotionBadgePlayingScale else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "viewer_motion_badge_scale",
    )

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = playingScale
                scaleY = playingScale
            }
            .clip(QingShapeTokens.Pill)
            .qingSpringPress(
                pressedScale = 0.94f,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = QingShapeTokens.Pill,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = QingIcons.MotionPhoto,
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
}

/**
 * Shared enter transition for the viewer's bottom overlay bars (the action
 * capsule and the video playback capsule) using M3E expressive spatial springs.
 */
@Composable
internal fun viewerBottomOverlayEnter(): EnterTransition =
    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        initialOffsetY = { it / 2 },
    ) + scaleIn(
        initialScale = 0.88f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    )

/** Shared exit transition paired with [viewerBottomOverlayEnter]. */
@Composable
internal fun viewerBottomOverlayExit(): ExitTransition =
    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        targetOffsetY = { it / 2 },
    ) + scaleOut(
        targetScale = 0.90f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    )

/**
 * Frameless M3E connected button group for the viewer actions.
 *
 * The four segments are directly connected with [ButtonGroupDefaults.ConnectedSpaceBetween]; the
 * group deliberately has no surrounding capsule/toolbar container so the connected shapes read as a
 * single control instead of a group nested inside a second pill.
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
    val scheme = MaterialTheme.colorScheme
    val leadingShapes = IconButtonDefaults.shapes(
        shape = ButtonGroupDefaults.connectedLeadingButtonShape,
        pressedShape = ButtonGroupDefaults.connectedLeadingButtonPressShape,
    )
    val middleShapes = IconButtonDefaults.shapes(
        shape = ConnectedButtonGroupMiddleShape,
        pressedShape = ButtonGroupDefaults.connectedMiddleButtonPressShape,
    )
    val trailingShapes = IconButtonDefaults.shapes(
        shape = ButtonGroupDefaults.connectedTrailingButtonShape,
        pressedShape = ButtonGroupDefaults.connectedTrailingButtonPressShape,
    )
    val favoriteShapes = IconButtonDefaults.toggleableShapes(
        shape = ConnectedButtonGroupMiddleShape,
        pressedShape = ButtonGroupDefaults.connectedMiddleButtonPressShape,
        checkedShape = ButtonGroupDefaults.connectedButtonCheckedShape,
    )
    val actionColors = IconButtonDefaults.filledIconButtonColors(
        containerColor = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
    )
    val favoriteColors = IconButtonDefaults.filledIconToggleButtonColors(
        containerColor = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
        checkedContainerColor = scheme.secondaryContainer,
        checkedContentColor = scheme.onSecondaryContainer,
    )
    val favoriteLabel = stringResource(
        if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
    )

    val shareLabel = stringResource(R.string.action_share)
    val editLabel = stringResource(
        if (isImage) R.string.action_edit else R.string.viewer_edit_video,
    )
    val trashLabel = stringResource(R.string.action_move_to_trash)

    ButtonGroup(
        overflowIndicator = { menuState ->
            ButtonGroupDefaults.OverflowIndicator(menuState = menuState)
        },
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        customItem(
            buttonGroupContent = {
                FilledIconButton(
                    onClick = onShareClick,
                    shapes = leadingShapes,
                    modifier = Modifier
                        .width(ConnectedButtonWidth)
                        .height(ConnectedButtonHeight),
                    colors = actionColors,
                ) {
                    Icon(
                        imageVector = QingIcons.Share,
                        contentDescription = shareLabel,
                        modifier = Modifier.size(ConnectedButtonIconSize),
                    )
                }
            },
            menuContent = { menuState ->
                DropdownMenuItem(
                    text = { Text(shareLabel) },
                    onClick = {
                        menuState.dismiss()
                        onShareClick()
                    },
                )
            },
        )
        customItem(
            buttonGroupContent = {
                FilledIconButton(
                    onClick = onEditClick,
                    shapes = middleShapes,
                    modifier = Modifier
                        .width(ConnectedButtonWidth)
                        .height(ConnectedButtonHeight),
                    colors = actionColors,
                ) {
                    val iconSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                    val iconEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = isImage,
                        transitionSpec = {
                            (fadeIn(iconEffects) + scaleIn(initialScale = 0.72f, animationSpec = iconSpatial)) togetherWith
                                (fadeOut(iconEffects) + scaleOut(targetScale = 0.72f, animationSpec = iconSpatial))
                        },
                        label = "viewer_edit_icon",
                    ) { targetIsImage ->
                        Icon(
                            imageVector = if (targetIsImage) QingIcons.Tune else QingIcons.Trim,
                            contentDescription = editLabel,
                            modifier = Modifier.size(ConnectedButtonIconSize),
                        )
                    }
                }
            },
            menuContent = { menuState ->
                DropdownMenuItem(
                    text = { Text(editLabel) },
                    onClick = {
                        menuState.dismiss()
                        onEditClick()
                    },
                )
            },
        )
        customItem(
            buttonGroupContent = {
                FilledIconToggleButton(
                    checked = isFavorite,
                    onCheckedChange = { onFavoriteClick() },
                    shapes = favoriteShapes,
                    modifier = Modifier
                        .width(ConnectedButtonWidth)
                        .height(ConnectedButtonHeight),
                    colors = favoriteColors,
                ) {
                    val iconSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                    val iconEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = isFavorite,
                        transitionSpec = {
                            (fadeIn(iconEffects) + scaleIn(initialScale = 0.68f, animationSpec = iconSpatial)) togetherWith
                                (fadeOut(iconEffects) + scaleOut(targetScale = 0.68f, animationSpec = iconSpatial))
                        },
                        label = "viewer_favorite_icon",
                    ) { checked ->
                        Icon(
                            imageVector = if (checked) QingIcons.Favorite else QingIcons.FavoriteBorder,
                            contentDescription = favoriteLabel,
                            modifier = Modifier.size(ConnectedButtonIconSize),
                        )
                    }
                }
            },
            menuContent = { menuState ->
                DropdownMenuItem(
                    text = { Text(favoriteLabel) },
                    onClick = {
                        menuState.dismiss()
                        onFavoriteClick()
                    },
                )
            },
        )
        customItem(
            buttonGroupContent = {
                FilledIconButton(
                    onClick = onTrashClick,
                    shapes = trailingShapes,
                    modifier = Modifier
                        .width(ConnectedButtonWidth)
                        .height(ConnectedButtonHeight),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.error,
                    ),
                ) {
                    Icon(
                        imageVector = QingIcons.Delete,
                        contentDescription = trashLabel,
                        modifier = Modifier.size(ConnectedButtonIconSize),
                    )
                }
            },
            menuContent = { menuState ->
                DropdownMenuItem(
                    text = { Text(trashLabel) },
                    onClick = {
                        menuState.dismiss()
                        onTrashClick()
                    },
                )
            },
        )
    }
}

/** Official M3E [HorizontalFloatingToolbar] tray for trash restore and permanent delete. */
@Composable
fun ViewerTrashBottomCapsule(
    onRestoreClick: () -> Unit,
    onDeleteForeverClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
    ) {
        FilledTonalButton(
            onClick = onRestoreClick,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = QingShapeTokens.Pill,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = scheme.secondaryContainer,
                contentColor = scheme.onSecondaryContainer,
            ),
        ) {
            Icon(
                imageVector = QingIcons.Restore,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.trash_restore_action),
                style = MaterialTheme.typography.labelLarge.emphasized(),
                maxLines = 1,
            )
        }
        FilledTonalButton(
            onClick = onDeleteForeverClick,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = QingShapeTokens.Pill,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.error,
            ),
        ) {
            Icon(
                imageVector = QingIcons.DeleteForever,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.trash_delete_forever_action),
                style = MaterialTheme.typography.labelLarge.emphasized(),
                maxLines = 1,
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
            shapes = IconButtonDefaults.shapes(),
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
