package io.github.wg2038.qinggallery.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.GridDensityMode

@Composable
fun QingMainTopBar(
    showDensityButton: Boolean,
    densityMode: GridDensityMode,
    onCycleDensityClick: () -> Unit,
    onThemePreviewClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = QingShapeTokens.ThumbnailChip,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = QingIcons.brandMarkPainter(),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (showDensityButton) {
            val densityLabel = when (densityMode) {
                GridDensityMode.STANDARD_3 -> stringResource(R.string.timeline_density_3)
                GridDensityMode.COMPACT_4 -> stringResource(R.string.timeline_density_4)
                GridDensityMode.MONTHLY_5 -> stringResource(R.string.timeline_density_5)
            }
            Surface(
                shape = QingShapeTokens.Pill,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 8.dp)
                    .clip(QingShapeTokens.Pill)
                    .clickable(onClick = onCycleDensityClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = QingIcons.GridView,
                        contentDescription = stringResource(R.string.timeline_density_switch),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = densityLabel,
                        style = MaterialTheme.typography.labelMedium.emphasized(),
                    )
                }
            }
        }
        FilledTonalIconButton(onClick = onThemePreviewClick) {
            Icon(
                imageVector = QingIcons.Palette,
                contentDescription = stringResource(R.string.action_theme_preview),
            )
        }
    }
}

@Composable
fun QingFloatingNavBar(
    selectedTab: QingMainTab,
    onTabSelected: (QingMainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = QingShapeTokens.FloatingNavBar,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QingMainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val pillColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0f)
                    },
                    animationSpec = QingMotionTokens.effectsDefault(),
                    label = "nav_pill_color",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = QingMotionTokens.effectsDefault(),
                    label = "nav_content_color",
                )

                Surface(
                    shape = QingShapeTokens.Pill,
                    color = pillColor,
                    contentColor = contentColor,
                    modifier = Modifier
                        .clip(QingShapeTokens.Pill)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onTabSelected(tab) },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(tab.labelRes),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(tab.labelRes),
                            style = if (selected) {
                                MaterialTheme.typography.labelLarge.emphasized()
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PhaseTwoRemainingTabPlaceholder(
    tab: QingMainTab,
    modifier: Modifier = Modifier,
) {
    val (titleRes, descRes) = when (tab) {
        QingMainTab.COLLECTIONS -> R.string.phase1_collections_placeholder_title to R.string.phase1_collections_placeholder_desc
        QingMainTab.SEARCH -> R.string.phase1_search_placeholder_title to R.string.phase1_search_placeholder_desc
        QingMainTab.PHOTOS -> R.string.phase1_collections_placeholder_title to R.string.phase1_collections_placeholder_desc
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = QingShapeTokens.HeroMemoryCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = QingExpressiveShapes.cookieNine(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            QingExpressivePill(
                text = stringResource(R.string.phase1_preview_pill),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )

            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
            )

            Text(
                text = stringResource(descRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(4.dp))
            QingExpressiveLoadingIndicator(modifier = Modifier.size(36.dp))
        }
    }
}
