@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect

/**
 * Project-specific transition tokens only. General spatial/effects motion now comes from
 * [androidx.compose.material3.MaterialTheme.motionScheme] provided by MaterialExpressiveTheme.
 */
object QingMotionTokens {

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

    /** M3E spatial spring for forward screen transitions. */
    fun <T> navForwardSpatial(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.9f,
        stiffness = Spring.StiffnessMediumLow,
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

    /** Generic shared-element spring matching the `0.86f` / `StiffnessMediumLow` hero physics. */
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
}
