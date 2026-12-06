package io.github.wg2038.qinggallery.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

private val M3eDialogShape = RoundedCornerShape(28.dp)
private val ThumbnailPreviewShape = RoundedCornerShape(16.dp)

/**
 * Capsule M3E [SnackbarHost] utilizing `inverseSurface` / `inverseOnSurface` and `inversePrimary`
 * action styling for instant Trash + Undo feedback.
 */
@Composable
fun QingM3eSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        Snackbar(
            snackbarData = data,
            shape = QingShapeTokens.Pill,
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = MaterialTheme.colorScheme.inversePrimary,
        )
    }
}

/**
 * Expressive centered confirmation dialog for irreversible permanent deletion when `MANAGE_MEDIA`
 * is granted, featuring error-container header badge, rounded thumbnail preview(s), and spring buttons.
 */
@Composable
fun PermanentDeleteConfirmDialog(
    items: List<MediaItem>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    val title = when {
        items.size == 1 && items.first().mediaType == MediaType.VIDEO ->
            stringResource(R.string.delete_forever_title_video)
        items.size == 1 ->
            stringResource(R.string.delete_forever_title_photo)
        else ->
            stringResource(R.string.delete_forever_title_multiple, items.size)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = M3eDialogShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = QingExpressiveShapes.cookieNine(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.delete_forever_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(16.dp))
                PermanentDeleteThumbnailStrip(
                    items = items,
                    context = context,
                )

                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(QingShapeTokens.Pill)
                            .qingSpringPress(
                                pressedScale = 0.94f,
                                role = Role.Button,
                                onClick = onDismiss,
                            ),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                style = MaterialTheme.typography.labelLarge.emphasized(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(QingShapeTokens.Pill)
                            .qingSpringPress(
                                pressedScale = 0.94f,
                                role = Role.Button,
                                onClick = onConfirm,
                            ),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text(
                                text = stringResource(R.string.delete_forever_confirm),
                                style = MaterialTheme.typography.labelLarge.emphasized(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermanentDeleteThumbnailStrip(
    items: List<MediaItem>,
    context: android.content.Context,
) {
    val previewLimit = if (items.size > 4) 3 else items.size
    val thumbSize = when (items.size) {
        1 -> 76.dp
        in 2..3 -> 58.dp
        else -> 52.dp
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.take(previewLimit).forEach { item ->
            Surface(
                modifier = Modifier.size(thumbSize),
                shape = ThumbnailPreviewShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                AsyncImage(
                    model = remember(item.id, item.dateModifiedSeconds, item.contentUri) {
                        ImageRequest.Builder(context)
                            .data(item.contentUri)
                            .placeholderMemoryCacheKey("ms_thumb_${item.id}_${item.dateModifiedSeconds}_360")
                            .build()
                    },
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (items.size > 4) {
            Surface(
                modifier = Modifier.size(thumbSize),
                shape = ThumbnailPreviewShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "+${items.size - 3}",
                        style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * One-time M3E onboarding prompt offered on first delete when `MANAGE_MEDIA` is not yet granted.
 */
@Composable
fun ManageMediaPromptDialog(
    onEnableClick: () -> Unit,
    onContinueSystemClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = M3eDialogShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.Verified,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.manage_media_guide_title),
                    style = MaterialTheme.typography.titleLarge.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.manage_media_guide_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(20.dp))
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(
                            pressedScale = 0.96f,
                            role = Role.Button,
                            onClick = onEnableClick,
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = stringResource(R.string.manage_media_guide_enable),
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(
                            pressedScale = 0.96f,
                            role = Role.Button,
                            onClick = onContinueSystemClick,
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = stringResource(R.string.manage_media_guide_continue),
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
