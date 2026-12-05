package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

internal val SettingsItemHorizontalPadding = 16.dp
internal val SettingsItemIconSize = 22.dp
internal val SettingsItemIconTitleGap = 14.dp
internal val SettingsGroupItemGap = 2.dp

internal enum class SegmentedItemPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST,
}

internal fun resolveSegmentedPosition(index: Int, count: Int): SegmentedItemPosition = when {
    count <= 1 -> SegmentedItemPosition.SINGLE
    index == 0 -> SegmentedItemPosition.FIRST
    index == count - 1 -> SegmentedItemPosition.LAST
    else -> SegmentedItemPosition.MIDDLE
}

internal fun segmentedItemShape(position: SegmentedItemPosition): RoundedCornerShape = when (position) {
    SegmentedItemPosition.SINGLE -> RoundedCornerShape(24.dp)
    SegmentedItemPosition.FIRST -> RoundedCornerShape(
        topStart = 24.dp,
        topEnd = 24.dp,
        bottomStart = 4.dp,
        bottomEnd = 4.dp,
    )
    SegmentedItemPosition.MIDDLE -> RoundedCornerShape(4.dp)
    SegmentedItemPosition.LAST -> RoundedCornerShape(
        topStart = 4.dp,
        topEnd = 4.dp,
        bottomStart = 24.dp,
        bottomEnd = 24.dp,
    )
}

internal data class ConnectedButtonCorners(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomStart: Dp,
    val bottomEnd: Dp,
)

internal fun computeConnectedButtonTargetCorners(
    index: Int,
    count: Int,
    selected: Boolean,
    outerRadius: Dp = 20.dp,
    innerRadius: Dp = 6.dp,
    selectedRadius: Dp = 24.dp,
): ConnectedButtonCorners {
    if (selected) {
        return ConnectedButtonCorners(
            topStart = selectedRadius,
            topEnd = selectedRadius,
            bottomStart = selectedRadius,
            bottomEnd = selectedRadius,
        )
    }
    if (count <= 1) {
        return ConnectedButtonCorners(outerRadius, outerRadius, outerRadius, outerRadius)
    }
    return when (index) {
        0 -> ConnectedButtonCorners(
            topStart = outerRadius,
            topEnd = innerRadius,
            bottomStart = outerRadius,
            bottomEnd = innerRadius,
        )
        count - 1 -> ConnectedButtonCorners(
            topStart = innerRadius,
            topEnd = outerRadius,
            bottomStart = innerRadius,
            bottomEnd = outerRadius,
        )
        else -> ConnectedButtonCorners(innerRadius, innerRadius, innerRadius, innerRadius)
    }
}

class SettingsSegmentedGroupScope {
    internal val items = mutableListOf<@Composable (RoundedCornerShape) -> Unit>()

    fun item(content: @Composable (shape: RoundedCornerShape) -> Unit) {
        items += content
    }
}

/**
 * M3E segmented list container rendering independent [MaterialTheme.colorScheme.surfaceContainer]
 * cards separated by 2dp gaps with 24dp outer / 4dp inner corners.
 */
@Composable
fun SettingsSegmentedGroup(
    modifier: Modifier = Modifier,
    content: SettingsSegmentedGroupScope.() -> Unit,
) {
    val entries = SettingsSegmentedGroupScope().apply(content).items
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SettingsGroupItemGap),
    ) {
        entries.forEachIndexed { index, renderItem ->
            val shape = segmentedItemShape(resolveSegmentedPosition(index, entries.size))
            renderItem(shape)
        }
    }
}

@Composable
fun SettingsSegmentedCard(
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
        content = content,
    )
}

@Composable
internal fun SettingsItemHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(SettingsItemIconSize),
        )
        Spacer(modifier = Modifier.width(SettingsItemIconTitleGap))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * M3E Connected Button Group with equal-width segments, 2dp gaps, spring corner morphing into a
 * full capsule pill on selection, and unified [MaterialTheme.colorScheme.primary] emphasis matching
 * active Switches.
 */
@Composable
fun <T> M3eConnectedButtonGroup(
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelOf: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    val spatialSpec = QingTheme.motion.defaultSpatialSpec<Dp>()
    val effectsSpec = QingTheme.motion.defaultEffectsSpec<Color>()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(SettingsGroupItemGap),
    ) {
        options.forEachIndexed { index, option ->
            val selected = option == selectedOption
            val targets = computeConnectedButtonTargetCorners(
                index = index,
                count = options.size,
                selected = selected,
            )
            val topStart by animateDpAsState(targets.topStart, spatialSpec, label = "cbg_ts")
            val topEnd by animateDpAsState(targets.topEnd, spatialSpec, label = "cbg_te")
            val bottomStart by animateDpAsState(targets.bottomStart, spatialSpec, label = "cbg_bs")
            val bottomEnd by animateDpAsState(targets.bottomEnd, spatialSpec, label = "cbg_be")

            val containerColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                animationSpec = effectsSpec,
                label = "cbg_container",
            )
            val contentColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = effectsSpec,
                label = "cbg_content",
            )

            val shape = RoundedCornerShape(
                topStart = topStart,
                topEnd = topEnd,
                bottomEnd = bottomEnd,
                bottomStart = bottomStart,
            )

            Surface(
                shape = shape,
                color = containerColor,
                contentColor = contentColor,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(shape)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onOptionSelected(option) },
                    ),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = labelOf(option),
                        style = if (selected) {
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
internal fun <T> SettingsChoiceCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelOf: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    SettingsSegmentedCard(shape = shape, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsItemHorizontalPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsItemHeader(icon = icon, title = title)
            M3eConnectedButtonGroup(
                options = options,
                selectedOption = selectedOption,
                onOptionSelected = onOptionSelected,
                labelOf = labelOf,
            )
        }
    }
}

@Composable
internal fun SettingsSwitchCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    SettingsSegmentedCard(shape = shape, modifier = modifier) {
        SettingsSwitchRow(
            icon = icon,
            title = title,
            checked = checked,
            onCheckedChange = onCheckedChange,
            subtitle = subtitle,
            horizontalPadding = SettingsItemHorizontalPadding,
            verticalPadding = 10.dp,
        )
    }
}

@Composable
internal fun SettingsActionCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    SettingsSegmentedCard(shape = shape) {
        SettingsActionRow(
            icon = icon,
            title = title,
            subtitle = subtitle,
            trailing = trailing,
            onClick = onClick,
        )
    }
}

@Composable
internal fun SettingsButtonActionCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String,
    buttonText: String,
    buttonIcon: ImageVector,
    onButtonClick: () -> Unit,
    isLoading: Boolean = false,
) {
    SettingsSegmentedCard(shape = shape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsItemHorizontalPadding, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(SettingsItemIconSize),
            )
            Spacer(modifier = Modifier.width(SettingsItemIconTitleGap))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            FilledTonalButton(
                enabled = !isLoading,
                onClick = onButtonClick,
            ) {
                if (isLoading) {
                    QingExpressiveLoadingIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        imageVector = buttonIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = buttonText, maxLines = 1)
            }
        }
    }
}

/**
 * Computes list [PaddingValues] that absorb horizontal and bottom [Scaffold] insets inside
 * scrollable content so items draw edge-to-edge behind translucent navigation bars instead of
 * clipping the list viewport above them.
 */
internal fun computeEdgeToEdgeListPadding(
    scaffoldPadding: PaddingValues,
    layoutDirection: LayoutDirection,
    horizontal: Dp = 16.dp,
    top: Dp = 8.dp,
    bottomExtra: Dp = 24.dp,
): PaddingValues = PaddingValues(
    start = horizontal + scaffoldPadding.calculateStartPadding(layoutDirection),
    top = top,
    end = horizontal + scaffoldPadding.calculateEndPadding(layoutDirection),
    bottom = scaffoldPadding.calculateBottomPadding() + bottomExtra,
)

@Composable
fun edgeToEdgeListPadding(
    scaffoldPadding: PaddingValues,
    horizontal: Dp = 16.dp,
    top: Dp = 8.dp,
    bottomExtra: Dp = 24.dp,
): PaddingValues = computeEdgeToEdgeListPadding(
    scaffoldPadding = scaffoldPadding,
    layoutDirection = LocalLayoutDirection.current,
    horizontal = horizontal,
    top = top,
    bottomExtra = bottomExtra,
)

internal fun normalizeTrashRetentionOption(days: Int): Int = when {
    days in 1..15 -> 15
    days >= 45 -> 60
    else -> 30
}
