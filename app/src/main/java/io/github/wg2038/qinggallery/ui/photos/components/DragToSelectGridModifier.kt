package io.github.wg2038.qinggallery.ui.photos.components

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

private const val PINCH_VELOCITY_SMOOTHING = 0.35f
private const val PINCH_INSTANT_VELOCITY_LIMIT = 8f

/**
 * Conflict-free two-finger pinch detector backed by [ModifierNodeElement] (zero `Modifier.composed`
 * allocation overhead). Leaves single-finger vertical scrolling untouched and locks the pinch
 * [TransformOrigin] when the second finger lands so the scaled grid never jitters mid-pinch.
 */
fun Modifier.timelinePinchZoom(
    enabled: Boolean,
    onZoomDelta: (zoom: Float, pivot: TransformOrigin) -> Boolean,
    onPinchEnd: (velocity: Float) -> Unit,
    onPinchStart: () -> Unit = {},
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
    val onZoomDelta: (zoom: Float, pivot: TransformOrigin) -> Boolean,
    val onPinchEnd: (velocity: Float) -> Unit,
    val onPinchStart: () -> Unit,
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
    var onZoomDelta: (zoom: Float, pivot: TransformOrigin) -> Boolean,
    var onPinchEnd: (velocity: Float) -> Unit,
    var onPinchStart: () -> Unit,
) : DelegatingNode() {
    init {
        delegate(
            SuspendingPointerInputModifierNode {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var isPinching = false
                    var lockedPivot: TransformOrigin? = null
                    var lastPinchEventTimeMs = 0L
                    var scaleVelocity = 0f

                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!enabled) {
                            if (isPinching) {
                                isPinching = false
                                lockedPivot = null
                                lastPinchEventTimeMs = 0L
                                val velocity = scaleVelocity
                                scaleVelocity = 0f
                                onPinchEnd(velocity)
                            }
                            continue
                        }
                        val pressedChanges = event.changes.filter { it.pressed }
                        if (pressedChanges.size >= 2) {
                            val eventTimeMs = pressedChanges.first().uptimeMillis
                            if (!isPinching) {
                                isPinching = true
                                // Lock the pivot once when the second finger lands so small finger
                                // drift does not shift TransformOrigin and make the grid jump.
                                lockedPivot = computePinchPivot(pressedChanges, size)
                                lastPinchEventTimeMs = eventTimeMs
                                scaleVelocity = 0f
                                onPinchStart()
                            }
                            val activePivot = lockedPivot ?: computePinchPivot(pressedChanges, size)
                            event.changes.forEach { it.consume() }
                            val zoom = event.calculateZoom()
                            if (zoom.isFinite() && zoom > 0f) {
                                val elapsedMs = eventTimeMs - lastPinchEventTimeMs
                                if (elapsedMs > 0L) {
                                    val instantaneousVelocity =
                                        ((zoom - 1f) * 1000f / elapsedMs.toFloat()).coerceIn(
                                            -PINCH_INSTANT_VELOCITY_LIMIT,
                                            PINCH_INSTANT_VELOCITY_LIMIT,
                                        )
                                    scaleVelocity +=
                                        (instantaneousVelocity - scaleVelocity) * PINCH_VELOCITY_SMOOTHING
                                    lastPinchEventTimeMs = eventTimeMs
                                }
                                if (zoom != 1f) {
                                    val stepped = onZoomDelta(zoom, activePivot)
                                    if (stepped) {
                                        // Carry-over in the state machine keeps the next move
                                        // flowing without swallowing post-step deltas.
                                    }
                                }
                            }
                        } else if (isPinching) {
                            isPinching = false
                            lockedPivot = null
                            lastPinchEventTimeMs = 0L
                            val velocity = scaleVelocity
                            scaleVelocity = 0f
                            onPinchEnd(velocity)
                        }
                    } while (event.changes.any { it.pressed })

                    if (isPinching) {
                        val velocity = scaleVelocity
                        scaleVelocity = 0f
                        onPinchEnd(velocity)
                    }
                }
            },
        )
    }
}

private fun computePinchPivot(
    pressedChanges: List<PointerInputChange>,
    size: IntSize,
): TransformOrigin {
    if (pressedChanges.isEmpty() || size.width <= 0 || size.height <= 0) {
        return TransformOrigin.Center
    }
    var sumX = 0f
    var sumY = 0f
    pressedChanges.forEach { change ->
        sumX += change.position.x
        sumY += change.position.y
    }
    val pivotX = (sumX / pressedChanges.size / size.width.toFloat()).coerceIn(0.25f, 0.75f)
    val pivotY = (sumY / pressedChanges.size / size.height.toFloat()).coerceIn(0.15f, 0.85f)
    return TransformOrigin(pivotFractionX = pivotX, pivotFractionY = pivotY)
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
        var anchorEntryIndex: Int? = null
        var baselineSelection: Set<Long> = emptySet()
        var autoScrollSpeed = 0f
        var autoScrollJob: Job? = null
        var lastPointerY = 0f
        var lastPointerX = 0f

        fun updateSelectionAt(position: Offset) {
            val anchor = anchorEntryIndex ?: return
            val hitEntryIdx = hitTestMediaEntryIndex(
                gridState = gridState,
                entries = latestEntries,
                gridIndexOffset = latestOffset,
                position = position,
            ) ?: return
            val start = min(anchor, hitEntryIdx)
            val end = max(anchor, hitEntryIdx)
            val rangeIds = collectMediaIdsInRange(latestEntries, start, end)
            latestApply(rangeIds, baselineSelection)
        }

        try {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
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

                val hitIdx = hitTestMediaEntryIndex(
                    gridState = gridState,
                    entries = latestEntries,
                    gridIndexOffset = latestOffset,
                    position = currentPos,
                ) ?: return@awaitEachGesture

                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                anchorEntryIndex = hitIdx
                baselineSelection = latestSelected
                lastPointerX = currentPos.x
                lastPointerY = currentPos.y
                val initialId = (latestEntries[hitIdx] as TimelineEntry.MediaTile).media.id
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

                anchorEntryIndex = null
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

private fun hitTestMediaEntryIndex(
    gridState: LazyGridState,
    entries: List<TimelineEntry>,
    gridIndexOffset: Int,
    position: Offset,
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
