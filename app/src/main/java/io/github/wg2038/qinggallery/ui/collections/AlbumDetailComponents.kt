package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

@Composable
fun TrashRetentionBanner(
    retentionDays: Int,
    expiredCount: Int,
    onCleanExpiredClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = QingShapeTokens.AlbumCard,
        color = if (expiredCount > 0) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = QingIcons.Delete,
                contentDescription = null,
                tint = if (expiredCount > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (retentionDays > 0) {
                        stringResource(R.string.trash_retention_banner, retentionDays)
                    } else {
                        stringResource(R.string.trash_retention_never_banner)
                    },
                    style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (expiredCount > 0) {
                    Text(
                        text = stringResource(R.string.trash_expired_pending_desc, expiredCount),
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            if (expiredCount > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onCleanExpiredClick,
                    shape = QingShapeTokens.Pill,
                ) {
                    Text(
                        text = stringResource(R.string.trash_clean_expired_cta),
                        style = MaterialTheme.typography.labelMedium.emphasized(),
                    )
                }
            }
        }
    }
}

@Composable
fun TrashActionBar(
    onRestoreClick: () -> Unit,
    onDeleteForeverClick: () -> Unit,
    enabled: Boolean = true,
) {
    Surface(
        shape = QingShapeTokens.FloatingNavBar,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DetailActionPill(
                icon = QingIcons.Restore,
                label = stringResource(R.string.trash_restore_action),
                tint = MaterialTheme.colorScheme.primary,
                enabled = enabled,
                onClick = onRestoreClick,
            )
            DetailActionPill(
                icon = QingIcons.DeleteForever,
                label = stringResource(R.string.trash_delete_forever_action),
                tint = MaterialTheme.colorScheme.error,
                enabled = enabled,
                onClick = onDeleteForeverClick,
            )
        }
    }
}

@Composable
fun DetailActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Column(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.42f)
            .clip(QingShapeTokens.ThumbnailChip)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall.emphasized(), color = tint)
    }
}
