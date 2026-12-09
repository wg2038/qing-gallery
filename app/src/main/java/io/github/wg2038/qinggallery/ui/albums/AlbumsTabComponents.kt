@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.albums

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns

@Composable
internal fun DeviceFoldersSectionHeader(
    albumGridColumns: AlbumGridColumns,
    onCycleColumns: () -> Unit,
    hiddenCount: Int,
    onOpenHiddenClick: () -> Unit,
) {
    val toggleDescription = stringResource(R.string.album_grid_columns_cd, albumGridColumns.columns)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.collections_albums_title),
            style = MaterialTheme.typography.titleMedium.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hiddenCount > 0) {
                QingExpressivePill(
                    text = stringResource(R.string.collections_hidden_folders, hiddenCount),
                    leadingIcon = QingIcons.VisibilityOff,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(role = Role.Button, onClick = onOpenHiddenClick),
                )
            }

            QingExpressivePill(
                text = pluralStringResource(
                    R.plurals.album_grid_columns_label,
                    albumGridColumns.columns,
                    albumGridColumns.columns,
                ),
                leadingIcon = QingIcons.GridView,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(QingShapeTokens.Pill)
                    .semantics { contentDescription = toggleDescription }
                    .qingSpringPress(role = Role.Button, onClick = onCycleColumns),
            )
        }
    }
}

/** Bare quick-entry glyph size, matched to the pill's `titleSmall` line so icon and text read as one row. */
private val AlbumsQuickPillIconSize = 20.dp

/**
 * Compact M3E full-capsule pill for the top 2x3 quick entry grid
 * (Favorites, Videos, Screenshots, Places, Trash)
 * resting on `surfaceContainerLow` with `spatialFast()` spring press feedback.
 *
 * The leading glyph is drawn bare: no badge container or polygon frame, so the pill stays a single
 * quiet surface and the icon is sized against the title instead of inside its own shape.
 */
@Composable
internal fun AlbumsQuickPill(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    countColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "albums_quick_pill_scale",
    )
    val titleStyle = MaterialTheme.typography.titleSmall.emphasized()

    Surface(
        modifier = modifier
            .height(58.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(QingShapeTokens.Pill)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = QingShapeTokens.Pill,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Bare glyph: no badge container or polygon frame, so the icon simply sits on the pill's
            // surface and is sized against the title instead of floating inside its own shape.
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(AlbumsQuickPillIconSize),
            )

            Text(
                text = title,
                style = titleStyle,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 11.sp,
                    maxFontSize = titleStyle.fontSize,
                    stepSize = 0.5.sp,
                ),
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (count != null) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                    color = countColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
