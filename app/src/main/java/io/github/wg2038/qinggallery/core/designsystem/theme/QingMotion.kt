package io.github.wg2038.qinggallery.core.designsystem.theme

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
    const val NAV_PREDICTIVE_FADE_OUT_MS = 220
    const val NAV_PREDICTIVE_FADE_IN_MS = 200

    /** Smooth decelerating easing tailored for NavHost SeekableTransitionState predictive back progress. */
    val NavPredictiveScaleEasing: Easing = FastOutSlowInEasing

    /** Linear fade-out curve keeping alpha directly proportional to finger drag progress. */
    val NavPredictiveFadeEasing: Easing = LinearEasing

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

    /** Tween spatial spec for NavHost SeekableTransitionState predictive back scaling/translation. */
    fun <T> navPredictiveSpatial(): TweenSpec<T> = tween(
        durationMillis = NAV_PREDICTIVE_DURATION_MS,
        easing = NavPredictiveScaleEasing,
    )

    /** Tween fade-out spec for predictive back exiting surfaces. */
    fun <T> navPredictiveFadeOut(): TweenSpec<T> = tween(
        durationMillis = NAV_PREDICTIVE_FADE_OUT_MS,
        easing = NavPredictiveFadeEasing,
    )

    /** Tween fade-in spec for predictive back underlying pages. */
    fun <T> navPredictiveFadeIn(): TweenSpec<T> = tween(
        durationMillis = NAV_PREDICTIVE_FADE_IN_MS,
        easing = NavPredictiveScaleEasing,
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
