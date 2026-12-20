@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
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

    fun computeMaxVerticalShiftPx(
        containerHeightPx: Float,
        verticalSystemInsetsPx: Float,
        marginPx: Float,
    ): Float = computeMaxShiftPx(
        screenSizePx = (containerHeightPx - verticalSystemInsetsPx).coerceAtLeast(0f),
        marginPx = marginPx,
    )

    fun computeReleaseVelocity(
        prevProgress: Float,
        prevDeltaY: Float,
        prevTimeNanos: Long,
        lastProgress: Float,
        lastDeltaY: Float,
        lastTimeNanos: Long,
        swipeEdge: Int,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        verticalSystemInsetsPx: Float,
        marginPx: Float,
    ): Offset {
        if (prevTimeNanos <= 0L || lastTimeNanos <= prevTimeNanos) return Offset.Zero
        val dtSeconds = (lastTimeNanos - prevTimeNanos) / 1_000_000_000f
        if (dtSeconds < 0.004f || dtSeconds > 0.25f) return Offset.Zero

        val prevTransform = computeTransform(prevProgress, swipeEdge)
        val lastTransform = computeTransform(lastProgress, swipeEdge)
        val maxShiftX = computeMaxShiftPx(viewportWidthPx, marginPx)
        val maxShiftY = computeMaxVerticalShiftPx(viewportHeightPx, verticalSystemInsetsPx, marginPx)

        val prevX = prevTransform.shiftDirection * prevTransform.easedProgress * maxShiftX
        val lastX = lastTransform.shiftDirection * lastTransform.easedProgress * maxShiftX
        val prevY = computeVerticalShiftPx(prevDeltaY, viewportHeightPx, maxShiftY)
        val lastY = computeVerticalShiftPx(lastDeltaY, viewportHeightPx, maxShiftY)

        return Offset(
            x = ((lastX - prevX) / dtSeconds).coerceIn(-MAX_FLING_VELOCITY_PX, MAX_FLING_VELOCITY_PX),
            y = ((lastY - prevY) / dtSeconds).coerceIn(-MAX_FLING_VELOCITY_PX, MAX_FLING_VELOCITY_PX),
        )
    }

    private const val MAX_FLING_VELOCITY_PX = 3000f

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
 * vertical Y follow (`(availableH / 20) - 8dp`), and zero-allocation cached corner clipping.
 */
fun Modifier.qingPredictiveBackCard(
    state: QingPredictiveBackState,
    verticalSystemInsetsPx: Float = 0f,
): Modifier =
    graphicsLayer {
        val p = state.progress
        if (p > 0f) {
            val transform = QingPredictiveBackDefaults.computeTransform(p, state.swipeEdge)
            val marginPx = QingPredictiveBackDefaults.CARD_MARGIN_DP.dp.toPx()
            val maxShiftX = QingPredictiveBackDefaults.computeMaxShiftPx(size.width, marginPx)
            val maxShiftY = QingPredictiveBackDefaults.computeMaxVerticalShiftPx(
                containerHeightPx = size.height,
                verticalSystemInsetsPx = verticalSystemInsetsPx,
                marginPx = marginPx,
            )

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
 * M3E predictive back card for every `NavHost` overlay destination.
 *
 * The NavHost seekable transition owns the whole pop: the back gesture seeks it, the surface scales
 * `100% -> 90%` on the official `(.1, .1, 0, 1)` curve, fades out at the 35% handoff threshold and
 * springs back when the gesture is cancelled. This wrapper makes the surface opaque and binds the
 * rounded card edge directly to the same [transition], so corner rounding tracks the gesture in
 * lockstep with scale and fade.
 */
internal fun shouldInterceptEarlyPredictiveBack(
    hasImmediateBackHandler: Boolean,
    currentState: EnterExitState,
    targetState: EnterExitState,
    isHandlingEarlyBack: Boolean,
    isDismissingEarlyBack: Boolean,
): Boolean {
    if (!hasImmediateBackHandler) return false
    val isEntering = currentState == EnterExitState.PreEnter &&
        targetState == EnterExitState.Visible
    return isEntering || isHandlingEarlyBack || isDismissingEarlyBack
}

internal fun isRouteTransitionEntering(
    currentState: EnterExitState,
    targetState: EnterExitState,
): Boolean = currentState == EnterExitState.PreEnter && targetState == EnterExitState.Visible

internal fun isRouteTransitionSettled(
    currentState: EnterExitState,
    targetState: EnterExitState,
): Boolean = currentState == EnterExitState.Visible && targetState == EnterExitState.Visible

internal fun shouldSwallowBackgroundTaps(
    isDismissingEarlyBack: Boolean,
    targetState: EnterExitState,
): Boolean = !isDismissingEarlyBack && targetState != EnterExitState.PostExit

/**
 * Optional hook provided by an overlay `NavHost` so an early predictive-back commit can suppress
 * the redundant `SyncOverlayReveal` fade-from-black on the already-visible layer underneath.
 */
internal val LocalEarlyBackPopSuppressor = compositionLocalOf<((Boolean) -> Unit)?> { null }

@Composable
fun AnimatedVisibilityScope.QingPredictiveBackRouteContainer(
    modifier: Modifier = Modifier,
    onImmediateBack: (() -> Boolean)? = null,
    content: @Composable () -> Unit,
) {
    QingPredictiveBackRouteContainerInternal(
        modifier = modifier,
        onImmediateBack = onImmediateBack,
        content = { _ -> content() },
    )
}

/**
 * Variant for screens whose top-bar back button must not pop the route while its enter transition
 * is still running. [content] receives a transition-aware [requestBack] callback: taps during the
 * enter window are coalesced and dispatched once the route settles, while the predictive-back
 * gesture path keeps using [onImmediateBack] directly.
 */
@Composable
fun AnimatedVisibilityScope.QingBackAwarePredictiveBackRouteContainer(
    modifier: Modifier = Modifier,
    onImmediateBack: (() -> Boolean)? = null,
    content: @Composable (requestBack: () -> Unit) -> Unit,
) {
    QingPredictiveBackRouteContainerInternal(
        modifier = modifier,
        onImmediateBack = onImmediateBack,
        content = content,
    )
}

@Composable
private fun AnimatedVisibilityScope.QingPredictiveBackRouteContainerInternal(
    modifier: Modifier = Modifier,
    onImmediateBack: (() -> Boolean)? = null,
    content: @Composable (requestBack: () -> Unit) -> Unit,
) {
    // Corner radius is bound to the NavHost transition so SeekableTransitionState seeks it in
    // lockstep with scaleOut/fadeOut, read only inside graphicsLayer.
    val exitFraction by transition.animateFloat(
        transitionSpec = { QingMotionTokens.navPredictiveSpatial() },
        label = "predictive_back_corner",
    ) { state ->
        if (state == EnterExitState.PostExit) 1f else 0f
    }

    // Guard NavHost's enter window (PreEnter -> Visible): in navigation-compose 2.10.2, starting a
    // predictive back gesture before SeekableTransitionState reaches the new entry calls
    // seekTo(progress, previousEntry) while currentState == previousEntry, which freezes seeking
    // and leaves transition/zIndex state corrupted for subsequent backs. Intercepting back during
    // the enter window (and holding ownership until the gesture settles) gives instant 1:1
    // predictive-back visuals and lets NavHost's SeekableTransitionState settle untouched on cancel
    // or pop cleanly after a quick fade-out on commit.
    var isHandlingEarlyBack by remember { mutableStateOf(false) }
    var isDismissingEarlyBack by remember { mutableStateOf(false) }
    var gestureGeneration by remember { mutableIntStateOf(0) }
    val earlyBackState = remember { QingPredictiveBackState() }
    val earlyDismissAlpha = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    val latestOnImmediateBack by rememberUpdatedState(onImmediateBack)
    val latestEarlyBackSuppressor by rememberUpdatedState(LocalEarlyBackPopSuppressor.current)

    val earlyBackEnabled = shouldInterceptEarlyPredictiveBack(
        hasImmediateBackHandler = onImmediateBack != null,
        currentState = transition.currentState,
        targetState = transition.targetState,
        isHandlingEarlyBack = isHandlingEarlyBack,
        isDismissingEarlyBack = isDismissingEarlyBack,
    )
    val routeEntering = isRouteTransitionEntering(transition.currentState, transition.targetState)
    val routeSettled = isRouteTransitionSettled(transition.currentState, transition.targetState)
    var pendingBack by remember { mutableStateOf(false) }
    val requestBack: () -> Unit = {
        if (routeSettled) {
            latestOnImmediateBack?.let { callback -> if (callback()) return@let }
        } else if (routeEntering) {
            pendingBack = true
        }
    }
    LaunchedEffect(pendingBack, routeSettled, routeEntering) {
        if (pendingBack && routeSettled) {
            pendingBack = false
            latestOnImmediateBack?.let { callback -> if (callback()) return@let }
        } else if (pendingBack && !routeEntering && !routeSettled) {
            pendingBack = false
        }
    }

    if (onImmediateBack != null) {
        PredictiveBackHandler(enabled = earlyBackEnabled) { progressFlow ->
            if (isDismissingEarlyBack) return@PredictiveBackHandler
            val myGen = ++gestureGeneration
            isHandlingEarlyBack = true
            earlyBackState.beginGesture()
            try {
                progressFlow.collect { event ->
                    earlyBackState.onBackEvent(event)
                }
                isDismissingEarlyBack = true
                val scaleJob = coroutineScope.launch {
                    earlyBackState.progressAnimatable.animateTo(
                        targetValue = 1f,
                        animationSpec = QingMotionTokens.navPredictiveSpatial(),
                    )
                }
                earlyDismissAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = QingMotionTokens.navPredictiveFadeOut(),
                )
                latestEarlyBackSuppressor?.invoke(true)
                val popped = latestOnImmediateBack?.invoke() == true
                if (!popped) {
                    latestEarlyBackSuppressor?.invoke(false)
                    scaleJob.cancel()
                    earlyDismissAlpha.snapTo(1f)
                    earlyBackState.snapReset()
                    isDismissingEarlyBack = false
                    isHandlingEarlyBack = false
                }
            } catch (cancelled: CancellationException) {
                if (!isDismissingEarlyBack) {
                    coroutineScope.launch {
                        try {
                            earlyBackState.animateReset()
                        } finally {
                            if (gestureGeneration == myGen) {
                                isHandlingEarlyBack = false
                            }
                        }
                    }
                }
                throw cancelled
            }
        }
    }

    val scrimInteractionSource = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val verticalInsetsPx = with(density) {
        WindowInsets.systemBars.getTop(density).toFloat() +
            WindowInsets.systemBars.getBottom(density).toFloat()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val earlyProgress = earlyBackState.progress
                val dismissAlpha = earlyDismissAlpha.value
                if (earlyProgress > 0f || isDismissingEarlyBack) {
                    val transform = QingPredictiveBackDefaults.computeTransform(
                        progress = earlyProgress,
                        swipeEdge = earlyBackState.swipeEdge,
                    )
                    val marginPx = QingPredictiveBackDefaults.CARD_MARGIN_DP.dp.toPx()
                    val maxShiftX = QingPredictiveBackDefaults.computeMaxShiftPx(size.width, marginPx)
                    val maxShiftY = QingPredictiveBackDefaults.computeMaxVerticalShiftPx(
                        containerHeightPx = size.height,
                        verticalSystemInsetsPx = verticalInsetsPx,
                        marginPx = marginPx,
                    )
                    scaleX = transform.scale
                    scaleY = transform.scale
                    translationX = transform.shiftDirection * transform.easedProgress * maxShiftX
                    translationY = QingPredictiveBackDefaults.computeVerticalShiftPx(
                        deltaY = earlyBackState.verticalDelta,
                        containerHeightPx = size.height,
                        maxShiftY = maxShiftY,
                    )
                    alpha = dismissAlpha.coerceIn(0f, 1f)
                    shape = QingPredictiveBackDefaults.cachedRoundedShape(transform.cornerRadiusDp)
                    clip = true
                } else if (exitFraction > 0.01f) {
                    shape = QingPredictiveBackDefaults.cachedRoundedShape(
                        exitFraction * QingPredictiveBackDefaults.MAX_CORNER_RADIUS_DP,
                    )
                    clip = true
                } else {
                    clip = false
                }
            }
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // Opaque page: swallow taps that land on areas this page does not handle itself while
        // the route is active. Stop swallowing as soon as early-back dismiss or PostExit starts so
        // taps on the already-visible screen underneath are never eaten during exit transitions.
        if (shouldSwallowBackgroundTaps(isDismissingEarlyBack, transition.targetState)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {}
                    .clickable(
                        interactionSource = scrimInteractionSource,
                        indication = null,
                        onClick = {},
                    ),
            )
        }
        content(requestBack)
    }
}

/**
 * Computes stage padding that keeps horizontal crop handles and drawing edges clear of Android's
 * system back-gesture inset zone while preserving tight spacing on 3-button navigation.
 */
@Composable
fun rememberStageGestureSafePadding(
    vertical: Dp = 14.dp,
    minHorizontal: Dp = 16.dp,
): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    val gestureInsets = WindowInsets.systemGestures
        .only(WindowInsetsSides.Horizontal)
        .asPaddingValues()
    val start = maxOf(minHorizontal, gestureInsets.calculateStartPadding(layoutDirection))
    val end = maxOf(minHorizontal, gestureInsets.calculateEndPadding(layoutDirection))
    return PaddingValues(start = start, top = vertical, end = end, bottom = vertical)
}
