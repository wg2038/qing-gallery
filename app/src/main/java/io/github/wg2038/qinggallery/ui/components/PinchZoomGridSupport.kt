package io.github.wg2038.qinggallery.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Coordinates 1:1 live pinch preview scaling via [Animatable.snapTo], inverse-scale spring
 * continuity across discrete column-count transitions, and spring recovery on gesture end.
 */
@Stable
internal class GridPinchScaleState(
    private val coroutineScope: CoroutineScope,
) {
    val scale = Animatable(1f)
    var pivot by mutableStateOf(TransformOrigin.Center)
        private set
    var isSettling by mutableStateOf(false)
        private set

    private var stepSpringJob: Job? = null
    private var activeAnimToken: Long = 0L
    private var isSettlingStepAnimation: Boolean = false

    fun snapPreview(visualScale: Float, pivotOrigin: TransformOrigin) {
        pivot = pivotOrigin
        activeAnimToken++
        isSettlingStepAnimation = false
        isSettling = false
        stepSpringJob?.cancel()
        stepSpringJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            scale.snapTo(visualScale)
        }
    }

    fun animateTransition(
        previousColumns: Int,
        nextColumns: Int,
        pivotOrigin: TransformOrigin = pivot,
    ) {
        if (previousColumns == nextColumns) return
        pivot = pivotOrigin
        val startScale = if (nextColumns > previousColumns) 1.14f else 0.86f
        val token = ++activeAnimToken
        stepSpringJob?.cancel()
        isSettlingStepAnimation = true
        isSettling = true
        stepSpringJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                scale.snapTo(startScale)
                scale.animateTo(
                    targetValue = 1f,
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
                )
            } finally {
                if (activeAnimToken == token) {
                    isSettlingStepAnimation = false
                    isSettling = false
                }
            }
        }
    }

    fun settleOnPinchEnd() {
        if (isSettlingStepAnimation) return
        if (scale.value == 1f && !scale.isRunning) {
            isSettling = false
            return
        }
        val token = ++activeAnimToken
        stepSpringJob?.cancel()
        isSettling = true
        stepSpringJob = coroutineScope.launch {
            try {
                scale.animateTo(
                    targetValue = 1f,
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
                )
            } finally {
                if (activeAnimToken == token) {
                    isSettlingStepAnimation = false
                    isSettling = false
                }
            }
        }
    }
}

@Composable
internal fun rememberGridPinchScaleState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
): GridPinchScaleState = remember(coroutineScope) {
    GridPinchScaleState(coroutineScope = coroutineScope)
}
