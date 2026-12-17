package io.github.wg2038.qinggallery.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val PINCH_SETTLE_DURATION_MS = 160
internal const val PINCH_COMMIT_ALPHA = 0.88f
internal const val PINCH_TILE_MIN_SCALE = 0.84f
internal const val PINCH_TILE_MAX_CORNER_RADIUS_DP = 8f
internal const val PINCH_MAX_CONTAINER_SCALE = 1.22f

internal fun resolveGridPinchTileScale(shrinkProgress: Float): Float =
    lerp(1f, PINCH_TILE_MIN_SCALE, shrinkProgress.coerceIn(0f, 1f))

internal fun resolveGridPinchTileCornerRadiusDp(shrinkProgress: Float): Float =
    PINCH_TILE_MAX_CORNER_RADIUS_DP * shrinkProgress.coerceIn(0f, 1f)

/**
 * Drives the single-layer pinch visuals: container scale around the finger pivot for expanding
 * gestures, and per-tile shrink progress for densifying gestures. All live updates are plain
 * snapshot state read inside `graphicsLayer` blocks, so per-frame motion does not recompose the
 * grid or its visible tiles.
 */
@Stable
internal class GridPinchScaleState(
    private val coroutineScope: CoroutineScope,
) {
    var containerScale: Float by mutableFloatStateOf(1f)
        private set

    var shrinkProgress: Float by mutableFloatStateOf(0f)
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
    private var activeToken: Long = 0L

    fun begin(pivotX: Float, pivotY: Float) {
        activeToken++
        cancelSettleJob()
        this.pivotX = pivotX.coerceIn(0f, 1f)
        this.pivotY = pivotY.coerceIn(0f, 1f)
        containerScale = 1f
        shrinkProgress = 0f
        alpha = 1f
        isSettling = false
    }

    fun update(containerScale: Float, shrinkProgress: Float) {
        if (isSettling) return
        this.containerScale = containerScale.coerceIn(1f, PINCH_MAX_CONTAINER_SCALE)
        this.shrinkProgress = shrinkProgress.coerceIn(0f, 1f)
    }

    fun hasVisualOffset(): Boolean = containerScale != 1f || shrinkProgress != 0f

    /**
     * Non-bouncing 160ms settle back to rest. A committed switch also applies a gentle `0.88f`
     * alpha veil that softens the reflow frame while the new column layout settles into place.
     */
    fun settle(commit: Boolean, onFinished: (() -> Unit)? = null) {
        cancelSettleJob()
        val token = ++activeToken
        val startScale = containerScale
        val startShrink = shrinkProgress
        val startAlpha = if (commit) PINCH_COMMIT_ALPHA else alpha
        alpha = startAlpha
        isSettling = true
        settleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var completed = false
            try {
                Animatable(0f).animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = PINCH_SETTLE_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
                ) {
                    val fraction = value
                    containerScale = lerp(startScale, 1f, fraction)
                    shrinkProgress = lerp(startShrink, 0f, fraction)
                    alpha = lerp(startAlpha, 1f, fraction)
                }
                containerScale = 1f
                shrinkProgress = 0f
                alpha = 1f
                completed = true
            } finally {
                if (activeToken == token) {
                    isSettling = false
                    settleJob = null
                    if (completed) onFinished?.invoke()
                }
            }
        }
    }

    private fun cancelSettleJob() {
        val job = settleJob ?: return
        if (job.isActive) job.cancel()
        settleJob = null
    }
}

@Composable
internal fun rememberGridPinchScaleState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
): GridPinchScaleState = remember(coroutineScope) {
    GridPinchScaleState(coroutineScope = coroutineScope)
}
