@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.components

import androidx.compose.animation.core.Animatable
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
import io.github.wg2038.qinggallery.core.designsystem.theme.HeroEnterEasing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PINCH_SETTLE_DURATION_MS = 220
private const val STEP_ZOOM_DELTA = 0.03f

/**
 * Coordinates 1:1 live pinch preview scaling, inverse-scale continuity across discrete
 * column-count transitions, and smooth non-overshooting recovery on gesture end.
 *
 * The live preview is a plain [mutableFloatStateOf] read directly by `graphicsLayer`, so a
 * 60–120Hz pinch never allocates a coroutine per frame. A single [Animatable] tween is only
 * started on a column step or on pinch end; it always moves one-way toward 1f with the
 * emphasized-decelerate curve, so there is no spring overshoot/bounce.
 */
@Stable
internal class GridPinchScaleState(
    private val coroutineScope: CoroutineScope,
) {
    /** Live preview scale; read inside `graphicsLayer` for zero-recomposition per frame updates. */
    var scale: Float by mutableFloatStateOf(1f)
        private set

    var pivot: TransformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    var isSettling: Boolean by mutableStateOf(false)
        private set

    private var settleJob: Job? = null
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
        // Continue from the live preview when pinching; for a button-driven column change start
        // from a subtle directional offset so the layout step still reads as a smooth M3E zoom
        // instead of a hard jump, while always landing on 1f without ever crossing it.
        val startScale = if (abs(scale - 1f) > 0.001f) {
            scale
        } else if (nextColumns > previousColumns) {
            1f + STEP_ZOOM_DELTA
        } else {
            1f - STEP_ZOOM_DELTA
        }
        isStepAnimationRunning = true
        settleToRest(fromScale = startScale, onFinished = { isStepAnimationRunning = false })
    }

    fun settleOnPinchEnd() {
        if (isStepAnimationRunning) return
        if (scale == 1f && settleJob?.isActive != true) {
            isSettling = false
            return
        }
        settleToRest(fromScale = scale, onFinished = null)
    }

    private fun settleToRest(fromScale: Float, onFinished: (() -> Unit)?) {
        cancelSettleJob()
        val token = ++activeAnimToken
        isSettling = true
        scale = fromScale
        settleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                Animatable(fromScale).animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = PINCH_SETTLE_DURATION_MS,
                        easing = HeroEnterEasing,
                    ),
                ) {
                    scale = value
                }
            } finally {
                if (activeAnimToken == token) {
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
}

@Composable
internal fun rememberGridPinchScaleState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
): GridPinchScaleState = remember(coroutineScope) {
    GridPinchScaleState(coroutineScope = coroutineScope)
}
