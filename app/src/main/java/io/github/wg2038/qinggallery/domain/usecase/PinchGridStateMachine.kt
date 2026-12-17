package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import kotlin.math.abs

/** Axis locked by the first meaningful zoom delta of a two-finger pinch. */
enum class PinchZoomAxis {
    EXPAND,
    DENSE,
}

/** Visual delta emitted by [PinchGridStateMachine.onPinchDelta]. */
data class PinchGridUpdate(
    val committedMode: GridDensityMode? = null,
    val containerScale: Float = 1f,
    val shrinkProgress: Float = 0f,
)

/**
 * Deterministic controller for one two-finger pinch gesture on a photo grid.
 *
 * Expanding fingers (fewer columns) drives the single grid container scale from `1f` toward
 * `1.22f`; pinching together (more columns) keeps the container at `1f` and drives per-tile shrink
 * progress from `0f` to `1f`. Crossing the gesture threshold immediately commits one adjacent
 * column preset, locks the rest of the gesture, and requires a full lift before the next switch.
 */
class PinchGridStateMachine(
    initialMode: GridDensityMode = GridDensityMode.STANDARD_3,
) {
    var currentMode: GridDensityMode = initialMode
        private set

    var accumulatedScale: Float = 1f
        private set

    var axis: PinchZoomAxis? = null
        private set

    var hasCommittedInGesture: Boolean = false
        private set

    /** True once the gesture committed a switch or was ignored at a column boundary. */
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
        axis = null
        hasCommittedInGesture = false
        isLocked = false
        gestureActive = true
    }

    fun onPinchDelta(zoomFactor: Float): PinchGridUpdate {
        if (!gestureActive) onPinchStart()
        if (isLocked) return PinchGridUpdate()
        if (zoomFactor <= 0f || !zoomFactor.isFinite()) return currentVisualUpdate()

        if (axis == null) {
            if (abs(zoomFactor - 1f) <= DIRECTION_EPSILON) return PinchGridUpdate()
            val expanding = zoomFactor > 1f
            val candidate = if (expanding) currentMode.zoomIn() else currentMode.zoomOut()
            if (candidate == currentMode) {
                isLocked = true
                return PinchGridUpdate()
            }
            axis = if (expanding) PinchZoomAxis.EXPAND else PinchZoomAxis.DENSE
        }

        accumulatedScale = (accumulatedScale * zoomFactor).coerceIn(0.25f, 4f)
        return when (axis) {
            PinchZoomAxis.EXPAND -> {
                val containerScale = accumulatedScale.coerceIn(1f, MAX_CONTAINER_SCALE)
                if (accumulatedScale >= EXPAND_COMMIT_THRESHOLD) {
                    commit(currentMode.zoomIn(), containerScale = containerScale, shrinkProgress = 0f)
                } else {
                    PinchGridUpdate(containerScale = containerScale, shrinkProgress = 0f)
                }
            }

            PinchZoomAxis.DENSE -> {
                val shrinkProgress = ((1f - accumulatedScale) / (1f - DENSE_COMMIT_THRESHOLD))
                    .coerceIn(0f, 1f)
                if (accumulatedScale <= DENSE_COMMIT_THRESHOLD) {
                    commit(currentMode.zoomOut(), containerScale = 1f, shrinkProgress = shrinkProgress)
                } else {
                    PinchGridUpdate(containerScale = 1f, shrinkProgress = shrinkProgress)
                }
            }

            null -> PinchGridUpdate()
        }
    }

    /** Finishes the current pointer sequence and unlocks the next pinch. */
    fun onPinchEnd() {
        accumulatedScale = 1f
        axis = null
        hasCommittedInGesture = false
        isLocked = false
        gestureActive = false
    }

    private fun commit(
        target: GridDensityMode,
        containerScale: Float,
        shrinkProgress: Float,
    ): PinchGridUpdate {
        currentMode = target
        hasCommittedInGesture = true
        isLocked = true
        return PinchGridUpdate(
            committedMode = target,
            containerScale = containerScale,
            shrinkProgress = shrinkProgress,
        )
    }

    private fun currentVisualUpdate(): PinchGridUpdate = when (axis) {
        PinchZoomAxis.EXPAND -> PinchGridUpdate(
            containerScale = accumulatedScale.coerceIn(1f, MAX_CONTAINER_SCALE),
            shrinkProgress = 0f,
        )

        PinchZoomAxis.DENSE -> PinchGridUpdate(
            containerScale = 1f,
            shrinkProgress = ((1f - accumulatedScale) / (1f - DENSE_COMMIT_THRESHOLD))
                .coerceIn(0f, 1f),
        )

        null -> PinchGridUpdate()
    }

    companion object {
        const val EXPAND_COMMIT_THRESHOLD = 1.20f
        const val DENSE_COMMIT_THRESHOLD = 0.82f
        const val MAX_CONTAINER_SCALE = 1.22f
        private const val DIRECTION_EPSILON = 0.002f
    }
}
