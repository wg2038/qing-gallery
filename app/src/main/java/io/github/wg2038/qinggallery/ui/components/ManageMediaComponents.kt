@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

private val M3eDialogShape = RoundedCornerShape(28.dp)

private class ActiveSnackbarHolder {
    var data: SnackbarData? = null
}

/**
 * Capsule M3E [SnackbarHost] utilizing `inverseSurface` / `inverseOnSurface` and `inversePrimary`
 * action styling for instant Trash + Undo feedback.
 *
 * [bottomClearance] seeds each newly presented snackbar at its final resting offset so exiting
 * floating toolbars never cause a pop-and-drop jump, while still smoothly shifting a snackbar
 * that is already visible when surrounding chrome changes.
 */
@Composable
fun QingM3eSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    bottomClearance: Dp = 0.dp,
) {
    val activeHolder = remember { ActiveSnackbarHolder() }
    val activeSnackbarKey = hostState.currentSnackbarData
        ?.also { activeHolder.data = it }
        ?: activeHolder.data
    val clearanceAnim = remember(activeSnackbarKey) {
        Animatable(bottomClearance, Dp.VectorConverter)
    }
    val latestClearance by rememberUpdatedState(bottomClearance)
    LaunchedEffect(activeSnackbarKey, bottomClearance) {
        if (clearanceAnim.targetValue != latestClearance) {
            clearanceAnim.animateTo(
                targetValue = latestClearance,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    SnackbarHost(
        hostState = hostState,
        modifier = modifier.padding(bottom = clearanceAnim.value.coerceAtLeast(0.dp)),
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
 * Expressive centered confirmation dialog for irreversible permanent deletion from Trash.
 */
@Composable
fun PermanentDeleteConfirmDialog(
    items: List<MediaItem>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    val title = when {
        items.size == 1 && items.first().mediaType == MediaType.VIDEO ->
            stringResource(R.string.delete_forever_title_video)
        items.size == 1 ->
            stringResource(R.string.delete_forever_title_photo)
        else ->
            pluralStringResource(R.plurals.delete_forever_title_multiple, items.size, items.size)
    }
    MediaDestructiveConfirmDialog(
        icon = QingIcons.DeleteForever,
        title = title,
        description = stringResource(R.string.delete_forever_desc),
        confirmText = stringResource(R.string.delete_forever_confirm),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun MediaDestructiveConfirmDialog(
    icon: ImageVector,
    title: String,
    description: String,
    confirmText: String,
    onConfirm: () -> Unit,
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
                    modifier = Modifier.size(52.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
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
                    text = description,
                    style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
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
                                text = confirmText,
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
