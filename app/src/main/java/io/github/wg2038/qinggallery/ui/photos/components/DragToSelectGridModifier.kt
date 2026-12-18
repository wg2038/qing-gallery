package io.github.wg2038.qinggallery.ui.photos.components

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.domain.usecase.ViewerGestureMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Conflict-free two-finger pinch detector backed by [ModifierNodeElement] (zero `Modifier.composed`
 * allocation overhead). Leaves single-finger vertical scrolling untouched, reports the normalized
 * finger centroid as the zoom pivot, allows starting a fresh pinch if one finger stays planted and
 * the second finger lifts and returns, and consumes all remaining pointer events until every finger
 * lifts so a lingering single finger can never scroll or pop up the fast scrollbar.
 */
fun Modifier.timelinePinchZoom(
    enabled: Boolean,
    onZoomDelta: (zoom: Float) -> Unit,
    onPinchEnd: () -> Unit,
    onPinchStart: (pivotX: Float, pivotY: Float) -> Unit = { _, _ -> },
): Modifier = this.then(
    TimelinePinchZoomElement(
        enabled = enabled,
        onZoomDelta = onZoomDelta,
        onPinchEnd = onPinchEnd,
        onPinchStart = onPinchStart,
    ),
)

private data class TimelinePinchZoomElement(
    val enabled: Boolean,
    val onZoomDelta: (zoom: Float) -> Unit,
    val onPinchEnd: () -> Unit,
    val onPinchStart: (pivotX: Float, pivotY: Float) -> Unit,
) : ModifierNodeElement<TimelinePinchZoomNode>() {
    override fun create(): TimelinePinchZoomNode = TimelinePinchZoomNode(
        enabled = enabled,
        onZoomDelta = onZoomDelta,
        onPinchEnd = onPinchEnd,
        onPinchStart = onPinchStart,
    )

    override fun update(node: TimelinePinchZoomNode) {
        node.enabled = enabled
        node.onZoomDelta = onZoomDelta
        node.onPinchEnd = onPinchEnd
        node.onPinchStart = onPinchStart
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "timelinePinchZoom"
        properties["enabled"] = enabled
    }
}

private class TimelinePinchZoomNode(
    var enabled: Boolean,
    var onZoomDelta: (zoom: Float) -> Unit,
    var onPinchEnd: () -> Unit,
    var onPinchStart: (pivotX: Float, pivotY: Float) -> Unit,
) : DelegatingNode() {
    init {
        delegate(
            SuspendingPointerInputModifierNode {
                val pinchTouchSlop = viewConfiguration.touchSlop * 1.5f
                val minSpanPx = 48.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var isPinching = false
                    var hasPinchedInSequence = false
                    var accumulatedSpanDelta = 0f

                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (!enabled) {
                                if (isPinching) {
                                    isPinching = false
                                    onPinchEnd()
                                }
                                continue
                            }
                            val pressedChanges = event.changes.filter { it.pressed }
                            var justStartedPinch = false
                            if (pressedChanges.size >= 2) {
                                val previousSpan = event.calculateCentroidSize(useCurrent = false) * 2f
                                val currentSpan = event.calculateCentroidSize(useCurrent = true) * 2f
                                if (!isPinching) {
                                    if (previousSpan > 0f && currentSpan > 0f) {
                                        val effectivePrev = max(previousSpan, minSpanPx)
                                        val effectiveCurr = max(currentSpan, minSpanPx)
                                        accumulatedSpanDelta += abs(effectiveCurr - effectivePrev)
                                    }
                                    if (accumulatedSpanDelta >= pinchTouchSlop) {
                                        isPinching = true
                                        hasPinchedInSequence = true
                                        justStartedPinch = true
                                        val cx = pressedChanges.sumOf { it.position.x.toDouble() } / pressedChanges.size
                                        val cy = pressedChanges.sumOf { it.position.y.toDouble() } / pressedChanges.size
                                        val w = size.width.coerceAtLeast(1)
                                        val h = size.height.coerceAtLeast(1)
                                        onPinchStart(
                                            (cx / w).toFloat().coerceIn(0f, 1f),
                                            (cy / h).toFloat().coerceIn(0f, 1f),
                                        )
                                    }
                                }
                                // Once two fingers have crossed the pinch threshold, consume EVERY
                                // pointer event until all fingers lift off so a lingering single
                                // finger can never fling the grid or pop up the fast scrollbar.
                                if (hasPinchedInSequence) {
                                    event.changes.forEach { it.consume() }
                                }
                                if (isPinching && !justStartedPinch) {
                                    val zoom = ViewerGestureMath.computeSafePinchZoom(
                                        previousSpan = previousSpan,
                                        currentSpan = currentSpan,
                                        minSpanPx = minSpanPx,
                                    )
                                    if (zoom != 1f) {
                                        onZoomDelta(zoom)
                                    }
                                }
                            } else {
                                accumulatedSpanDelta = 0f
                                if (hasPinchedInSequence) {
                                    event.changes.forEach { it.consume() }
                                }
                                if (isPinching) {
                                    isPinching = false
                                    onPinchEnd()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        if (isPinching) {
                            isPinching = false
                            onPinchEnd()
                        }
                    }
                }
            },
        )
    }
}

/**
 * Google Photos-style long-press + drag-to-select across grid rows/columns with smooth edge auto-scroll.
 */
fun Modifier.dragToSelectTimeline(
    gridState: LazyGridState,
    entries: List<TimelineEntry>,
    gridIndexOffset: Int,
    currentSelectedIds: Set<Long>,
    coroutineScope: CoroutineScope,
    onApplyRangeSelection: (rangeIds: List<Long>, baselineSelectedIds: Set<Long>) -> Unit,
): Modifier = composed {
    val haptics = LocalHapticFeedback.current
    val latestEntries by rememberUpdatedState(entries)
    val latestOffset by rememberUpdatedState(gridIndexOffset)
    val latestSelected by rememberUpdatedState(currentSelectedIds)
    val latestApply by rememberUpdatedState(onApplyRangeSelection)

    pointerInput(gridState, coroutineScope) {
        var anchorMediaId: Long? = null
        var baselineSelection: Set<Long> = emptySet()
        var autoScrollSpeed = 0f
        var autoScrollJob: Job? = null
        var lastPointerY = 0f
        var lastPointerX = 0f

        fun updateSelectionAt(position: Offset) {
            val anchorId = anchorMediaId ?: return
            val entriesSnapshot = latestEntries
            val anchor = findMediaEntryIndexById(entriesSnapshot, anchorId) ?: return
            val hitEntryIdx = hitTestMediaEntryIndex(
                gridState = gridState,
                entries = entriesSnapshot,
                gridIndexOffset = latestOffset,
                position = position,
                allowNearestFallback = true,
            ) ?: return
            val start = min(anchor, hitEntryIdx)
            val end = max(anchor, hitEntryIdx)
            val rangeIds = collectMediaIdsInRange(entriesSnapshot, start, end)
            latestApply(rangeIds, baselineSelection)
        }

        try {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.isConsumed) return@awaitEachGesture
                val deadlineMs = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                var currentPos = down.position
                var cancelledBeforeLongPress = false

                while (true) {
                    val remainingMs = deadlineMs - SystemClock.uptimeMillis()
                    if (remainingMs <= 0L) break
                    val event = withTimeoutOrNull(remainingMs) {
                        awaitPointerEvent(PointerEventPass.Initial)
                    } ?: break
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size != 1 || pressed.first().id != down.id) {
                        cancelledBeforeLongPress = true
                        break
                    }
                    val change = pressed.first()
                    if (change.isConsumed) {
                        cancelledBeforeLongPress = true
                        break
                    }
                    currentPos = change.position
                    if ((currentPos - down.position).getDistance() > viewConfiguration.touchSlop) {
                        cancelledBeforeLongPress = true
                        break
                    }
                }

                if (cancelledBeforeLongPress) return@awaitEachGesture

                val entriesAtLongPress = latestEntries
                val hitIdx = hitTestMediaEntryIndex(
                    gridState = gridState,
                    entries = entriesAtLongPress,
                    gridIndexOffset = latestOffset,
                    position = currentPos,
                    allowNearestFallback = false,
                ) ?: return@awaitEachGesture

                val initialId = (entriesAtLongPress[hitIdx] as TimelineEntry.MediaTile).media.id
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                anchorMediaId = initialId
                baselineSelection = latestSelected
                lastPointerX = currentPos.x
                lastPointerY = currentPos.y
                latestApply(listOf(initialId), baselineSelection)

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // Consume every change on Initial pass — including the final UP event — so
                    // child MediaGridTile.clickable never fires a click when the user lifts after
                    // a stationary long press.
                    event.changes.forEach { it.consume() }
                    val activeChange = event.changes.firstOrNull { it.id == down.id && it.pressed }
                        ?: event.changes.firstOrNull { it.pressed }
                        ?: break

                    lastPointerX = activeChange.position.x
                    lastPointerY = activeChange.position.y
                    updateSelectionAt(activeChange.position)

                    val viewportHeight = gridState.layoutInfo.viewportSize.height.toFloat()
                    autoScrollSpeed = computeDragAutoScrollSpeed(
                        pointerY = activeChange.position.y,
                        viewportHeight = viewportHeight,
                        edgeZonePx = 56.dp.toPx(),
                        maxSpeedPx = 10.dp.toPx(),
                    )

                    if (autoScrollSpeed != 0f && autoScrollJob == null) {
                        autoScrollJob = coroutineScope.launch {
                            while (isActive && autoScrollSpeed != 0f) {
                                gridState.scrollBy(autoScrollSpeed)
                                updateSelectionAt(Offset(lastPointerX, lastPointerY))
                                delay(16L)
                            }
                        }
                    } else if (autoScrollSpeed == 0f) {
                        autoScrollJob?.cancel()
                        autoScrollJob = null
                    }
                }

                anchorMediaId = null
                autoScrollSpeed = 0f
                autoScrollJob?.cancel()
                autoScrollJob = null
            }
        } finally {
            // The grid left composition mid-gesture: stop the 16ms auto-scroll
            // loop instead of leaking it against a stale grid state.
            autoScrollJob?.cancel()
            autoScrollJob = null
        }
    }
}

/**
 * Computes the per-frame auto-scroll delta when dragging near the top or bottom edge of the grid.
 * Both the edge zone and maximum speed are passed in density-scaled pixels, and the speed is
 * clamped to `[-maxSpeedPx, +maxSpeedPx]` so dragging outside the viewport never accelerates
 * unboundedly.
 */
internal fun computeDragAutoScrollSpeed(
    pointerY: Float,
    viewportHeight: Float,
    edgeZonePx: Float,
    maxSpeedPx: Float,
): Float {
    if (viewportHeight <= 0f || edgeZonePx <= 0f || maxSpeedPx <= 0f) return 0f
    val effectiveEdge = min(edgeZonePx, viewportHeight / 2f)
    return when {
        pointerY < effectiveEdge -> {
            val intensity = ((effectiveEdge - pointerY) / effectiveEdge).coerceIn(0f, 1f)
            -intensity * maxSpeedPx
        }

        pointerY > viewportHeight - effectiveEdge -> {
            val intensity = ((pointerY - (viewportHeight - effectiveEdge)) / effectiveEdge).coerceIn(0f, 1f)
            intensity * maxSpeedPx
        }

        else -> 0f
    }
}

internal fun findMediaEntryIndexById(
    entries: List<TimelineEntry>,
    mediaId: Long,
): Int? {
    for (i in entries.indices) {
        val entry = entries[i]
        if (entry is TimelineEntry.MediaTile && entry.media.id == mediaId) {
            return i
        }
    }
    return null
}

private fun hitTestMediaEntryIndex(
    gridState: LazyGridState,
    entries: List<TimelineEntry>,
    gridIndexOffset: Int,
    position: Offset,
    allowNearestFallback: Boolean,
): Int? {
    val visible = gridState.layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return null

    fun isMediaItem(info: LazyGridItemInfo): Boolean {
        val entryIdx = info.index - gridIndexOffset
        return entryIdx in entries.indices && entries[entryIdx] is TimelineEntry.MediaTile
    }

    val directHit = visible.firstOrNull { info ->
        isMediaItem(info) &&
            position.x >= info.offset.x &&
            position.x <= info.offset.x + info.size.width &&
            position.y >= info.offset.y &&
            position.y <= info.offset.y + info.size.height
    }
    if (directHit != null) return directHit.index - gridIndexOffset
    if (!allowNearestFallback) return null

    // Fallback to nearest visible media cell by Euclidean center distance for gap tolerance
    val nearest = visible.filter(::isMediaItem).minByOrNull { info ->
        val cx = info.offset.x + info.size.width / 2f
        val cy = info.offset.y + info.size.height / 2f
        val dx = position.x - cx
        val dy = position.y - cy
        dx * dx + dy * dy
    }
    return nearest?.let { it.index - gridIndexOffset }
}

private fun collectMediaIdsInRange(
    entries: List<TimelineEntry>,
    startIndex: Int,
    endIndex: Int,
): List<Long> {
    if (entries.isEmpty()) return emptyList()
    val safeStart = startIndex.coerceIn(0, entries.lastIndex)
    val safeEnd = endIndex.coerceIn(safeStart, entries.lastIndex)
    val ids = ArrayList<Long>(safeEnd - safeStart + 1)
    for (i in safeStart..safeEnd) {
        val entry = entries[i]
        if (entry is TimelineEntry.MediaTile) {
            ids.add(entry.media.id)
        }
    }
    return ids
}
