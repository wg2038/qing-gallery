package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    onBackClick: () -> Unit,
    onInfoClick: () -> Unit,
) {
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
        IconButton(onClick = onInfoClick) {
            Icon(
                imageVector = QingIcons.Info,
                contentDescription = stringResource(R.string.viewer_info),
                tint = Color.White,
            )
        }
    }
}

@Composable
fun ViewerBottomActionCapsule(
    isFavorite: Boolean,
    onShareClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onInfoClick: () -> Unit,
    onTrashClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.FloatingNavBar,
        color = Color(0xCC1B1D22),
        contentColor = Color.White,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
