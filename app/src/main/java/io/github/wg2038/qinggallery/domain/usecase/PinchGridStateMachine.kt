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
    private val pinchOutThreshold: Float = DEFAULT_PINCH_OUT_THRESHOLD,
    private val pinchInThreshold: Float = DEFAULT_PINCH_IN_THRESHOLD,
) {
    var currentState: T = initialValue
        private set

    private var accumulatedScale: Float = 1f
    private var boundaryOvershoot: Float = 1f

    /** Continuous 1:1 preview scale for tactile feedback during pinch. */
    var visualScale: Float = 1f
        private set

    fun syncExternalState(state: T) {
        currentState = state
    }

    /**
     * Feeds a pinch zoom delta (>1f = fingers spreading apart -> fewer larger columns;
     * <1f = fingers pinching together -> more denser columns).
     *
     * When a threshold is crossed the remaining zoom beyond that threshold is carried into the
     * next step, allowing one continuous gesture to cross adjacent presets without lifting.
     *
     * @return the newly selected preset if a column transition occurred, or null.
     */
    fun onPinchDelta(zoomFactor: Float): T? {
        if (zoomFactor <= 0f || !zoomFactor.isFinite()) return null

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
        visualScale = computePreviewScale(accumulatedScale)

        return when {
            accumulatedScale <= pinchInThreshold && canStepOut -> {
                val carry = (accumulatedScale / pinchInThreshold).coerceIn(MIN_CARRY_SCALE, 1f)
                val next = stepOut(currentState)
                accumulatedScale = carry
                visualScale = computePreviewScale(accumulatedScale)
                currentState = next
                next
            }

            accumulatedScale >= pinchOutThreshold && canStepIn -> {
                val carry = (accumulatedScale / pinchOutThreshold).coerceIn(1f, MAX_CARRY_SCALE)
                val next = stepIn(currentState)
                accumulatedScale = carry
                visualScale = computePreviewScale(accumulatedScale)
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

    private fun computePreviewScale(scale: Float): Float =
        scale.coerceIn(MIN_PREVIEW_SCALE, MAX_PREVIEW_SCALE)

    companion object {
        const val DEFAULT_PINCH_OUT_THRESHOLD = 1.20f
        const val DEFAULT_PINCH_IN_THRESHOLD = 0.85f
        private const val MIN_PREVIEW_SCALE = 0.84f
        private const val MAX_PREVIEW_SCALE = 1.24f
        private const val MIN_CARRY_SCALE = 0.75f
        private const val MAX_CARRY_SCALE = 1.25f
    }
}

/**
 * Two-finger pinch state machine for the Photos timeline (3 <-> 4 <-> 5 columns).
 */
class PinchGridStateMachine(
    initialMode: GridDensityMode = GridDensityMode.STANDARD_3,
    pinchOutThreshold: Float = PinchStepStateMachine.DEFAULT_PINCH_OUT_THRESHOLD,
    pinchInThreshold: Float = PinchStepStateMachine.DEFAULT_PINCH_IN_THRESHOLD,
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
    pinchOutThreshold: Float = PinchStepStateMachine.DEFAULT_PINCH_OUT_THRESHOLD,
    pinchInThreshold: Float = PinchStepStateMachine.DEFAULT_PINCH_IN_THRESHOLD,
) : PinchStepStateMachine<AlbumGridColumns>(
    initialValue = initialColumns,
    stepIn = { it.zoomIn() },
    stepOut = { it.zoomOut() },
    pinchOutThreshold = pinchOutThreshold,
    pinchInThreshold = pinchInThreshold,
)
