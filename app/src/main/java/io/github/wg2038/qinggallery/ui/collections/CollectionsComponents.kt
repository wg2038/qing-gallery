package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.ALBUM_COVER_TARGET_PX
import io.github.wg2038.qinggallery.data.media.MediaThumbnailModel
import io.github.wg2038.qinggallery.data.media.mediaThumbnailCacheKey
import io.github.wg2038.qinggallery.data.media.mediaThumbnailDiskCacheKey
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class AlbumCardVisualSpec(
    val outerShape: RoundedCornerShape,
    val coverShape: RoundedCornerShape,
    val cardBottomPadding: Dp,
    val textTopSpace: Dp,
    val textHorizontalPadding: Dp,
    val pinOuterPadding: Dp,
    val pinInnerPadding: Dp,
    val pinIconSize: Dp,
    val menuOuterPadding: Dp,
    val titleStyle: TextStyle,
    val countStyle: TextStyle,
)

@Composable
private fun rememberAlbumCardVisualSpec(gridColumns: AlbumGridColumns): AlbumCardVisualSpec {
    val typography = MaterialTheme.typography
    // Every card used to rebuild its shapes and text styles on each grid recomposition; the spec
    // is a pure function of the column count and the app typography.
    return remember(gridColumns, typography) {
        when (gridColumns) {
            AlbumGridColumns.TWO -> AlbumCardVisualSpec(
                outerShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 12.dp, bottomEnd = 12.dp),
                coverShape = QingShapeTokens.AlbumCard,
                cardBottomPadding = 6.dp,
                textTopSpace = 8.dp,
                textHorizontalPadding = 6.dp,
                pinOuterPadding = 10.dp,
                pinInnerPadding = 6.dp,
                pinIconSize = 14.dp,
                menuOuterPadding = 6.dp,
                titleStyle = typography.titleSmall.emphasized(),
                countStyle = typography.bodySmall.tabularNumbers(),
            )

            AlbumGridColumns.THREE -> AlbumCardVisualSpec(
                outerShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 10.dp, bottomEnd = 10.dp),
                coverShape = RoundedCornerShape(18.dp),
                cardBottomPadding = 4.dp,
                textTopSpace = 6.dp,
                textHorizontalPadding = 4.dp,
                pinOuterPadding = 7.dp,
                pinInnerPadding = 5.dp,
                pinIconSize = 12.dp,
                menuOuterPadding = 4.dp,
                titleStyle = typography.labelLarge.emphasized(),
                countStyle = typography.labelSmall.tabularNumbers(),
            )

            AlbumGridColumns.FOUR -> AlbumCardVisualSpec(
                outerShape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
                coverShape = RoundedCornerShape(14.dp),
                cardBottomPadding = 2.dp,
                textTopSpace = 4.dp,
                textHorizontalPadding = 2.dp,
                pinOuterPadding = 5.dp,
                pinInnerPadding = 4.dp,
                pinIconSize = 11.dp,
                menuOuterPadding = 4.dp,
                titleStyle = typography.labelMedium.emphasized(),
                countStyle = typography.labelSmall.copy(fontSize = 10.sp).tabularNumbers(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumBucketCard(
    album: AlbumBucket,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHide: () -> Unit,
    modifier: Modifier = Modifier,
    gridColumns: AlbumGridColumns = AlbumGridColumns.TWO,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "album_card_press_scale",
    )
    val entrySpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val entryEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val entrySpatial = remember { Animatable(1f) }
    val entryEffects = remember { Animatable(1f) }
    var previousGridColumns by remember { mutableStateOf(gridColumns) }
    LaunchedEffect(gridColumns) {
        if (previousGridColumns != gridColumns) {
            previousGridColumns = gridColumns
            entrySpatial.snapTo(0f)
            entryEffects.snapTo(0f)
            coroutineScope {
                launch { entrySpatial.animateTo(1f, entrySpatialSpec) }
                launch { entryEffects.animateTo(1f, entryEffectsSpec) }
            }
        }
    }
    val spec = rememberAlbumCardVisualSpec(gridColumns)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val scale = pressScale * lerp(0.94f, 1f, entrySpatial.value)
                scaleX = scale
                scaleY = scale
                alpha = lerp(0.85f, 1f, entryEffects.value)
                transformOrigin = TransformOrigin.Center
            }
            .clip(spec.outerShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onMenuExpandedChange(true)
                },
            )
            .padding(bottom = spec.cardBottomPadding),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(spec.coverShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AsyncImage(
                model = remember(context, album.bucketId, album.coverUri, album.coverDateModifiedSeconds) {
                    val targetPx = ALBUM_COVER_TARGET_PX
                    // Covers are plain MediaStore items: route them through the shared thumbnail
                    // fetcher (system thumbnail + bounded IO lane + thumbnail disk cache) instead of
                    // letting Coil decode the original image for a 480px card.
                    val coverMediaId = album.coverUri.substringAfterLast('/').toLongOrNull()
                    val coverModel = coverMediaId?.takeIf { it > 0L }?.let { mediaId ->
                        MediaThumbnailModel(
                            mediaId = mediaId,
                            contentUri = album.coverUri,
                            mediaType = if (album.coverUri.contains("/video/")) {
                                MediaType.VIDEO
                            } else {
                                MediaType.IMAGE
                            },
                            dateModifiedSeconds = album.coverDateModifiedSeconds,
                            targetPx = targetPx,
                        )
                    }
                    ImageRequest.Builder(context)
                        .data(coverModel ?: album.coverUri)
                        .size(targetPx, targetPx)
                        .precision(Precision.INEXACT)
                        .apply {
                            coverModel?.let {
                                val cacheKey = mediaThumbnailCacheKey(
                                    it.mediaId,
                                    it.dateModifiedSeconds,
                                    targetPx,
                                    it.mediaType,
                                )
                                val diskKey = mediaThumbnailDiskCacheKey(
                                    it.mediaId,
                                    it.dateModifiedSeconds,
                                    it.mediaType,
                                )
                                memoryCacheKey(cacheKey)
                                diskCacheKey(diskKey)
                            }
                        }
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
                        .padding(spec.pinOuterPadding),
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Icon(
                        imageVector = QingIcons.Pin,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(spec.pinInnerPadding)
                            .size(spec.pinIconSize),
                    )
                }
            }

            if (menuExpanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(spec.menuOuterPadding),
                ) {
                    DropdownMenu(
                        expanded = true,
                        onDismissRequest = { onMenuExpandedChange(false) },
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
                                onMenuExpandedChange(false)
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
                                onMenuExpandedChange(false)
                                onToggleHide()
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(spec.textTopSpace))
        Text(
            text = album.bucketName,
            style = spec.titleStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = spec.textHorizontalPadding),
        )
        Text(
            text = pluralStringResource(R.plurals.album_items_count, album.itemCount, album.itemCount),
            style = spec.countStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 8.5.sp,
                maxFontSize = spec.countStyle.fontSize,
                stepSize = 0.5.sp,
            ),
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = spec.textHorizontalPadding),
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
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.collections_hidden_sheet_title),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )

            if (hiddenAlbums.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = QingIcons.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.collections_hidden_empty_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.collections_hidden_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(hiddenAlbums, key = { it.bucketId }) { album ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = album.bucketName,
                                    style = MaterialTheme.typography.titleSmall.emphasized(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.album_items_count,
                                        album.itemCount,
                                        album.itemCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                                )
                            },
                            trailingContent = {
                                TextButton(onClick = { onUnhide(album.bucketId) }) {
                                    Text(text = stringResource(R.string.album_unhide))
                                }
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        )
                    }
                }
            }
        }
    }
}
