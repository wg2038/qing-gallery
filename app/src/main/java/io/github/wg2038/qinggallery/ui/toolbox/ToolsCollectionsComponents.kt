package io.github.wg2038.qinggallery.ui.toolbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

internal data class BentoTileSpec(
    val title: String,
    val count: Int? = null,
    val subtitle: String? = null,
    val icon: ImageVector,
    val badgeShape: Shape,
    val badgeContainerColor: Color,
    val badgeContentColor: Color,
    val cardContainerColor: Color,
    val cardContentColor: Color,
    val onClick: () -> Unit,
)

@Composable
internal fun SearchLauncherHeroBanner(
    onOpenSearch: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.FloatingNavBar,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(QingShapeTokens.FloatingNavBar)
            .qingSpringPress(onClick = onOpenSearch),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = QingExpressiveShapes.softCircle(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = QingIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.toolbox_search_shortcut_title),
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.toolbox_search_shortcut_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = QingIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun BentoHeroTileCard(
    spec: BentoTileSpec,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(QingShapeTokens.AlbumCard)
            .qingSpringPress(onClick = spec.onClick),
        shape = QingShapeTokens.AlbumCard,
        color = spec.cardContainerColor,
        contentColor = spec.cardContentColor,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = spec.badgeShape,
                    color = spec.badgeContainerColor,
                    contentColor = spec.badgeContentColor,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = spec.icon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                if (spec.count != null) {
                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = spec.cardContentColor.copy(alpha = 0.12f),
                        contentColor = spec.cardContentColor,
                    ) {
                        Text(
                            text = spec.count.toString(),
                            style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.titleMedium.emphasized(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!spec.subtitle.isNullOrBlank()) {
                    Text(
                        text = spec.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = spec.cardContentColor.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun BentoCompactTileCard(
    spec: BentoTileSpec,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(QingShapeTokens.AlbumCard)
            .qingSpringPress(onClick = spec.onClick),
        shape = QingShapeTokens.AlbumCard,
        color = spec.cardContainerColor,
        contentColor = spec.cardContentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = spec.badgeShape,
                color = spec.badgeContainerColor,
                contentColor = spec.badgeContentColor,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (spec.count != null) {
                    Text(
                        text = spec.count.toString(),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                        color = spec.cardContentColor.copy(alpha = 0.78f),
                    )
                } else if (!spec.subtitle.isNullOrBlank()) {
                    Text(
                        text = spec.subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = spec.cardContentColor.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SegmentedToolboxGroupCard(
    items: List<BentoTileSpec>,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { idx, spec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(
                            when (idx) {
                                0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                                items.lastIndex -> RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                                else -> RoundedCornerShape(4.dp)
                            },
                        )
                        .qingSpringPress(pressedScale = 0.98f, onClick = spec.onClick)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = spec.badgeShape,
                        color = spec.badgeContainerColor,
                        contentColor = spec.badgeContentColor,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = spec.title,
                            style = QingTextStyles.cardCategoryTitle(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!spec.subtitle.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = spec.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Icon(
                        imageVector = QingIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

internal fun quickCountOf(
    cards: List<io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary>,
    type: QuickCollectionType,
): Int = cards.firstOrNull { it.type == type }?.count ?: 0
