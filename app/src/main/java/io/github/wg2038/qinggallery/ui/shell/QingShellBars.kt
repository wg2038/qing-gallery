@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.shell

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRail
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveBadge
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import kotlin.math.max

internal val LocalQingNavigationBottomInset = compositionLocalOf { 0.dp }

private val NavBarHeight = 64.dp
private val NavTrayPadding = 6.dp
private val NavBarInnerHeight = 52.dp
private val NavDefaultTabHorizontalPadding = 16.dp
private val NavDefaultIconSize = 22.dp
private val NavDefaultIconTextSpacing = 6.dp
private val NavDefaultTabGap = 2.dp
private val SearchFabSize = 64.dp

internal data class FloatingNavMetrics(
    val horizontalPadding: Dp,
    val iconSize: Dp,
    val iconTextSpacing: Dp,
    val tabGap: Dp,
    val labelFontScale: Float,
)

private data class TabBounds(
    val leftPx: Float,
    val widthPx: Float,
)

/**
 * Computes responsive M3E spacing/sizing for [QingFloatingNavBar]: keeps the full 16dp horizontal
 * tab padding and 22dp icon metrics whenever they fit, and gracefully compacts padding/typography
 * on narrow 360dp viewports so all tabs stay single-line without ellipsis truncation.
 */
internal fun computeFloatingNavMetrics(
    maxBarWidthDp: Float,
    labelWidthsDp: List<Float>,
): FloatingNavMetrics {
    val fullSpec = FloatingNavMetrics(
        horizontalPadding = NavDefaultTabHorizontalPadding,
        iconSize = NavDefaultIconSize,
        iconTextSpacing = NavDefaultIconTextSpacing,
        tabGap = NavDefaultTabGap,
        labelFontScale = 1f,
    )
    if (!maxBarWidthDp.isFinite() || labelWidthsDp.isEmpty()) return fullSpec

    val tabCount = labelWidthsDp.size
    val totalLabels = labelWidthsDp.sum()
    val trayPaddingTotal = NavTrayPadding.value * 2f
    val availableInner = (maxBarWidthDp - trayPaddingTotal - 1f).coerceAtLeast(0f)

    val fullRequired = totalLabels +
        tabCount * (NavDefaultTabHorizontalPadding.value * 2f + NavDefaultIconSize.value + NavDefaultIconTextSpacing.value) +
        (tabCount - 1) * NavDefaultTabGap.value
    if (fullRequired <= availableInner) return fullSpec

    // First absorb tight width into tab horizontal padding while preserving full icon and 14sp label.
    val baseIconAndGaps = tabCount * (NavDefaultIconSize.value + NavDefaultIconTextSpacing.value) +
        (tabCount - 1) * NavDefaultTabGap.value
    val neededPadding = (availableInner - totalLabels - baseIconAndGaps) / (tabCount * 2f)
    if (neededPadding >= 10f) {
        return fullSpec.copy(horizontalPadding = neededPadding.dp)
    }

    // Compact fallback for narrower screens or wider English/scaled labels without truncation.
    val compactPadding = 10f
    val compactIcon = 20f
    val compactSpacing = 4f
    val compactGap = 2f
    val compactChrome = tabCount * (compactPadding * 2f + compactIcon + compactSpacing) +
        (tabCount - 1) * compactGap
    val textBudget = (availableInner - compactChrome).coerceAtLeast(0f)
    val fontScale = if (totalLabels > 0f) (textBudget / totalLabels).coerceIn(0.75f, 1f) else 1f
    if (totalLabels * fontScale <= textBudget + 0.5f) {
        return FloatingNavMetrics(
            horizontalPadding = compactPadding.dp,
            iconSize = compactIcon.dp,
            iconTextSpacing = compactSpacing.dp,
            tabGap = compactGap.dp,
            labelFontScale = fontScale,
        )
    }

    val ultraCompactPadding = 8f
    val ultraCompactIcon = 18f
    val ultraCompactSpacing = 3f
    val ultraChrome = tabCount * (ultraCompactPadding * 2f + ultraCompactIcon + ultraCompactSpacing) +
        (tabCount - 1) * compactGap
    val ultraBudget = (availableInner - ultraChrome).coerceAtLeast(0f)
    val ultraFontScale = if (totalLabels > 0f) (ultraBudget / totalLabels).coerceIn(0.65f, 1f) else 1f
    return FloatingNavMetrics(
        horizontalPadding = ultraCompactPadding.dp,
        iconSize = ultraCompactIcon.dp,
        iconTextSpacing = ultraCompactSpacing.dp,
        tabGap = compactGap.dp,
        labelFontScale = ultraFontScale,
    )
}

private data class QingTopBarTitle(
    val text: String,
    val order: Int,
)

@Composable
fun QingMainTopBar(
    title: String,
    titleOrder: Int,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    hasUpdateBadge: Boolean = false,
    showSettingsButton: Boolean = true,
) {
    val titleShiftPx = with(LocalDensity.current) { 24.dp.roundToPx() }
    // Top-level tab switches are decisive: the title slides on a non-overshooting spring so it lands
    // exactly once instead of springing past its resting position.
    val titleSlideSpec = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val targetTitle = QingTopBarTitle(title, titleOrder)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(68.dp)
            .padding(start = 20.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = targetTitle,
            transitionSpec = {
                val direction = if (targetState.order > initialState.order) 1 else -1
                (
                    slideInHorizontally(animationSpec = titleSlideSpec) {
                        direction * titleShiftPx
                    } + fadeIn(animationSpec = MotionScheme.expressive().fastEffectsSpec())
                ) togetherWith (
                    slideOutHorizontally(animationSpec = titleSlideSpec) {
                        -direction * titleShiftPx
                    } + fadeOut(animationSpec = MotionScheme.expressive().fastEffectsSpec())
                ) using SizeTransform(clip = false)
            },
            modifier = Modifier.weight(1f),
            label = "main_top_bar_title",
        ) { state ->
            Text(
                text = state.text,
                style = QingTextStyles.mainScreenTitle(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (showSettingsButton) {
            IconButton(onClick = onSettingsClick) {
                BadgedBox(
                    badge = {
                        QingExpressiveBadge(visible = hasUpdateBadge)
                    },
                ) {
                    Icon(
                        imageVector = QingIcons.Settings,
                        contentDescription = stringResource(R.string.action_settings),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
fun QingFloatingNavBar(
    selectedTab: QingMainTab,
    onTabSelected: (QingMainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val baseLabelStyle = MaterialTheme.typography.labelLarge.emphasized()
    val tabLabels = QingMainTab.entries.map { stringResource(it.labelRes) }

    BoxWithConstraints(modifier = modifier) {
        val maxBarWidthDp = if (maxWidth == Dp.Infinity) Float.POSITIVE_INFINITY else maxWidth.value
        val metrics = remember(maxBarWidthDp, tabLabels, baseLabelStyle, density) {
            val labelWidthsDp = tabLabels.map { label ->
                val widthPx = textMeasurer.measure(
                    text = label,
                    style = baseLabelStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
                with(density) { widthPx.toDp().value }
            }
            computeFloatingNavMetrics(
                maxBarWidthDp = maxBarWidthDp,
                labelWidthsDp = labelWidthsDp,
            )
        }
        val effectiveLabelStyle = remember(baseLabelStyle, metrics.labelFontScale) {
            if (metrics.labelFontScale >= 0.999f) {
                baseLabelStyle
            } else {
                baseLabelStyle.copy(fontSize = baseLabelStyle.fontSize * metrics.labelFontScale)
            }
        }

        val tabBounds = remember { mutableStateMapOf<QingMainTab, TabBounds>() }
        var rowWidthPx by remember { mutableFloatStateOf(0f) }
        val selectedBounds = tabBounds[selectedTab]
        val pillColor = MaterialTheme.colorScheme.secondaryContainer
        val innerHeightPx = with(density) { NavBarInnerHeight.toPx() }
        // The pill is driven by hand instead of `animateFloatAsState` so the first measurement after
        // the shell re-enters composition snaps into place: a restored ALBUMS selection must not
        // slide in from x = 0 every time the user comes back from Settings.
        // Single progress Animatable drives both offset and width in lockstep so there is no
        // dual-Animatable drift or per-frame multi-coroutine overhead at 120Hz.
        val pillProgress = remember { Animatable(1f) }
        var pillStartBounds by remember { mutableStateOf<TabBounds?>(null) }
        var pillTargetBounds by remember { mutableStateOf<TabBounds?>(null) }
        var hasInitializedPill by remember { mutableStateOf(false) }
        val pillSpec = remember {
            spring<Float>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            )
        }
        val maxRightBoundPxState = remember {
            derivedStateOf {
                max(
                    rowWidthPx,
                    tabBounds.values.maxOfOrNull { it.leftPx + it.widthPx } ?: 0f,
                )
            }
        }

        LaunchedEffect(selectedBounds) {
            val bounds = selectedBounds ?: return@LaunchedEffect
            if (!hasInitializedPill) {
                pillStartBounds = bounds
                pillTargetBounds = bounds
                pillProgress.snapTo(1f)
                hasInitializedPill = true
            } else if (pillTargetBounds != bounds) {
                val prevStart = pillStartBounds ?: bounds
                val prevTarget = pillTargetBounds ?: bounds
                val t = pillProgress.value.coerceIn(0f, 1f)
                pillStartBounds = TabBounds(
                    leftPx = lerp(prevStart.leftPx, prevTarget.leftPx, t),
                    widthPx = lerp(prevStart.widthPx, prevTarget.widthPx, t),
                )
                pillTargetBounds = bounds
                pillProgress.snapTo(0f)
                pillProgress.animateTo(1f, pillSpec)
            }
        }

        Surface(
            modifier = Modifier.height(NavBarHeight),
            shape = QingShapeTokens.FloatingNavBar,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(
                modifier = Modifier
                    .padding(NavTrayPadding)
                    .drawBehind {
                        if (!hasInitializedPill) return@drawBehind
                        val start = pillStartBounds ?: return@drawBehind
                        val target = pillTargetBounds ?: return@drawBehind
                        val t = pillProgress.value.coerceIn(0f, 1f)
                        val rawOffsetX = lerp(start.leftPx, target.leftPx, t)
                        val rawWidthPx = lerp(start.widthPx, target.widthPx, t)
                        val safeWidthPx = rawWidthPx.coerceAtLeast(0f)
                        if (safeWidthPx <= 0.5f) return@drawBehind
                        val maxOffsetX = (maxRightBoundPxState.value - safeWidthPx).coerceAtLeast(0f)
                        val safeOffsetX = rawOffsetX.coerceIn(0f, maxOffsetX)
                        val top = ((size.height - innerHeightPx) * 0.5f).coerceAtLeast(0f)
                        val radius = innerHeightPx * 0.5f
                        drawRoundRect(
                            color = pillColor,
                            topLeft = Offset(safeOffsetX, top),
                            size = Size(safeWidthPx, innerHeightPx),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                    },
            ) {

                Row(
                    modifier = Modifier.onGloballyPositioned { coordinates ->
                        val measuredWidth = coordinates.size.width.toFloat()
                        if (rowWidthPx != measuredWidth) {
                            rowWidthPx = measuredWidth
                        }
                    },
                    horizontalArrangement = Arrangement.spacedBy(metrics.tabGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QingMainTab.entries.forEachIndexed { index, tab ->
                        val selected = tab == selectedTab
                        val labelText = tabLabels[index]
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = MotionScheme.expressive().fastEffectsSpec(),
                            label = "nav_content_color",
                        )

                        Box(
                            modifier = Modifier
                                .height(NavBarInnerHeight)
                                .onGloballyPositioned { coordinates ->
                                    val nextBounds = TabBounds(
                                        leftPx = coordinates.positionInParent().x,
                                        widthPx = coordinates.size.width.toFloat(),
                                    )
                                    if (tabBounds[tab] != nextBounds) {
                                        tabBounds[tab] = nextBounds
                                    }
                                }
                                .clip(QingShapeTokens.Pill)
                                .semantics { this.selected = selected }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onTabSelected(tab) },
                                )
                                .padding(horizontal = metrics.horizontalPadding),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.iconTextSpacing),
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = labelText,
                                    tint = contentColor,
                                    modifier = Modifier.size(metrics.iconSize),
                                )
                                Text(
                                    text = labelText,
                                    style = effectiveLabelStyle,
                                    color = contentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Adaptive navigation rail for medium and expanded windows so the floating bottom capsule does not
 * float alone on wide screens. Moments moves into the rail header and both tabs keep 48dp targets.
 */
@Composable
fun QingNavigationRail(
    selectedTab: QingMainTab,
    onTabSelected: (QingMainTab) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    hasUpdateBadge: Boolean = false,
) {
    NavigationRail(
        modifier = modifier
            .fillMaxHeight()
            .navigationBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0, 0, 0, 0),
        header = {
            FilledTonalIconButton(
                onClick = onSearchClick,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = QingIcons.Moments,
                    contentDescription = stringResource(R.string.action_moments),
                )
            }
        },
    ) {
        Spacer(modifier = Modifier.weight(1f))
        QingMainTab.entries.forEach { tab ->
            NavigationRailItem(
                selected = tab == selectedTab,
                onClick = { onTabSelected(tab) },
                icon = {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                },
                label = {
                    Text(
                        text = stringResource(tab.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        FilledTonalIconButton(
            onClick = onSettingsClick,
            modifier = Modifier.size(48.dp),
        ) {
            BadgedBox(
                badge = {
                    QingExpressiveBadge(visible = hasUpdateBadge)
                },
            ) {
                Icon(
                    imageVector = QingIcons.Settings,
                    contentDescription = stringResource(R.string.action_settings),
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

/**
 * Detached M3E expressive floating Moments action button sitting alongside [QingFloatingNavBar],
 * featuring spring press feedback and organic corner-radius morphing.
 */
@Composable
fun QingFloatingSearchButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScaleState = animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = MotionScheme.expressive().fastSpatialSpec(),
        label = "moments_fab_scale",
    )
    val cornerRadiusState = animateDpAsState(
        targetValue = if (isPressed) 20.dp else 32.dp,
        animationSpec = MotionScheme.expressive().fastSpatialSpec(),
        label = "moments_fab_corner",
    )
    val shape = remember(cornerRadiusState) {
        object : Shape {
            override fun createOutline(
                size: Size,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Outline {
                val radiusPx = with(density) { cornerRadiusState.value.coerceAtLeast(0.dp).toPx() }
                return Outline.Rounded(
                    RoundRect(
                        left = 0f,
                        top = 0f,
                        right = size.width,
                        bottom = size.height,
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    ),
                )
            }
        }
    }

    Surface(
        modifier = modifier
            .size(SearchFabSize)
            .graphicsLayer {
                val s = pressScaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = shape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = QingIcons.Moments,
                contentDescription = stringResource(R.string.action_moments),
                modifier = Modifier.size(26.dp),
            )
        }
    }
}
