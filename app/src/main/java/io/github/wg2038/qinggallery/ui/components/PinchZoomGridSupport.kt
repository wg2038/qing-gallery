@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val STEP_ZOOM_DELTA = 0.03f
private const val PINCH_SETTLE_DAMPING_RATIO = 0.82f
private const val PINCH_SETTLE_STIFFNESS = 520f
private const val PINCH_SETTLE_VISIBILITY_THRESHOLD = 0.002f
private const val PINCH_MAX_VELOCITY = 4f
private const val PINCH_STEP_ALPHA_START = 0.92f
private const val PINCH_ALPHA_DURATION_MS = 120
private const val MIN_TRANSITION_START_SCALE = 0.75f
private const val MAX_TRANSITION_START_SCALE = 1.30f

/**
 * Resolves the scale a new column layout should start from so the tile under the fingers keeps
 * the same physical size across a discrete column switch.
 */
internal fun clampGridPinchSettleVelocity(velocity: Float): Float =
    velocity.coerceIn(-PINCH_MAX_VELOCITY, PINCH_MAX_VELOCITY)

internal fun resolveGridPinchTransitionStartScale(
    scale: Float,
    previousColumns: Int,
    nextColumns: Int,
): Float {
    if (previousColumns == nextColumns) return 1f
    if (previousColumns <= 0 || nextColumns <= 0) {
        return scale.coerceIn(MIN_TRANSITION_START_SCALE, MAX_TRANSITION_START_SCALE)
    }
    return if (abs(scale - 1f) > 0.001f) {
        (scale * nextColumns.toFloat() / previousColumns.toFloat())
            .coerceIn(MIN_TRANSITION_START_SCALE, MAX_TRANSITION_START_SCALE)
    } else if (nextColumns > previousColumns) {
        1f + STEP_ZOOM_DELTA
    } else {
        1f - STEP_ZOOM_DELTA
    }
}

/**
 * Coordinates 1:1 live pinch preview scaling, inverse-scale continuity across discrete
 * column-count transitions, a tiny content fade on relayout, and M3E spring recovery on release.
 *
 * The live preview is a plain [mutableFloatStateOf] read directly by `graphicsLayer`, so a
 * 60–120Hz pinch never allocates a coroutine per frame. A single [Animatable] spring is only
 * started on a column step or on pinch end.
 */
@Stable
internal class GridPinchScaleState(
    private val coroutineScope: CoroutineScope,
) {
    /** Live preview scale; read inside `graphicsLayer` for zero-recomposition per frame updates. */
    var scale: Float by mutableFloatStateOf(1f)
        private set

    /** Brief content fade after a column switch to soften the relayout first frame. */
    var contentAlpha: Float by mutableFloatStateOf(1f)
        private set

    var pivot: TransformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    var isSettling: Boolean by mutableStateOf(false)
        private set

    private var settleJob: Job? = null
    private var alphaJob: Job? = null
    private var activeAnimToken: Long = 0L
    private var isStepAnimationRunning: Boolean = false

    /** Instant 1:1 follow-the-fingers update; pure state write, no coroutine, no cancellation. */
    fun snapPreview(visualScale: Float, pivotOrigin: TransformOrigin) {
        cancelSettleJob()
        activeAnimToken++
        isStepAnimationRunning = false
        isSettling = false
        pivot = pivotOrigin
        scale = visualScale
    }

    fun animateTransition(
        previousColumns: Int,
        nextColumns: Int,
        pivotOrigin: TransformOrigin = pivot,
    ) {
        if (previousColumns == nextColumns) return
        pivot = pivotOrigin
        val startScale = resolveGridPinchTransitionStartScale(
            scale = scale,
            previousColumns = previousColumns,
            nextColumns = nextColumns,
        )
        cancelAlphaJob()
        contentAlpha = PINCH_STEP_ALPHA_START
        alphaJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            Animatable(PINCH_STEP_ALPHA_START).animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = PINCH_ALPHA_DURATION_MS),
            ) {
                contentAlpha = value
            }
            contentAlpha = 1f
        }
        isStepAnimationRunning = true
        settleToRest(
            fromScale = startScale,
            initialVelocity = 0f,
            onFinished = { isStepAnimationRunning = false },
        )
    }

    fun settleOnPinchEnd(initialVelocity: Float = 0f) {
        if (isStepAnimationRunning) return
        if (scale == 1f && settleJob?.isActive != true) {
            isSettling = false
            return
        }
        val clampedVelocity = clampGridPinchSettleVelocity(initialVelocity)
        settleToRest(
            fromScale = scale,
            initialVelocity = clampedVelocity,
            onFinished = null,
        )
    }

    private fun settleToRest(
        fromScale: Float,
        initialVelocity: Float,
        onFinished: (() -> Unit)?,
    ) {
        cancelSettleJob()
        val token = ++activeAnimToken
        isSettling = true
        scale = fromScale
        settleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                Animatable(fromScale).animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = PINCH_SETTLE_DAMPING_RATIO,
                        stiffness = PINCH_SETTLE_STIFFNESS,
                        visibilityThreshold = PINCH_SETTLE_VISIBILITY_THRESHOLD,
                    ),
                    initialVelocity = initialVelocity,
                ) {
                    scale = value
                }
            } finally {
                if (activeAnimToken == token) {
                    scale = 1f
                    isSettling = false
                    onFinished?.invoke()
                }
            }
        }
    }

    private fun cancelSettleJob() {
        val job = settleJob ?: return
        if (job.isActive) job.cancel()
        settleJob = null
    }

    private fun cancelAlphaJob() {
        val job = alphaJob ?: return
        if (job.isActive) job.cancel()
        alphaJob = null
    }
}

@Composable
internal fun rememberGridPinchScaleState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
): GridPinchScaleState = remember(coroutineScope) {
    GridPinchScaleState(coroutineScope = coroutineScope)
}
