package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode

/**
 * Pure deterministic state machine handling two-finger pinch gestures across discrete grid presets.
 */
open class PinchStepStateMachine<T>(
    initialValue: T,
    private val stepIn: (T) -> T,
    private val stepOut: (T) -> T,
    private val pinchOutThreshold: Float = 1.26f,
    private val pinchInThreshold: Float = 0.78f,
) {
    var currentState: T = initialValue
        private set

    private var accumulatedScale: Float = 1f
    private var boundaryOvershoot: Float = 1f

    /** Normalized preview scale in [0.88f..1.12f] for 1:1 tactile feedback during pinch. */
    var visualScale: Float = 1f
        private set

    fun syncExternalState(state: T) {
        currentState = state
    }

    /**
     * Feeds a pinch zoom delta (>1f = fingers spreading apart -> fewer larger columns;
     * <1f = fingers pinching together -> more denser columns).
     *
     * @return the newly selected preset if a column transition occurred, or null.
     */
    fun onPinchDelta(zoomFactor: Float): T? {
        if (zoomFactor <= 0f || zoomFactor.isNaN()) return null

        val canStepOut = stepOut(currentState) != currentState
        val canStepIn = stepIn(currentState) != currentState

        if (!canStepOut && zoomFactor < 1f && accumulatedScale <= 1f) {
            accumulatedScale = 1f
            boundaryOvershoot = (boundaryOvershoot * zoomFactor).coerceIn(0.85f, 1f)
            visualScale = (1f - (1f - boundaryOvershoot) * 0.4f).coerceIn(0.94f, 1f)
            return null
        }
        if (!canStepIn && zoomFactor > 1f && accumulatedScale >= 1f) {
            accumulatedScale = 1f
            boundaryOvershoot = (boundaryOvershoot * zoomFactor).coerceIn(1f, 1.18f)
            visualScale = (1f + (boundaryOvershoot - 1f) * 0.4f).coerceIn(1f, 1.06f)
            return null
        }

        boundaryOvershoot = 1f
        accumulatedScale = (accumulatedScale * zoomFactor).coerceIn(0.55f, 1.85f)
        visualScale = accumulatedScale.coerceIn(0.88f, 1.12f)

        return when {
            accumulatedScale <= pinchInThreshold && canStepOut -> {
                val next = stepOut(currentState)
                accumulatedScale = 1f
                boundaryOvershoot = 1f
                visualScale = 1f
                currentState = next
                next
            }

            accumulatedScale >= pinchOutThreshold && canStepIn -> {
                val next = stepIn(currentState)
                accumulatedScale = 1f
                boundaryOvershoot = 1f
                visualScale = 1f
                currentState = next
                next
            }

            else -> null
        }
    }

    fun onPinchEnd() {
        accumulatedScale = 1f
        boundaryOvershoot = 1f
        visualScale = 1f
    }
}

/**
 * Two-finger pinch state machine for the Photos timeline (3 <-> 4 <-> 5 columns).
 */
class PinchGridStateMachine(
    initialMode: GridDensityMode = GridDensityMode.STANDARD_3,
    pinchOutThreshold: Float = 1.26f,
    pinchInThreshold: Float = 0.78f,
) : PinchStepStateMachine<GridDensityMode>(
    initialValue = initialMode,
    stepIn = { it.zoomIn() },
    stepOut = { it.zoomOut() },
    pinchOutThreshold = pinchOutThreshold,
    pinchInThreshold = pinchInThreshold,
) {
    val currentMode: GridDensityMode
        get() = currentState

    fun syncExternalMode(mode: GridDensityMode) = syncExternalState(mode)
}

/**
 * Two-finger pinch state machine for the Albums grid (2 <-> 3 <-> 4 columns).
 */
class AlbumPinchGridStateMachine(
    initialColumns: AlbumGridColumns = AlbumGridColumns.TWO,
    pinchOutThreshold: Float = 1.26f,
    pinchInThreshold: Float = 0.78f,
) : PinchStepStateMachine<AlbumGridColumns>(
    initialValue = initialColumns,
    stepIn = { it.zoomIn() },
    stepOut = { it.zoomOut() },
    pinchOutThreshold = pinchOutThreshold,
    pinchInThreshold = pinchInThreshold,
)
