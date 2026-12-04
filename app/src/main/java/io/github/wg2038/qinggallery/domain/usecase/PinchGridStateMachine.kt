package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode

/**
 * Pure deterministic state machine handling two-finger pinch gestures on the timeline grid
 * to transition smoothly across 3-column (Standard), 4-column (Compact), and 5-column (Monthly) densities.
 */
class PinchGridStateMachine(
    initialMode: GridDensityMode = GridDensityMode.STANDARD_3,
    private val pinchOutThreshold: Float = 1.26f,
    private val pinchInThreshold: Float = 0.78f,
) {
    var currentMode: GridDensityMode = initialMode
        private set

    private var accumulatedScale: Float = 1f

    /** Normalized preview scale in [0.88f..1.12f] for subtle tactile feedback during pinch. */
    var visualScale: Float = 1f
        private set

    fun syncExternalMode(mode: GridDensityMode) {
        currentMode = mode
    }

    /**
     * Feeds a pinch zoom delta (>1f = fingers spreading apart -> fewer larger columns;
     * <1f = fingers pinching together -> more denser columns).
     *
     * @return the newly selected [GridDensityMode] if a column transition occurred, or null.
     */
    fun onPinchDelta(zoomFactor: Float): GridDensityMode? {
        if (zoomFactor <= 0f || zoomFactor.isNaN()) return null

        accumulatedScale = (accumulatedScale * zoomFactor).coerceIn(0.55f, 1.85f)
        visualScale = accumulatedScale.coerceIn(0.88f, 1.12f)

        return when {
            accumulatedScale <= pinchInThreshold -> {
                val next = currentMode.zoomOut()
                accumulatedScale = 1f
                visualScale = 1f
                if (next != currentMode) {
                    currentMode = next
                    next
                } else {
                    null
                }
            }

            accumulatedScale >= pinchOutThreshold -> {
                val next = currentMode.zoomIn()
                accumulatedScale = 1f
                visualScale = 1f
                if (next != currentMode) {
                    currentMode = next
                    next
                } else {
                    null
                }
            }

            else -> null
        }
    }

    fun onPinchEnd() {
        accumulatedScale = 1f
        visualScale = 1f
    }
}
