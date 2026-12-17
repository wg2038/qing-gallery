package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import kotlin.math.abs

/**
 * Synchronous visual + commit output emitted on every two-finger pinch delta.
 *
 * Zero async wait: [visualScale] and [shrinkFraction] drive `.graphicsLayer` directly on the
 * same 120Hz touch frame for instant finger tracking.
 */
data class PinchGridUpdate(
    val committedMode: GridDensityMode? = null,
    val committedFromColumns: Int = 0,
    val visualScale: Float = 1f,
    /** 0f when idle/expanding, 0f..1f while pinching inward (used for subtle M3E corner pullback). */
    val shrinkFraction: Float = 0f,
)

/**
 * Deterministic single-step two-finger pinch controller for photo grids (3 <-> 4 <-> 5 columns).
 *
 * - Instant 1:1 damped finger tracking (`0.90f..1.14f` in valid directions, `0.96f..1.04f` gentle
 *   rubber-band at min/max boundaries).
 * - Crossing [EXPAND_THRESHOLD] (`1.18f`) or [DENSE_THRESHOLD] (`0.84f`) commits at most ONE
 *   adjacent column preset and locks the rest of the gesture until all fingers lift.
 */
class PinchGridStateMachine(
    initialMode: GridDensityMode = GridDensityMode.STANDARD_3,
) {
    var currentMode: GridDensityMode = initialMode
        private set

    var accumulatedScale: Float = 1f
        private set

    var hasCommittedInGesture: Boolean = false
        private set

    var isLocked: Boolean = false
        private set

    private var gestureActive: Boolean = false

    fun syncExternalMode(mode: GridDensityMode) {
        if (!gestureActive) {
            currentMode = mode
        }
    }

    fun onPinchStart() {
        accumulatedScale = 1f
        hasCommittedInGesture = false
        isLocked = false
        gestureActive = true
    }

    fun onPinchDelta(zoomFactor: Float): PinchGridUpdate {
        if (!gestureActive) onPinchStart()
        if (isLocked) return PinchGridUpdate()
        if (zoomFactor <= 0f || !zoomFactor.isFinite()) return computeVisualUpdate()

        accumulatedScale = (accumulatedScale * zoomFactor).coerceIn(0.45f, 2.2f)

        val canExpand = currentMode.zoomIn() != currentMode
        val canDense = currentMode.zoomOut() != currentMode

        if (accumulatedScale >= EXPAND_THRESHOLD && canExpand) {
            val fromCols = currentMode.columns
            val next = currentMode.zoomIn()
            currentMode = next
            hasCommittedInGesture = true
            isLocked = true
            return PinchGridUpdate(
                committedMode = next,
                committedFromColumns = fromCols,
                visualScale = MAX_EXPAND_VISUAL_SCALE,
                shrinkFraction = 0f,
            )
        }

        if (accumulatedScale <= DENSE_THRESHOLD && canDense) {
            val fromCols = currentMode.columns
            val next = currentMode.zoomOut()
            currentMode = next
            hasCommittedInGesture = true
            isLocked = true
            return PinchGridUpdate(
                committedMode = next,
                committedFromColumns = fromCols,
                visualScale = MIN_DENSE_VISUAL_SCALE,
                shrinkFraction = 1f,
            )
        }

        return computeVisualUpdate()
    }

    fun onPinchEnd() {
        accumulatedScale = 1f
        hasCommittedInGesture = false
        isLocked = false
        gestureActive = false
    }

    private fun computeVisualUpdate(): PinchGridUpdate {
        val canExpand = currentMode.zoomIn() != currentMode
        val canDense = currentMode.zoomOut() != currentMode

        if (accumulatedScale >= 1f) {
            if (!canExpand) {
                val excess = (accumulatedScale - 1f).coerceIn(0f, 0.5f)
                val rubber = 1f + (excess / (excess + 0.35f)) * (BOUNDARY_MAX_SCALE - 1f)
                return PinchGridUpdate(visualScale = rubber, shrinkFraction = 0f)
            }
            val t = ((accumulatedScale - 1f) / (EXPAND_THRESHOLD - 1f)).coerceIn(0f, 1f)
            val visualScale = 1f + (MAX_EXPAND_VISUAL_SCALE - 1f) * t
            return PinchGridUpdate(visualScale = visualScale, shrinkFraction = 0f)
        } else {
            if (!canDense) {
                val deficit = (1f - accumulatedScale).coerceIn(0f, 0.4f)
                val rubber = 1f - (deficit / (deficit + 0.35f)) * (1f - BOUNDARY_MIN_SCALE)
                val fraction = ((1f - rubber) / (1f - MIN_DENSE_VISUAL_SCALE)).coerceIn(0f, 1f)
                return PinchGridUpdate(visualScale = rubber, shrinkFraction = fraction * 0.5f)
            }
            val t = ((1f - accumulatedScale) / (1f - DENSE_THRESHOLD)).coerceIn(0f, 1f)
            val visualScale = 1f - (1f - MIN_DENSE_VISUAL_SCALE) * t
            return PinchGridUpdate(visualScale = visualScale, shrinkFraction = t)
        }
    }

    companion object {
        const val EXPAND_THRESHOLD = 1.18f
        const val DENSE_THRESHOLD = 0.84f
        const val MAX_EXPAND_VISUAL_SCALE = 1.14f
        const val MIN_DENSE_VISUAL_SCALE = 0.90f
        const val BOUNDARY_MAX_SCALE = 1.04f
        const val BOUNDARY_MIN_SCALE = 0.96f
    }
}
