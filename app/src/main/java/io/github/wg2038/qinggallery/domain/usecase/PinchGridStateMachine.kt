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

    /** Continuous damped preview scale for 1:1 tactile feedback during pinch. */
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
        visualScale = computeDampedPreviewScale(accumulatedScale)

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

    private fun computeDampedPreviewScale(scale: Float): Float {
        if (scale < 1f) {
            val span = (1f - pinchInThreshold).coerceAtLeast(0.01f)
            val progress = ((1f - scale) / span).coerceIn(0f, 1f)
            val eased = progress * (1.35f - 0.35f * progress)
            return 1f - 0.14f * eased
        }
        val span = (pinchOutThreshold - 1f).coerceAtLeast(0.01f)
        val progress = ((scale - 1f) / span).coerceIn(0f, 1f)
        val eased = progress * (1.35f - 0.35f * progress)
        return 1f + 0.14f * eased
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
