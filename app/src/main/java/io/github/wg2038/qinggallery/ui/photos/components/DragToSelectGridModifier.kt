package io.github.wg2038.qinggallery.ui.photos.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Conflict-free two-finger pinch detector that leaves single-finger vertical scrolling untouched.
 */
fun Modifier.timelinePinchZoom(
    enabled: Boolean,
    onZoomDelta: (Float) -> Unit,
    onPinchEnd: () -> Unit,
): Modifier = composed {
    val latestOnZoomDelta by rememberUpdatedState(onZoomDelta)
    val latestOnPinchEnd by rememberUpdatedState(onPinchEnd)

    if (!enabled) return@composed this

    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var wasPinching = false
            do {
                val event = awaitPointerEvent()
                val pressedCount = event.changes.count { it.pressed }
                if (pressedCount >= 2) {
                    wasPinching = true
                    val zoom = event.calculateZoom()
                    if (zoom != 1f && !zoom.isNaN()) {
                        latestOnZoomDelta(zoom)
                    }
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })

            if (wasPinching) {
                latestOnPinchEnd()
            }
        }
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

    pointerInput(Unit) {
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

        detectDragGesturesAfterLongPress(
            onDragStart = { startOffset ->
                val hitIdx = hitTestMediaEntryIndex(
                    gridState = gridState,
                    entries = latestEntries,
                    gridIndexOffset = latestOffset,
                    position = startOffset,
                )
                if (hitIdx != null) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    anchorEntryIndex = hitIdx
                    baselineSelection = latestSelected
                    lastPointerX = startOffset.x
                    lastPointerY = startOffset.y
                    val initialId = (latestEntries[hitIdx] as TimelineEntry.MediaTile).media.id
                    latestApply(listOf(initialId), baselineSelection)
                } else {
                    anchorEntryIndex = null
                }
            },
            onDrag = { change, _ ->
                if (anchorEntryIndex == null) return@detectDragGesturesAfterLongPress
                change.consume()
                lastPointerX = change.position.x
                lastPointerY = change.position.y
                updateSelectionAt(change.position)

                val viewportHeight = gridState.layoutInfo.viewportSize.height.toFloat()
                val edgeZone = 140f
                autoScrollSpeed = when {
                    change.position.y < edgeZone -> {
                        -((edgeZone - change.position.y) / edgeZone) * 28f
                    }

                    change.position.y > viewportHeight - edgeZone -> {
                        ((change.position.y - (viewportHeight - edgeZone)) / edgeZone) * 28f
                    }

                    else -> 0f
                }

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
            },
            onDragEnd = {
                anchorEntryIndex = null
                autoScrollSpeed = 0f
                autoScrollJob?.cancel()
                autoScrollJob = null
            },
            onDragCancel = {
                anchorEntryIndex = null
                autoScrollSpeed = 0f
                autoScrollJob?.cancel()
                autoScrollJob = null
            },
        )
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
