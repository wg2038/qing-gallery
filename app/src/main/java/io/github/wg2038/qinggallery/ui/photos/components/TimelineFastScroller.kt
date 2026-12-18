@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.systemGestureExclusion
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.usecase.FastScrollSection
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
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
    autoShowSuppressed: Boolean = false,
) {
    if (sections.isEmpty() || totalEntriesCount <= 12) return

    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val latestOnScrubChanged by rememberUpdatedState(onFastScrubbingChanged)

    val trackHeightState = remember { mutableIntStateOf(1) }
    var trackCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var thumbCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val isDraggingState = remember { mutableStateOf(false) }
    val dragFractionState = remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    var isScrollingNow by remember { mutableStateOf(false) }
    var lastHapticSectionIndex by remember { mutableIntStateOf(-1) }
    val scrollTargetChannel = remember(gridState) { Channel<Int>(Channel.CONFLATED) }

    val thumbHeightPx = with(density) { 48.dp.toPx() }
    val topPaddingPx = with(density) { 12.dp.toPx() }
    val bottomPaddingPx = with(density) { 96.dp.toPx() }

    val maxScrollIndexState: State<Int> = remember(gridState, totalEntriesCount) {
        derivedStateOf {
            val visibleCount = gridState.layoutInfo.visibleItemsInfo.size
                .coerceIn(1, (totalEntriesCount - 1).coerceAtLeast(1))
            (totalEntriesCount - visibleCount).coerceAtLeast(1)
        }
    }

    val scrollFractionState: State<Float> = remember(gridState, totalEntriesCount, gridIndexOffset) {
        derivedStateOf {
            if (!gridState.canScrollForward && gridState.canScrollBackward) {
                return@derivedStateOf 1f
            }
            val firstIdx = (gridState.firstVisibleItemIndex - gridIndexOffset).coerceAtLeast(0)
            val maxScrollIdx = maxScrollIndexState.value
            (firstIdx.toFloat() / maxScrollIdx.toFloat()).coerceIn(0f, 1f)
        }
    }

    val activeSectionState = remember(sections, totalEntriesCount, gridState, gridIndexOffset) {
        derivedStateOf {
            val targetEntryIndex = if (isDraggingState.value) {
                val f = dragFractionState.floatValue
                if (f >= 0.995f) {
                    (totalEntriesCount - 1).coerceAtLeast(0)
                } else {
                    (f * maxScrollIndexState.value).roundToInt()
                }
            } else {
                (gridState.firstVisibleItemIndex - gridIndexOffset).coerceAtLeast(0)
            }.coerceIn(0, (totalEntriesCount - 1).coerceAtLeast(0))
            sections[findSectionIndexForEntry(sections, targetEntryIndex).coerceAtLeast(0)]
        }
    }

    LaunchedEffect(gridState, scrollTargetChannel) {
        for (targetGridIndex in scrollTargetChannel) {
            gridState.scrollToItem(targetGridIndex)
        }
    }

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { active ->
                isScrollingNow = active
            }
    }

    LaunchedEffect(isScrollingNow, isDraggingState.value, autoShowSuppressed) {
        if (autoShowSuppressed && !isDraggingState.value) {
            visible = false
        } else if (isScrollingNow || isDraggingState.value) {
            visible = true
        } else if (visible) {
            delay(1300L)
            if (!isScrollingNow && !isDraggingState.value) {
                visible = false
            }
        }
    }

    DisposableEffect(scrollTargetChannel) {
        onDispose {
            scrollTargetChannel.close()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            latestOnScrubChanged(false)
        }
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

    val latestSections by rememberUpdatedState(sections)
    val latestTotalEntriesCount by rememberUpdatedState(totalEntriesCount)
    val latestGridIndexOffset by rememberUpdatedState(gridIndexOffset)
    val latestMaxScrollIndexState by rememberUpdatedState(maxScrollIndexState)
    val latestUsableHeightProvider by rememberUpdatedState(usableHeightProvider)
    val latestThumbOffsetYProvider by rememberUpdatedState(thumbOffsetYProvider)
    val latestScrollTargetChannel by rememberUpdatedState(scrollTargetChannel)

    fun updateDragFraction(pointerY: Float) {
        val f = ((pointerY - topPaddingPx - thumbHeightPx / 2f) / latestUsableHeightProvider())
            .coerceIn(0f, 1f)
        dragFractionState.floatValue = f
        val entryCount = latestTotalEntriesCount
        val maxScrollIndex = latestMaxScrollIndexState.value
        val targetEntryIndex = if (f >= 0.995f) {
            (entryCount - 1).coerceAtLeast(0)
        } else {
            (f * maxScrollIndex).roundToInt().coerceIn(0, (entryCount - 1).coerceAtLeast(0))
        }
        val sectionIdx = findSectionIndexForEntry(latestSections, targetEntryIndex).coerceAtLeast(0)
        if (sectionIdx != lastHapticSectionIndex) {
            lastHapticSectionIndex = sectionIdx
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        latestScrollTargetChannel.trySend(targetEntryIndex + latestGridIndexOffset)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                trackCoords = coords
            }
            .onSizeChanged {
                trackHeightState.intValue = it.height
            },
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleIn(
                initialScale = 0.85f,
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            ),
            exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + scaleOut(
                targetScale = 0.88f,
                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = 0, y = thumbOffsetYProvider()) },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = isDraggingState.value || isScrollingNow,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    FastScrollerDatePill(sectionProvider = { activeSectionState.value })
                }

                val isDragging = isDraggingState.value
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .systemGestureExclusion()
                        .onGloballyPositioned { coords ->
                            thumbCoords = coords
                        }
                        .pointerInput(scrollTargetChannel) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                visible = true
                                isDraggingState.value = true
                                latestOnScrubChanged(true)
                                lastHapticSectionIndex = -1

                                fun resolveTrackY(localPos: androidx.compose.ui.geometry.Offset): Float {
                                    val track = trackCoords
                                    val thumb = thumbCoords
                                    return if (track != null && thumb != null && track.isAttached && thumb.isAttached) {
                                        track.localPositionOf(thumb, localPos).y
                                    } else {
                                        latestThumbOffsetYProvider().toFloat() + localPos.y
                                    }
                                }

                                try {
                                    updateDragFraction(resolveTrackY(down.position))
                                    val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                                        change.consume()
                                        updateDragFraction(resolveTrackY(change.position))
                                    }
                                    if (dragStart != null) {
                                        verticalDrag(dragStart.id) { change ->
                                            change.consume()
                                            updateDragFraction(resolveTrackY(change.position))
                                        }
                                    }
                                } finally {
                                    isDraggingState.value = false
                                    latestOnScrubChanged(false)
                                }
                            }
                        }
                        .padding(end = 6.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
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
}

/**
 * Binary search over [sections] (ordered by non-decreasing [FastScrollSection.entryIndex])
 * returning the index of the last section with `entryIndex <= targetEntryIndex`,
 * or `0` when [targetEntryIndex] precedes the first section (or `-1` if [sections] is empty).
 */
internal fun findSectionIndexForEntry(
    sections: List<FastScrollSection>,
    targetEntryIndex: Int,
): Int {
    if (sections.isEmpty()) return -1
    var low = 0
    var high = sections.lastIndex
    var result = 0
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (sections[mid].entryIndex <= targetEntryIndex) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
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
