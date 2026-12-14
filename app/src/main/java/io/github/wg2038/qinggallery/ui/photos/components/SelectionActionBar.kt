@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

/**
 * Top selection header replacing the standard app bar during multi-select mode.
 */
@Composable
fun SelectionTopBar(
    selectedCount: Int,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(68.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClearSelection) {
                Icon(
                    imageVector = QingIcons.Close,
                    contentDescription = stringResource(R.string.selection_clear),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.selection_count, selectedCount),
                style = MaterialTheme.typography.titleLarge.emphasized().tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSelectAll) {
                Icon(
                    imageVector = QingIcons.SelectAll,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.selection_select_all),
                    style = MaterialTheme.typography.labelLarge.emphasized(),
                )
            }
        }
    }
}

/**
 * Official M3E [HorizontalFloatingToolbar] action bar substituting the bottom navigation bar in
 * selection mode. Every action is a 48dp circular IconButton; no square tray buttons remain.
 */
@Composable
fun SelectionFloatingActionBar(
    areAllSelectedFavorite: Boolean,
    onShareClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onTrashClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
    ) {
        SelectionToolbarAction(
            icon = QingIcons.Share,
            label = stringResource(R.string.action_share),
            onClick = onShareClick,
        )
        SelectionToolbarAction(
            icon = if (areAllSelectedFavorite) QingIcons.Favorite else QingIcons.FavoriteBorder,
            label = stringResource(
                if (areAllSelectedFavorite) R.string.action_unfavorite else R.string.action_favorite,
            ),
            onClick = onFavoriteClick,
        )
        SelectionToolbarAction(
            icon = QingIcons.Delete,
            label = stringResource(R.string.action_move_to_trash),
            isDestructive = true,
            onClick = onTrashClick,
        )
    }
}

@Composable
private fun SelectionToolbarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val spatialSpec = MotionScheme.expressive().fastSpatialSpec<Float>()
    val effectsSpec = MotionScheme.expressive().fastEffectsSpec<Float>()
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier
            .size(48.dp)
            .heightIn(min = 48.dp),
    ) {
        AnimatedContent(
            targetState = icon,
            transitionSpec = {
                (fadeIn(effectsSpec) + scaleIn(initialScale = 0.72f, animationSpec = spatialSpec)) togetherWith
                    (fadeOut(effectsSpec) + scaleOut(targetScale = 0.72f, animationSpec = spatialSpec))
            },
            label = "selection_action_icon",
        ) { targetIcon ->
            Icon(
                imageVector = targetIcon,
                contentDescription = label,
                tint = if (isDestructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
