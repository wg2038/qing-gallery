package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.usecase.FastScrollSection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * High-frame-rate Google Photos-style right-edge fast scroller.
 * Defers scroll fraction & thumb offset calculations to the Layout phase (`offset { ... }`)
 * so scrolling causes zero root recompositions.
 */
@Composable
fun TimelineFastScroller(
    gridState: LazyGridState,
    sections: List<FastScrollSection>,
    gridIndexOffset: Int,
    totalEntriesCount: Int,
    modifier: Modifier = Modifier,
    onFastScrubbingChanged: (Boolean) -> Unit = {},
) {
    if (sections.isEmpty() || totalEntriesCount <= 12) return

    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val latestOnScrubChanged by rememberUpdatedState(onFastScrubbingChanged)

    val trackHeightState = remember { mutableIntStateOf(1) }
    val isDraggingState = remember { mutableStateOf(false) }
    val dragFractionState = remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    var isScrollingNow by remember { mutableStateOf(false) }
    var lastHapticSectionIndex by remember { mutableIntStateOf(-1) }

    val thumbHeightPx = with(density) { 48.dp.toPx() }
    val topPaddingPx = with(density) { 12.dp.toPx() }
    val bottomPaddingPx = with(density) { 96.dp.toPx() }

    val scrollFractionState: State<Float> = remember(gridState, totalEntriesCount, gridIndexOffset) {
        derivedStateOf {
            val firstIdx = (gridState.firstVisibleItemIndex - gridIndexOffset).coerceAtLeast(0)
            val totalSpan = (totalEntriesCount - 1).coerceAtLeast(1)
            (firstIdx.toFloat() / totalSpan.toFloat()).coerceIn(0f, 1f)
        }
    }

    val activeSectionState = remember(sections, totalEntriesCount, gridState, gridIndexOffset) {
        derivedStateOf {
            val fraction = if (isDraggingState.value) dragFractionState.floatValue else scrollFractionState.value
            val targetEntryIndex = (fraction * (totalEntriesCount - 1)).roundToInt()
            sections.lastOrNull { it.entryIndex <= targetEntryIndex } ?: sections.first()
        }
    }

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { active ->
                isScrollingNow = active
            }
    }

    LaunchedEffect(isScrollingNow, isDraggingState.value) {
        if (isScrollingNow || isDraggingState.value) {
            visible = true
        } else if (visible) {
            delay(1300L)
            if (!isScrollingNow && !isDraggingState.value) {
                visible = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { latestOnScrubChanged(false) }
    }

    val usableHeightProvider: () -> Float = remember(trackHeightState, topPaddingPx, bottomPaddingPx, thumbHeightPx) {
        { (trackHeightState.intValue - topPaddingPx - bottomPaddingPx - thumbHeightPx).coerceAtLeast(1f) }
    }

    val thumbOffsetYProvider: () -> Int = remember(
        topPaddingPx,
        usableHeightProvider,
        isDraggingState,
        dragFractionState,
        scrollFractionState,
    ) {
        {
            val fraction = if (isDraggingState.value) dragFractionState.floatValue else scrollFractionState.value
            (topPaddingPx + fraction * usableHeightProvider()).roundToInt()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { trackHeightState.intValue = it.height },
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(36.dp)
                .fillMaxHeight()
                .pointerInput(sections, totalEntriesCount, gridIndexOffset) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            visible = true
                            isDraggingState.value = true
                            latestOnScrubChanged(true)
                            val f = ((offset.y - topPaddingPx - thumbHeightPx / 2f) / usableHeightProvider())
                                .coerceIn(0f, 1f)
                            dragFractionState.floatValue = f
                            val sectionIdx = resolveSectionIndex(sections, f, totalEntriesCount)
                            lastHapticSectionIndex = sectionIdx
                            coroutineScope.launch {
                                gridState.scrollToItem(sections[sectionIdx].entryIndex + gridIndexOffset)
                            }
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val f = ((change.position.y - topPaddingPx - thumbHeightPx / 2f) / usableHeightProvider())
                                .coerceIn(0f, 1f)
                            dragFractionState.floatValue = f
                            val sectionIdx = resolveSectionIndex(sections, f, totalEntriesCount)
                            if (sectionIdx != lastHapticSectionIndex) {
                                lastHapticSectionIndex = sectionIdx
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            coroutineScope.launch {
                                gridState.scrollToItem(sections[sectionIdx].entryIndex + gridIndexOffset)
                            }
                        },
                        onDragEnd = {
                            isDraggingState.value = false
                            latestOnScrubChanged(false)
                        },
                        onDragCancel = {
                            isDraggingState.value = false
                            latestOnScrubChanged(false)
                        },
                    )
                },
        )

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(QingMotionTokens.effectsFast()) + scaleIn(
                initialScale = 0.85f,
                animationSpec = QingMotionTokens.spatialFast(),
            ),
            exit = fadeOut(QingMotionTokens.effectsDefault()) + scaleOut(
                targetScale = 0.88f,
                animationSpec = QingMotionTokens.effectsDefault(),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = 0, y = thumbOffsetYProvider()) }
                .padding(end = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = isDraggingState.value || isScrollingNow,
                    enter = fadeIn(QingMotionTokens.effectsFast()),
                    exit = fadeOut(QingMotionTokens.effectsFast()),
                ) {
                    FastScrollerDatePill(sectionProvider = { activeSectionState.value })
                }

                val isDragging = isDraggingState.value
                Surface(
                    modifier = Modifier.size(width = 34.dp, height = 48.dp),
                    shape = QingShapeTokens.FloatingNavBar,
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = if (isDragging) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shadowElevation = 2.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.DragHandleVertical,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FastScrollerDatePill(
    sectionProvider: () -> FastScrollSection,
) {
    Row {
        Surface(
            shape = QingShapeTokens.Pill,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            tonalElevation = 4.dp,
        ) {
            Text(
                text = sectionProvider().label,
                style = MaterialTheme.typography.labelLarge.emphasized(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
    }
}

private fun resolveSectionIndex(
    sections: List<FastScrollSection>,
    fraction: Float,
    totalEntriesCount: Int,
): Int {
    val targetEntry = (fraction * (totalEntriesCount - 1)).roundToInt()
    val idx = sections.indexOfLast { it.entryIndex <= targetEntry }
    return if (idx >= 0) idx else 0
}
