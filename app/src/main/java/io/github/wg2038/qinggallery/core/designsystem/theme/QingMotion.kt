package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset

/**
 * Material 3 Expressive physical spring motion tokens and predictive-back tween specs for Qing Gallery.
 */
object QingMotionTokens {

    const val NAV_FORWARD_SPATIAL_MS = 260
    const val NAV_FORWARD_FADE_MS = 200
    const val NAV_PREDICTIVE_DURATION_MS = 260

    /**
     * Predictive back fade handoff follows the official full-screen surface rule: the outgoing
     * surface is fully faded out at the 35% progress threshold and the incoming one only starts
     * fading in there, so the two screens are never visible at the same time.
     * 35% of [NAV_PREDICTIVE_DURATION_MS] = 91ms, split as 90ms out / 90ms delay + 170ms in.
     */
    const val NAV_PREDICTIVE_HANDOFF_THRESHOLD = 0.35f
    const val NAV_PREDICTIVE_FADE_OUT_MS = 90
    const val NAV_PREDICTIVE_FADE_IN_DELAY_MS = 90
    const val NAV_PREDICTIVE_FADE_IN_MS = 170

    /** SystemUI standard easing curve for fullscreen surface predictive back transitions. */
    val NavPredictiveEasing: Easing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

    /** Tween spatial spec for forward screen transitions. */
    fun <T> navForwardSpatial(): TweenSpec<T> = tween(
        durationMillis = NAV_FORWARD_SPATIAL_MS,
        easing = FastOutSlowInEasing,
    )

    /** Tween fade spec for forward screen transitions. */
    fun <T> navForwardFade(): TweenSpec<T> = tween(
        durationMillis = NAV_FORWARD_FADE_MS,
        easing = LinearOutSlowInEasing,
    )

    /** Tween spatial spec for NavHost SeekableTransitionState predictive back scaling. */
    fun <T> navPredictiveSpatial(): TweenSpec<T> = tween(
        durationMillis = NAV_PREDICTIVE_DURATION_MS,
        easing = NavPredictiveEasing,
    )

    /** Linear fade-out that completes exactly at the 35% handoff threshold. */
    fun navPredictiveFadeOut(): TweenSpec<Float> = tween(
        durationMillis = NAV_PREDICTIVE_FADE_OUT_MS,
        delayMillis = 0,
        easing = LinearEasing,
    )

    /** Fade-in that only begins at the 35% handoff threshold, keeping the two surfaces exclusive. */
    fun navPredictiveFadeIn(): TweenSpec<Float> = tween(
        durationMillis = NAV_PREDICTIVE_FADE_IN_MS,
        delayMillis = NAV_PREDICTIVE_FADE_IN_DELAY_MS,
        easing = NavPredictiveEasing,
    )

    /** Snappy, zero-overshoot spatial spring for grid columns, bars, and sheet snaps. */
    fun <T> spatialNoBouncy(stiffness: Float = Spring.StiffnessMediumLow): FiniteAnimationSpec<T> =
        spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = stiffness,
        )

    /** Expressive low-bounce spatial spring for hero cards, selection pills, and viewer transitions. */
    fun <T> spatialExpressive(stiffness: Float = Spring.StiffnessMediumLow): FiniteAnimationSpec<T> =
        spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = stiffness,
        )

    /** Fast tactile spring for selection scale and micro-interactions. */
    fun <T> spatialFast(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /** Smooth effect spring for color, alpha, and scrim fades (never bounces). */
    fun <T> effectsDefault(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /** Fast effect spring for micro-fades and focus states. */
    fun <T> effectsFast(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh,
    )

    /** Slow expressive spatial spring for hero carousels and full-screen transitions. */
    fun <T> spatialSlow(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessLow,
    )

    /** Shared-element geometry spring tailored for photo grid <-> fullscreen transitions. */
    val SharedBoundsSpring: FiniteAnimationSpec<Rect> = spring(
        dampingRatio = 0.86f,
        stiffness = Spring.StiffnessMediumLow,
    )

    /** Generic shared-element spring matching [SharedBoundsSpring] physics (`0.86f`, `StiffnessMediumLow`). */
    fun <T> sharedBoundsSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = Spring.StiffnessMediumLow,
    )

    /** Snappy, nearly critically damped hero return float spring with explicit convergence threshold. */
    fun heroReturnFloatSpring(visibilityThreshold: Float = 0.01f): FiniteAnimationSpec<Float> = spring(
        dampingRatio = 0.90f,
        stiffness = Spring.StiffnessMedium,
        visibilityThreshold = visibilityThreshold,
    )

    /** Snappy hero return rect spring with 2px convergence threshold to eliminate invisible settling tail. */
    val HeroReturnRectSpring: FiniteAnimationSpec<Rect> = spring(
        dampingRatio = 0.90f,
        stiffness = Spring.StiffnessMedium,
        visibilityThreshold = Rect(2f, 2f, 2f, 2f),
    )

    /** Offset spring for bottom bars & drag-to-dismiss settle. */
    val OffsetExpressiveSpring: FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
}

/**
 * Expressive motion scheme contract following the M3E spatial/effects spring specification.
 */
@Immutable
interface QingMotionScheme {
    fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T>
    fun <T> fastSpatialSpec(): FiniteAnimationSpec<T>
    fun <T> slowSpatialSpec(): FiniteAnimationSpec<T>
    fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T>
    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T>
    fun <T> slowEffectsSpec(): FiniteAnimationSpec<T>
}

object QingExpressiveMotionScheme : QingMotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> =
        QingMotionTokens.spatialExpressive()

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> =
        QingMotionTokens.spatialFast()

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> =
        QingMotionTokens.spatialSlow()

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> =
        QingMotionTokens.effectsDefault()

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> =
        QingMotionTokens.effectsFast()

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> =
        QingMotionTokens.spatialNoBouncy(stiffness = Spring.StiffnessLow)
}

val LocalQingMotionScheme = staticCompositionLocalOf<QingMotionScheme> { QingExpressiveMotionScheme }
