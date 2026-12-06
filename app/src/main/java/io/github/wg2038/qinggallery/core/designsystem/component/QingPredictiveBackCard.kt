package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Pure M3E predictive back card geometry values derived from progress (`0f..1f`) and swipe edge.
 */
internal data class QingPredictiveBackTransform(
    val scale: Float,
    val shiftDirection: Float,
    val cornerRadiusDp: Float,
    val backdropAlphaMultiplier: Float,
)

internal object QingPredictiveBackDefaults {
    const val MIN_CARD_SCALE = 0.88f
    const val MAX_CORNER_RADIUS_DP = 28f
    const val MAX_HORIZONTAL_SHIFT_DP = 20f
    const val BACKDROP_FADE_FACTOR = 0.45f

    fun computeTransform(progress: Float, swipeEdge: Int): QingPredictiveBackTransform {
        val clamped = progress.coerceIn(0f, 1f)
        val scale = 1f - clamped * (1f - MIN_CARD_SCALE)
        val direction = when (swipeEdge) {
            BackEventCompat.EDGE_LEFT -> 1f
            BackEventCompat.EDGE_RIGHT -> -1f
            else -> 0f
        }
        return QingPredictiveBackTransform(
            scale = scale,
            shiftDirection = direction,
            cornerRadiusDp = clamped * MAX_CORNER_RADIUS_DP,
            backdropAlphaMultiplier = (1f - clamped * BACKDROP_FADE_FACTOR).coerceIn(0f, 1f),
        )
    }
}

/**
 * Coordinates M3E predictive back drag progress, swipe edge direction, and spring cancellation recovery
 * for fullscreen overlay cards.
 */
@Stable
class QingPredictiveBackState internal constructor() {
    internal val progressAnimatable = Animatable(0f)

    var swipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
        internal set

    val progress: Float
        get() = progressAnimatable.value.coerceIn(0f, 1f)

    fun backdropAlpha(baseAlpha: Float = 1f): Float =
        (baseAlpha * QingPredictiveBackDefaults.computeTransform(progress, swipeEdge).backdropAlphaMultiplier)
            .coerceIn(0f, 1f)

    internal suspend fun updateProgress(rawProgress: Float, edge: Int) {
        swipeEdge = edge
        progressAnimatable.snapTo(rawProgress.coerceIn(0f, 1f))
    }

    internal suspend fun animateToComplete() {
        progressAnimatable.animateTo(
            targetValue = 1f,
            animationSpec = QingMotionTokens.navPredictiveSpatial(),
        )
    }

    internal suspend fun animateReset() {
        progressAnimatable.animateTo(
            targetValue = 0f,
            animationSpec = QingMotionTokens.spatialNoBouncy(),
        )
    }

    internal suspend fun snapReset() {
        progressAnimatable.snapTo(0f)
    }
}

/**
 * Registers a [PredictiveBackHandler] driving [QingPredictiveBackState] with M3E card scaling
 * during finger drag and `QingMotionTokens.spatialNoBouncy()` snap-back on gesture cancellation.
 */
@Composable
fun rememberQingPredictiveBackState(
    enabled: Boolean,
    onBackCompleted: () -> Unit,
): QingPredictiveBackState {
    val state = remember { QingPredictiveBackState() }
    val coroutineScope = rememberCoroutineScope()
    val latestOnBackCompleted by rememberUpdatedState(onBackCompleted)

    PredictiveBackHandler(enabled = enabled) { progressFlow ->
        try {
            progressFlow.collect { event ->
                state.updateProgress(event.progress, event.swipeEdge)
            }
            latestOnBackCompleted()
        } catch (cancelled: CancellationException) {
            coroutineScope.launch {
                state.animateReset()
            }
            throw cancelled
        }
    }

    return state
}

/**
 * Applies M3E predictive back card scale, opposite-edge horizontal shift, and dynamic corner clipping.
 */
fun Modifier.qingPredictiveBackCard(state: QingPredictiveBackState): Modifier =
    graphicsLayer {
        val p = state.progress
        if (p > 0f) {
            val transform = QingPredictiveBackDefaults.computeTransform(p, state.swipeEdge)
            scaleX = transform.scale
            scaleY = transform.scale
            translationX = transform.shiftDirection * p * QingPredictiveBackDefaults.MAX_HORIZONTAL_SHIFT_DP.dp.toPx()
            shape = RoundedCornerShape(transform.cornerRadiusDp.dp)
            clip = true
        } else {
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            clip = false
        }
    }
