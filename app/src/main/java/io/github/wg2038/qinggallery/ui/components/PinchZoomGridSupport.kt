package io.github.wg2038.qinggallery.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val PINCH_COMMIT_ALPHA_START = 0.78f
internal const val PINCH_COMMIT_ALPHA_DURATION_MS = 180
internal const val PINCH_COMMIT_EXPAND_ENTRY_SCALE = 0.94f
internal const val PINCH_COMMIT_DENSE_ENTRY_SCALE = 1.06f
internal const val PINCH_PULLBACK_MAX_CORNER_DP = 20f

/**
 * Zero-latency single-layer pinch visual state.
 *
 * - During active pinch: writes directly to [scale] and [shrinkFraction] synchronously on every
 *   120Hz touch frame (read only inside `.graphicsLayer`, zero recomposition).
 * - On column commit: plays a crisp, subtle opposite-direction scale settle (`0.94 -> 1.0` when
 *   expanding to larger tiles; `1.06 -> 1.0` when densifying to smaller tiles) paired with a
 *   gentle `0.78 -> 1.0` alpha reveal so the new grid feels fluid and refined.
 * - On cancel: smoothly springs back to `1.0f`.
 */
@Stable
internal class GridPinchScaleState(
    private val coroutineScope: CoroutineScope,
) {
    var scale: Float by mutableFloatStateOf(1f)
        private set

    var shrinkFraction: Float by mutableFloatStateOf(0f)
        private set

    var alpha: Float by mutableFloatStateOf(1f)
        private set

    var pivotX: Float by mutableFloatStateOf(0.5f)
        private set

    var pivotY: Float by mutableFloatStateOf(0.5f)
        private set

    var isSettling: Boolean by mutableStateOf(false)
        private set

    private var settleJob: Job? = null
    private var alphaJob: Job? = null
    private var activeToken: Long = 0L

    fun begin(pivotX: Float, pivotY: Float) {
        cancelJobs()
        activeToken++
        this.pivotX = pivotX.coerceIn(0.2f, 0.8f)
        this.pivotY = pivotY.coerceIn(0.15f, 0.85f)
        scale = 1f
        shrinkFraction = 0f
        alpha = 1f
        isSettling = false
    }

    /** Instant synchronous 1:1 update read only in `graphicsLayer`. */
    fun update(visualScale: Float, shrinkFraction: Float) {
        if (isSettling) return
        this.scale = visualScale.coerceIn(0.88f, 1.16f)
        this.shrinkFraction = shrinkFraction.coerceIn(0f, 1f)
    }

    fun hasVisualOffset(): Boolean = scale != 1f || shrinkFraction != 0f

    /** Plays a crisp M3E entry settle on the newly laid-out column grid. */
    fun animateCommitTransition(fromColumns: Int, nextColumns: Int) {
        cancelJobs()
        val token = ++activeToken
        val startScale = if (nextColumns < fromColumns) {
            PINCH_COMMIT_EXPAND_ENTRY_SCALE
        } else {
            PINCH_COMMIT_DENSE_ENTRY_SCALE
        }
        scale = startScale
        shrinkFraction = 0f
        alpha = PINCH_COMMIT_ALPHA_START
        isSettling = true

        alphaJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            Animatable(PINCH_COMMIT_ALPHA_START).animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = PINCH_COMMIT_ALPHA_DURATION_MS,
                    easing = FastOutSlowInEasing,
                ),
            ) {
                alpha = value
            }
            if (activeToken == token) alpha = 1f
        }

        settleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                Animatable(startScale).animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.88f,
                        stiffness = 480f,
                        visibilityThreshold = 0.001f,
                    ),
                ) {
                    scale = value
                }
                scale = 1f
            } finally {
                if (activeToken == token) {
                    alpha = 1f
                    shrinkFraction = 0f
                    isSettling = false
                    settleJob = null
                }
            }
        }
    }

    /** Smoothly springs back to rest when fingers lift before the column switch threshold. */
    fun animateCancelBack() {
        cancelJobs()
        if (!hasVisualOffset()) {
            isSettling = false
            return
        }
        val token = ++activeToken
        val startScale = scale
        val startShrink = shrinkFraction
        isSettling = true
        settleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                Animatable(0f).animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 520f,
                        visibilityThreshold = 0.002f,
                    ),
                ) {
                    scale = lerp(startScale, 1f, value)
                    shrinkFraction = lerp(startShrink, 0f, value)
                }
                scale = 1f
                shrinkFraction = 0f
            } finally {
                if (activeToken == token) {
                    alpha = 1f
                    isSettling = false
                    settleJob = null
                }
            }
        }
    }

    private fun cancelJobs() {
        settleJob?.takeIf { it.isActive }?.cancel()
        settleJob = null
        alphaJob?.takeIf { it.isActive }?.cancel()
        alphaJob = null
    }
}

@Composable
internal fun rememberGridPinchScaleState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
): GridPinchScaleState = remember(coroutineScope) {
    GridPinchScaleState(coroutineScope = coroutineScope)
}

/**
 * Pure `.graphicsLayer` visual modifier: zero recomposition per frame, subtle M3E rounded-corner
 * pullback when shrinking inward so the grid feels intentional and polished on dark/light themes.
 */
internal fun Modifier.gridPinchVisualLayer(
    state: GridPinchScaleState,
): Modifier = this.graphicsLayer {
    val s = state.scale
    scaleX = s
    scaleY = s
    alpha = state.alpha
    transformOrigin = TransformOrigin(state.pivotX, state.pivotY)
    val cornerPx = (PINCH_PULLBACK_MAX_CORNER_DP * state.shrinkFraction).dp.toPx()
    if (cornerPx > 0.5f) {
        shape = RoundedCornerShape(cornerPx)
        clip = true
    } else {
        clip = false
    }
}
