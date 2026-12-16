@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized

internal val SettingsItemHorizontalPadding = 16.dp
internal val SettingsItemIconSize = 22.dp
internal val SettingsItemIconTitleGap = 14.dp
internal val SettingsGroupItemGap = 2.dp
internal val M3eListOneLineMinHeight = 64.dp
internal val M3eListTwoLineMinHeight = 72.dp
internal val M3eListCompoundMinHeight = 88.dp

internal fun resolveSettingsListItemMinHeight(subtitle: String?): Dp =
    if (subtitle.isNullOrBlank()) M3eListOneLineMinHeight else M3eListTwoLineMinHeight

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

internal data class SegmentedEntry(
    val key: Any,
    val visible: Boolean,
    val content: @Composable (RoundedCornerShape) -> Unit,
)

class SettingsSegmentedGroupScope {
    internal val entries = mutableListOf<SegmentedEntry>()

    fun item(
        key: Any = entries.size,
        visible: Boolean = true,
        content: @Composable (shape: RoundedCornerShape) -> Unit,
    ) {
        entries += SegmentedEntry(key = key, visible = visible, content = content)
    }
}

/**
 * M3E segmented list container rendering independent [MaterialTheme.colorScheme.surfaceContainer]
 * cards separated by 2dp gaps with 24dp outer / 4dp inner corners and smooth conditional expand/collapse.
 */
@Composable
fun SettingsSegmentedGroup(
    modifier: Modifier = Modifier,
    content: SettingsSegmentedGroupScope.() -> Unit,
) {
    val entries = SettingsSegmentedGroupScope().apply(content).entries
    val visibleCount = entries.count { it.visible }
    var visibleIndex = 0
    Column(modifier = modifier.fillMaxWidth()) {
        entries.forEach { entry ->
            val currentPos = if (entry.visible) {
                resolveSegmentedPosition(visibleIndex++, visibleCount)
            } else {
                SegmentedItemPosition.MIDDLE
            }
            // Keep the last visible position while an item animates out so its corners do not
            // snap to MIDDLE for one frame at the start of the shrink transition.
            val rememberedPos = remember(entry.key) { mutableStateOf(currentPos) }
            if (entry.visible && rememberedPos.value != currentPos) {
                rememberedPos.value = currentPos
            }
            val shape = segmentedItemShape(if (entry.visible) currentPos else rememberedPos.value)
            val addTrailingGap = entry.visible && visibleIndex < visibleCount
            key(entry.key) {
                AnimatedVisibility(
                    visible = entry.visible,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        entry.content(shape)
                        if (addTrailingGap) {
                            Spacer(modifier = Modifier.height(SettingsGroupItemGap))
                        }
                    }
                }
            }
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
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
 * Official M3E connected [ButtonGroup] of [TonalToggleButton]s. Selected segments use the calm
 * secondary container pair, while unselected segments sit on surfaceContainerHigh so primary is
 * reserved for the page's single core CTA.
 */
@Composable
fun <T> M3eConnectedButtonGroup(
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelOf: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    ButtonGroup(
        overflowIndicator = { menuState ->
            ButtonGroupDefaults.OverflowIndicator(menuState = menuState)
        },
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SettingsGroupItemGap),
    ) {
        options.forEachIndexed { index, option ->
            val selected = option == selectedOption
            val itemModifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
            customItem(
                buttonGroupContent = {
                    val shapes = when {
                        options.size <= 1 -> ToggleButtonDefaults.shapesFor(ToggleButtonDefaults.size)
                        index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    FilledTonalToggleButton(
                        checked = selected,
                        onCheckedChange = { isChecked ->
                            if (isChecked) onOptionSelected(option)
                        },
                        shapes = shapes,
                        colors = FilledTonalToggleButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        modifier = itemModifier,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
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
                },
                menuContent = { menuState ->
                    DropdownMenuItem(
                        text = { Text(labelOf(option)) },
                        onClick = {
                            onOptionSelected(option)
                            menuState.dismiss()
                        },
                    )
                },
            )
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
                .heightIn(min = M3eListCompoundMinHeight)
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
    enabled: Boolean = true,
) {
    SettingsSegmentedCard(shape = shape, modifier = modifier) {
        SettingsSwitchRow(
            icon = icon,
            title = title,
            checked = checked,
            onCheckedChange = onCheckedChange,
            subtitle = subtitle,
            horizontalPadding = SettingsItemHorizontalPadding,
            verticalPadding = 8.dp,
            enabled = enabled,
        )
    }
}

@Composable
internal fun SettingsActionCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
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
