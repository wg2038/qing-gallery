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
 * Shared-element expansion easing: the official M3 emphasized-decelerate. Quick departure so the
 * tap feels immediate, long gentle landing so the image settles instead of slamming into place.
 */
val HeroEnterEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

/**
 * Fixed length of the thumbnail-to-viewer expansion. Short enough to feel instant, long enough for
 * the eye to follow the shared element.
 */
private const val HERO_ENTER_DURATION_MS = 260

/**
 * Project-specific transition tokens only. General spatial/effects motion now comes from
 * [androidx.compose.material3.MaterialTheme.motionScheme] provided by MaterialExpressiveTheme.
 */
object QingMotionTokens {

    const val NAV_FORWARD_DURATION_MS = 280
    const val NAV_FORWARD_FADE_IN_MS = 140
    const val NAV_FORWARD_FADE_MS = 200
    const val NAV_PREDICTIVE_DURATION_MS = 260

    /**
     * Forward push: the incoming surface slides in from 6% width and settles from 97% scale with
     * a quick soft fade, avoiding harsh opaque scaling or overshoot.
     */
    const val NAV_FORWARD_ENTER_SCALE = 0.97f
    const val NAV_FORWARD_SLIDE_FRACTION = 0.06f

    /**
     * Revealed-surface scale when a pop hands the screen back to another secondary page, matching
     * the official full-screen predictive back spec (`110% -> 100%`).
     */
    const val NAV_REVEAL_ENTER_SCALE = 1.10f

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

    /** M3E bottom-sheet entrance / exit timing and emphasized-accelerate exit curve. */
    const val SHEET_ENTER_DURATION_MS = 280
    const val SHEET_EXIT_DURATION_MS = 200
    const val SHEET_SCRIM_FADE_IN_MS = 180
    const val SHEET_SCRIM_FADE_OUT_MS = 160
    val SheetExitEasing: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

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

    /** Emphasized-decelerate spatial spec (no overshoot) for forward route entrances. */
    fun <T> navForwardEnterSpatial(): TweenSpec<T> = tween(
        durationMillis = NAV_FORWARD_DURATION_MS,
        easing = HeroEnterEasing,
    )

    /** Quick soft fade-in for forward route entrances to avoid lingering ghost text. */
    fun navForwardFadeIn(): TweenSpec<Float> = tween(
        durationMillis = NAV_FORWARD_FADE_IN_MS,
        easing = LinearOutSlowInEasing,
    )

    /** M3E emphasized-decelerate spatial spec for bottom sheet expansion and entrance. */
    fun <T> sheetEnterSpatial(): TweenSpec<T> = tween(
        durationMillis = SHEET_ENTER_DURATION_MS,
        easing = HeroEnterEasing,
    )

    /** M3E emphasized-accelerate spatial spec for bottom sheet dismissal. */
    fun <T> sheetExitSpatial(): TweenSpec<T> = tween(
        durationMillis = SHEET_EXIT_DURATION_MS,
        easing = SheetExitEasing,
    )

    fun sheetScrimFadeIn(): TweenSpec<Float> = tween(
        durationMillis = SHEET_SCRIM_FADE_IN_MS,
        easing = LinearOutSlowInEasing,
    )

    fun sheetScrimFadeOut(): TweenSpec<Float> = tween(
        durationMillis = SHEET_SCRIM_FADE_OUT_MS,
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

    /**
     * Fade-through handoff for same-level panel content swaps (editor tab panels): the outgoing
     * panel is fully faded out at the 35% threshold and the incoming one only starts fading in
     * there, so two differently-sized tool sets are never composited on screen at the same time.
     */
    fun panelFadeOut(): TweenSpec<Float> = navPredictiveFadeOut()

    /** Incoming half of the panel fade-through handoff; see [panelFadeOut]. */
    fun panelFadeIn(): TweenSpec<Float> = navPredictiveFadeIn()

    /**
     * Shared-element expansion for the viewer.
     *
     * A tween, not a spring: a spring's exponential tail spends its last ~100ms crawling the final
     * few percent of the travel, which reads as a stutter right at the end of the expansion. A fixed
     * emphasized-decelerate tween covers the same motion ~30% faster and lands crisply.
     */
    fun <T> heroEnterSpec(): TweenSpec<T> = tween(
        durationMillis = HERO_ENTER_DURATION_MS,
        easing = HeroEnterEasing,
    )

    /**
     * Hero return float spring: deliberately softer than the expansion so the flight back to the
     * thumbnail reads as a graceful landing instead of a snap.
     */
    fun heroReturnFloatSpring(visibilityThreshold: Float = 0.01f): FiniteAnimationSpec<Float> = spring(
        dampingRatio = 0.90f,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = visibilityThreshold,
    )

    /** Hero return rect spring aligned with [heroReturnFloatSpring] and a 4px convergence threshold. */
    val HeroReturnRectSpring: FiniteAnimationSpec<Rect> = spring(
        dampingRatio = 0.90f,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = Rect(4f, 4f, 4f, 4f),
    )
}
