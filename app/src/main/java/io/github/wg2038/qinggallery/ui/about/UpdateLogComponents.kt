@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.about

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import kotlinx.coroutines.delay

internal data class UpdateLogTabCorners(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomStart: Dp,
    val bottomEnd: Dp,
)

internal fun resolveUpdateLogTabTargetCorners(
    index: Int,
    count: Int,
    selected: Boolean,
    outerRadius: Dp = 22.dp,
    innerRadius: Dp = 8.dp,
    selectedRadius: Dp = 22.dp,
): UpdateLogTabCorners {
    if (selected || count <= 1) {
        val radius = if (selected) selectedRadius else outerRadius
        return UpdateLogTabCorners(radius, radius, radius, radius)
    }
    return when (index) {
        0 -> UpdateLogTabCorners(
            topStart = outerRadius,
            topEnd = innerRadius,
            bottomStart = outerRadius,
            bottomEnd = innerRadius,
        )
        count - 1 -> UpdateLogTabCorners(
            topStart = innerRadius,
            topEnd = outerRadius,
            bottomStart = innerRadius,
            bottomEnd = outerRadius,
        )
        else -> UpdateLogTabCorners(innerRadius, innerRadius, innerRadius, innerRadius)
    }
}

internal fun resolveUpdateLogHeaderGradientColors(colorScheme: ColorScheme): List<Color> {
    val isDark = colorScheme.surface.luminance() < 0.5f
    val startColor = colorScheme.primaryContainer
    val midColor = lerp(
        startColor,
        colorScheme.secondaryContainer,
        if (isDark) 0.35f else 0.40f,
    )
    val endColor = lerp(
        startColor,
        colorScheme.tertiaryContainer,
        if (isDark) 0.24f else 0.42f,
    )
    return listOf(startColor, midColor, endColor)
}

@Composable
internal fun UpdateLogGradientHeaderCard(
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
) {
    val brush = Brush.linearGradient(
        colors = resolveUpdateLogHeaderGradientColors(MaterialTheme.colorScheme),
    )
    Surface(
        shape = QingShapeTokens.HeroMemoryCard,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clip(QingShapeTokens.HeroMemoryCard)
            .background(brush),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.Start),
        ) {
            Surface(
                modifier = Modifier.size(52.dp),
                shape = MaterialShapes.Clover4Leaf.toShape(),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = QingIcons.NewReleases,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.brand_name_en),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // The refresh indicator lives in a permanently reserved slot at the title's far
            // right and only ever fades in place — no drop-in from the top, no layout shift when
            // it appears or leaves.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(24.dp),
            ) {
                // Fully qualified: inside this Row the RowScope.AnimatedVisibility overload would
                // otherwise shadow the top-level one intended here.
                androidx.compose.animation.AnimatedVisibility(
                    visible = isLoading,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    QingMorphingIndicator(
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun UpdateLogTabSelector(
    selectedTab: UpdateLogTab,
    onTabSelected: (UpdateLogTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = remember {
        listOf(
            UpdateLogTab.MILESTONES to R.string.updatelog_tab_milestones,
            UpdateLogTab.COMMITS to R.string.updatelog_tab_commits,
        )
    }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Dp>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tabs.forEachIndexed { idx, (tab, labelRes) ->
            val isSelected = selectedTab == tab
            val targets = resolveUpdateLogTabTargetCorners(
                index = idx,
                count = tabs.size,
                selected = isSelected,
            )
            val topStart by animateDpAsState(targets.topStart, spatialSpec, label = "updatelog_tab_ts")
            val topEnd by animateDpAsState(targets.topEnd, spatialSpec, label = "updatelog_tab_te")
            val bottomStart by animateDpAsState(targets.bottomStart, spatialSpec, label = "updatelog_tab_bs")
            val bottomEnd by animateDpAsState(targets.bottomEnd, spatialSpec, label = "updatelog_tab_be")

            val containerColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                animationSpec = effectsSpec,
                label = "updatelog_tab_container",
            )
            val contentColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = effectsSpec,
                label = "updatelog_tab_content",
            )

            val shape = RoundedCornerShape(
                topStart = topStart.coerceAtLeast(0.dp),
                topEnd = topEnd.coerceAtLeast(0.dp),
                bottomEnd = bottomEnd.coerceAtLeast(0.dp),
                bottomStart = bottomStart.coerceAtLeast(0.dp),
            )

            Surface(
                shape = shape,
                color = containerColor,
                contentColor = contentColor,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .semantics { selected = isSelected }
                    .qingSpringPress(
                        role = Role.Tab,
                        indication = null,
                        onClick = { onTabSelected(tab) },
                    ),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = if (isSelected) {
                            MaterialTheme.typography.labelLarge.emphasized()
                        } else {
                            MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TimelineNodeCard(
    index: Int,
    badgeText: String,
    dateText: String,
    title: String,
    body: String,
    isHighlightedNode: Boolean,
    showBottomConnector: Boolean,
    monospaceBadge: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val progress = remember(index) { Animatable(0f) }
    LaunchedEffect(index) {
        delay((index.coerceAtMost(8) * 35L))
        progress.animateTo(
            targetValue = 1f,
            animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * 28f
            },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(28.dp).fillMaxHeight(),
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .size(if (isHighlightedNode) 14.dp else 10.dp)
                    .clip(CircleShape)
                    .background(
                        if (isHighlightedNode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    ),
            )
            if (showBottomConnector) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .padding(top = 4.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Surface(
            shape = QingShapeTokens.AlbumCard,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 12.dp)
                .clip(QingShapeTokens.AlbumCard)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = if (isHighlightedNode) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (isHighlightedNode) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    ) {
                        Text(
                            text = badgeText,
                            style = if (monospaceBadge) {
                                MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)
                            } else {
                                MaterialTheme.typography.labelMedium.emphasized().tabularNumbers()
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                    if (dateText.isNotBlank()) {
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (body.isNotBlank()) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
