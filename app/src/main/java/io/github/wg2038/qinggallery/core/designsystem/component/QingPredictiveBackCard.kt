@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Pure predictive back card geometry values derived from decelerated progress (`0f..1f`) and swipe edge.
 */
internal data class QingPredictiveBackTransform(
    val easedProgress: Float,
    val scale: Float,
    val shiftDirection: Float,
    val cornerRadiusDp: Float,
    val backdropAlphaMultiplier: Float,
)

internal object QingPredictiveBackDefaults {
    val StandardDecelerateEasing: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)

    const val MIN_CARD_SCALE = 0.90f
    const val MAX_CORNER_RADIUS_DP = 28f
    const val CARD_MARGIN_DP = 8f
    const val BACKDROP_FADE_FACTOR = 0.45f

    private const val CORNER_STEP_DP = 0.25f
    private const val VERTICAL_DRAG_RANGE_FRACTION = 0.4f

    private val CachedCornerShapes: Array<RoundedCornerShape> = Array(
        size = (MAX_CORNER_RADIUS_DP / CORNER_STEP_DP).toInt() + 1,
    ) { index ->
        RoundedCornerShape((index * CORNER_STEP_DP).dp)
    }

    fun computeMaxShiftPx(screenSizePx: Float, marginPx: Float): Float =
        ((screenSizePx / 20f) - marginPx).coerceAtLeast(0f)

    fun computeTransform(progress: Float, swipeEdge: Int): QingPredictiveBackTransform {
        val clamped = progress.coerceIn(0f, 1f)
        val eased = StandardDecelerateEasing.transform(clamped)
        val scale = 1f - eased * (1f - MIN_CARD_SCALE)
        val direction = when (swipeEdge) {
            BackEventCompat.EDGE_LEFT -> 1f
            BackEventCompat.EDGE_RIGHT -> -1f
            else -> 0f
        }
        return QingPredictiveBackTransform(
            easedProgress = eased,
            scale = scale,
            shiftDirection = direction,
            cornerRadiusDp = eased * MAX_CORNER_RADIUS_DP,
            backdropAlphaMultiplier = (1f - eased * BACKDROP_FADE_FACTOR).coerceIn(0f, 1f),
        )
    }

    fun computeVerticalShiftPx(
        deltaY: Float,
        containerHeightPx: Float,
        maxShiftY: Float,
    ): Float {
        if (containerHeightPx <= 0f || maxShiftY <= 0f || deltaY == 0f) return 0f
        val normalized = (deltaY / (containerHeightPx * VERTICAL_DRAG_RANGE_FRACTION)).coerceIn(-1f, 1f)
        val eased = StandardDecelerateEasing.transform(abs(normalized)) * sign(normalized)
        return (eased * maxShiftY).coerceIn(-maxShiftY, maxShiftY)
    }

    fun cachedRoundedShape(cornerRadiusDp: Float): RoundedCornerShape {
        val index = (cornerRadiusDp / CORNER_STEP_DP)
            .roundToInt()
            .coerceIn(0, CachedCornerShapes.lastIndex)
        return CachedCornerShapes[index]
    }
}

/**
 * Coordinates predictive back drag progress, swipe edge direction, vertical finger delta,
 * and spring cancellation recovery for fullscreen overlay cards.
 */
@Stable
class QingPredictiveBackState internal constructor() {
    internal val progressAnimatable = Animatable(0f)
    internal val verticalDeltaAnimatable = Animatable(0f)

    var swipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
        internal set

    var initialTouchY: Float? by mutableStateOf(null)
        internal set

    var touchY: Float? by mutableStateOf(null)
        internal set

    val progress: Float
        get() = progressAnimatable.value.coerceIn(0f, 1f)

    internal val verticalDelta: Float
        get() = verticalDeltaAnimatable.value

    fun backdropAlpha(baseAlpha: Float = 1f): Float =
        (baseAlpha * QingPredictiveBackDefaults.computeTransform(progress, swipeEdge).backdropAlphaMultiplier)
            .coerceIn(0f, 1f)

    internal fun beginGesture() {
        initialTouchY = null
        touchY = null
    }

    internal suspend fun onBackEvent(event: BackEventCompat) {
        swipeEdge = event.swipeEdge
        val anchorY = initialTouchY ?: event.touchY.also { initialTouchY = it }
        touchY = event.touchY
        progressAnimatable.snapTo(event.progress.coerceIn(0f, 1f))
        verticalDeltaAnimatable.snapTo(event.touchY - anchorY)
    }

    internal suspend fun animateToComplete() {
        progressAnimatable.animateTo(
            targetValue = 1f,
            animationSpec = QingMotionTokens.navPredictiveSpatial(),
        )
    }

    internal suspend fun animateReset() {
        coroutineScope {
            launch {
                progressAnimatable.animateTo(
                    targetValue = 0f,
                    animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                )
            }
            launch {
                verticalDeltaAnimatable.animateTo(
                    targetValue = 0f,
                    animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                )
            }
        }
        initialTouchY = null
        touchY = null
    }

    internal suspend fun snapReset() {
        initialTouchY = null
        touchY = null
        progressAnimatable.snapTo(0f)
        verticalDeltaAnimatable.snapTo(0f)
    }
}

/**
 * Registers a [PredictiveBackHandler] driving [QingPredictiveBackState] with official predictive back
 * deceleration scaling/translation during finger drag and `MaterialTheme.motionScheme.defaultSpatialSpec()` recovery on cancel.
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
        state.beginGesture()
        try {
            progressFlow.collect { event ->
                state.onBackEvent(event)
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
 * Applies adaptive predictive back card scale (`100% -> 90%`), opposite-edge X shift (`(w / 20) - 8dp`),
 * vertical Y follow (`(h / 20) - 8dp`), and zero-allocation cached corner clipping.
 */
fun Modifier.qingPredictiveBackCard(state: QingPredictiveBackState): Modifier =
    graphicsLayer {
        val p = state.progress
        if (p > 0f) {
            val transform = QingPredictiveBackDefaults.computeTransform(p, state.swipeEdge)
            val marginPx = QingPredictiveBackDefaults.CARD_MARGIN_DP.dp.toPx()
            val maxShiftX = QingPredictiveBackDefaults.computeMaxShiftPx(size.width, marginPx)
            val maxShiftY = QingPredictiveBackDefaults.computeMaxShiftPx(size.height, marginPx)

            scaleX = transform.scale
            scaleY = transform.scale
            translationX = transform.shiftDirection * transform.easedProgress * maxShiftX
            translationY = QingPredictiveBackDefaults.computeVerticalShiftPx(
                deltaY = state.verticalDelta,
                containerHeightPx = size.height,
                maxShiftY = maxShiftY,
            )
            shape = QingPredictiveBackDefaults.cachedRoundedShape(transform.cornerRadiusDp)
            clip = true
        } else {
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
            clip = false
        }
    }

/**
 * M3E predictive back card for every secondary `NavHost` destination.
 *
 * The NavHost seekable transition owns the whole pop: the back gesture seeks it, the surface scales
 * `100% -> 90%` on the official `(.1, .1, 0, 1)` curve, fades out at the 35% handoff threshold and
 * springs back when the gesture is cancelled. This wrapper only makes the surface opaque and gives
 * it the rounded card edge, and it flips that clip once per gesture instead of animating the shape
 * every frame, so it never competes with the gesture for the frame budget.
 */
@Composable
fun AnimatedVisibilityScope.QingPredictiveBackRouteContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // The rounded clip lives in a single, permanently installed graphics layer instead of a
    // conditionally rebuilt `Modifier.clip` chain: swapping modifiers on the first exit frame
    // recreated the layer and forced an extra measure pass right at the start of the transition.
    // Reading the transition target inside the layer block only invalidates draw.
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                if (transition.targetState == EnterExitState.PostExit) {
                    shape = QingPredictiveBackDefaults.cachedRoundedShape(
                        QingPredictiveBackDefaults.MAX_CORNER_RADIUS_DP,
                    )
                    clip = true
                } else {
                    clip = false
                }
            }
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // Opaque page: swallow taps that land on areas this page does not handle itself so they can
        // never reach a screen mounted underneath. Same scrim pattern as a modal sheet: the page
        // content is the later sibling, so it receives gestures first.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { } },
        )
        content()
    }
}
