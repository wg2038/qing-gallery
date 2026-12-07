package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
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

    /** Peak darkness of the scrim revealed behind a shrinking secondary route card. */
    const val ROUTE_SCRIM_MAX_ALPHA = 0.32f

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

    /**
     * Allocation-free scrim alpha for the background uncovered behind a shrinking route card:
     * grows with drag progress so the revealed layer reads as a soft M3E dim, never a hard cut.
     */
    fun computeRouteScrimAlpha(progress: Float): Float =
        (StandardDecelerateEasing.transform(progress.coerceIn(0f, 1f)) * ROUTE_SCRIM_MAX_ALPHA)
            .coerceIn(0f, ROUTE_SCRIM_MAX_ALPHA)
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
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
                )
            }
            launch {
                verticalDeltaAnimatable.animateTo(
                    targetValue = 0f,
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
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
 * deceleration scaling/translation during finger drag and `QingMotionTokens.spatialNoBouncy()` recovery on cancel.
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
 * Unified M3E predictive back container for every secondary `NavHost` destination.
 *
 * While the system back gesture is dragging, the whole route shrinks with a real-time
 * `0.dp -> 28.dp` corner clip while a soft scrim is revealed behind it. Releasing early restores
 * the card with `QingMotionTokens.spatialNoBouncy()`, and committing (gesture or in-page back
 * button) hands control back to [onNavigateBack] exactly once.
 *
 * [content] receives the container-owned `navigateBack` so top-bar back buttons and predictive
 * back share the same card-out choreography instead of stacking a second NavHost transition.
 */
@Composable
fun QingPredictiveBackRouteContainer(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable (navigateBack: () -> Unit) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    var isExiting by remember { mutableStateOf(false) }

    // Declared before the handler so the gesture and in-page back buttons share one exit path.
    var finishRoute: (Boolean) -> Unit = { }

    val backState = rememberQingPredictiveBackState(
        enabled = enabled && !isExiting,
        onBackCompleted = { finishRoute(false) },
    )

    finishRoute = { animateCard ->
        if (!isExiting) {
            isExiting = true
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                if (animateCard) {
                    backState.animateToComplete()
                }
                onNavigateBack()
                // Reached only when the caller stayed on this route (scope survived the pop), so a
                // failed navigation never leaves the card stuck at 90% scale under the scrim.
                withFrameNanos { }
                backState.animateReset()
                isExiting = false
            }
        }
    }

    val navigateBack: () -> Unit = { finishRoute(true) }

    Box(modifier = modifier.fillMaxSize()) {
        // Scrim sits in its own layer so progress only invalidates the draw phase.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val alpha = QingPredictiveBackDefaults.computeRouteScrimAlpha(backState.progress)
                    if (alpha > 0.001f) {
                        drawRect(Color.Black.copy(alpha = alpha))
                    }
                },
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .qingPredictiveBackCard(backState)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            content(navigateBack)
        }
    }
}
