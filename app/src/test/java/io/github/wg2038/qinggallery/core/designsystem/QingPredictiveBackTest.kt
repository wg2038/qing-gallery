package io.github.wg2038.qinggallery.core.designsystem

import androidx.activity.BackEventCompat
import androidx.compose.animation.EnterExitState
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.component.isRouteTransitionEntering
import io.github.wg2038.qinggallery.core.designsystem.component.isRouteTransitionSettled
import io.github.wg2038.qinggallery.core.designsystem.component.shouldInterceptEarlyPredictiveBack
import io.github.wg2038.qinggallery.core.designsystem.component.shouldSwallowBackgroundTaps
import io.github.wg2038.qinggallery.core.designsystem.theme.HeroEnterEasing
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.ui.navigation.QingRoute
import io.github.wg2038.qinggallery.ui.navigation.OverlayRevealState
import io.github.wg2038.qinggallery.ui.navigation.shouldRenderSecondaryNavBackdrop
import io.github.wg2038.qinggallery.ui.navigation.syncOverlayRevealState
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QingPredictiveBackTest {

    @Test
    fun `fullscreen surface predictive specs hand surfaces over at the 35 percent threshold`() {
        val predictiveSpatial: FiniteAnimationSpec<Float> = QingMotionTokens.navPredictiveSpatial()
        val predictiveFadeOut: FiniteAnimationSpec<Float> = QingMotionTokens.navPredictiveFadeOut()
        val predictiveFadeIn: FiniteAnimationSpec<Float> = QingMotionTokens.navPredictiveFadeIn()

        assertTrue(predictiveSpatial is TweenSpec<Float>)
        assertTrue(predictiveFadeOut is TweenSpec<Float>)
        assertTrue(predictiveFadeIn is TweenSpec<Float>)

        val expectedEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
        val spatialTween = predictiveSpatial as TweenSpec<Float>
        val fadeOutTween = predictiveFadeOut as TweenSpec<Float>
        val fadeInTween = predictiveFadeIn as TweenSpec<Float>

        assertEquals(expectedEasing, QingMotionTokens.NavPredictiveEasing)

        assertEquals(260, spatialTween.durationMillis)
        assertEquals(0, spatialTween.delay)
        assertEquals(expectedEasing, spatialTween.easing)

        assertEquals(90, fadeOutTween.durationMillis)
        assertEquals(0, fadeOutTween.delay)
        assertEquals(LinearEasing, fadeOutTween.easing)

        assertEquals(170, fadeInTween.durationMillis)
        assertEquals(90, fadeInTween.delay)
        assertEquals(expectedEasing, fadeInTween.easing)

        // Outgoing surface is gone exactly when the incoming one starts to appear: the official spec
        // shows both surfaces never being visible at the same time.
        assertEquals(
            fadeOutTween.delay + fadeOutTween.durationMillis,
            fadeInTween.delay,
        )
        val handoffFraction =
            (fadeOutTween.delay + fadeOutTween.durationMillis).toFloat() / spatialTween.durationMillis
        assertEquals(0.35f, handoffFraction, 0.01f)
        assertTrue(fadeOutTween.delay + fadeOutTween.durationMillis <= spatialTween.durationMillis)
        assertTrue(fadeInTween.delay + fadeInTween.durationMillis <= spatialTween.durationMillis)

        val forwardEnterSpatial: TweenSpec<Float> = QingMotionTokens.navForwardEnterSpatial()
        val forwardEnterFadeIn: TweenSpec<Float> = QingMotionTokens.navForwardFadeIn()
        assertEquals(300, forwardEnterSpatial.durationMillis)
        assertEquals(HeroEnterEasing, forwardEnterSpatial.easing)
        assertEquals(180, forwardEnterFadeIn.durationMillis)
        assertEquals(LinearOutSlowInEasing, forwardEnterFadeIn.easing)
        assertEquals(0.985f, QingMotionTokens.NAV_FORWARD_ENTER_SCALE, 1e-4f)
        assertEquals(0.10f, QingMotionTokens.NAV_FORWARD_SLIDE_FRACTION, 1e-4f)

        val sheetEnter: TweenSpec<Float> = QingMotionTokens.sheetEnterSpatial()
        val sheetExit: TweenSpec<Float> = QingMotionTokens.sheetExitSpatial()
        assertEquals(280, sheetEnter.durationMillis)
        assertEquals(HeroEnterEasing, sheetEnter.easing)
        assertEquals(200, sheetExit.durationMillis)
        assertEquals(QingMotionTokens.SheetExitEasing, sheetExit.easing)
    }

    @Test
    fun `custom gesture card transform applies decelerate curve, 90 percent min scale, and edge direction`() {
        val decelerate = CubicBezierEasing(0f, 0f, 0f, 1f)
        assertEquals(decelerate, QingPredictiveBackDefaults.StandardDecelerateEasing)

        val start = QingPredictiveBackDefaults.computeTransform(
            progress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        assertEquals(0f, start.easedProgress, 1e-4f)
        assertEquals(1f, start.scale, 1e-4f)
        assertEquals(0f, start.cornerRadiusDp, 1e-4f)
        assertEquals(1f, start.backdropAlphaMultiplier, 1e-4f)
        assertEquals(1f, start.shiftDirection, 1e-4f)

        val midProgress = 0.5f
        val expectedMidEased = decelerate.transform(midProgress)
        val midLeft = QingPredictiveBackDefaults.computeTransform(
            progress = midProgress,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        assertEquals(expectedMidEased, midLeft.easedProgress, 1e-4f)
        assertEquals(1f - expectedMidEased * 0.10f, midLeft.scale, 1e-4f)
        assertTrue(midLeft.scale in 0.90f..0.95f)
        assertEquals(expectedMidEased * 28f, midLeft.cornerRadiusDp, 1e-4f)
        assertEquals(1f - expectedMidEased * 0.45f, midLeft.backdropAlphaMultiplier, 1e-4f)
        assertEquals(1f, midLeft.shiftDirection, 1e-4f)

        val endRight = QingPredictiveBackDefaults.computeTransform(
            progress = 1f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
        )
        assertEquals(1f, endRight.easedProgress, 1e-4f)
        assertEquals(0.90f, endRight.scale, 1e-4f)
        assertEquals(28f, endRight.cornerRadiusDp, 1e-4f)
        assertEquals(0.55f, endRight.backdropAlphaMultiplier, 1e-4f)
        assertEquals(-1f, endRight.shiftDirection, 1e-4f)

        val clampedHigh = QingPredictiveBackDefaults.computeTransform(
            progress = 1.8f,
            swipeEdge = BackEventCompat.EDGE_NONE,
        )
        assertEquals(0.90f, clampedHigh.scale, 1e-4f)
        assertEquals(28f, clampedHigh.cornerRadiusDp, 1e-4f)
        assertEquals(0.55f, clampedHigh.backdropAlphaMultiplier, 1e-4f)
        assertEquals(0f, clampedHigh.shiftDirection, 1e-4f)

        val clampedLow = QingPredictiveBackDefaults.computeTransform(
            progress = -0.3f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        assertEquals(1f, clampedLow.scale, 1e-4f)
        assertEquals(0f, clampedLow.cornerRadiusDp, 1e-4f)
        assertEquals(1f, clampedLow.backdropAlphaMultiplier, 1e-4f)
    }

    @Test
    fun `max shift formula enforces 8dp margin and non-negative floor with clamped vertical shift and cached shapes`() {
        val marginPx = 24f // e.g., 8dp at xxhdpi (3.0 density)
        assertEquals(30f, QingPredictiveBackDefaults.computeMaxShiftPx(1080f, marginPx), 1e-4f)
        assertEquals(96f, QingPredictiveBackDefaults.computeMaxShiftPx(2400f, marginPx), 1e-4f)
        assertEquals(0f, QingPredictiveBackDefaults.computeMaxShiftPx(320f, marginPx), 1e-4f)

        val maxShiftY = 96f
        assertEquals(
            0f,
            QingPredictiveBackDefaults.computeVerticalShiftPx(0f, 2400f, maxShiftY),
            1e-4f,
        )
        val downShift = QingPredictiveBackDefaults.computeVerticalShiftPx(240f, 2400f, maxShiftY)
        assertTrue(downShift in 0f..maxShiftY)
        val upClamped = QingPredictiveBackDefaults.computeVerticalShiftPx(-3000f, 2400f, maxShiftY)
        assertEquals(-maxShiftY, upClamped, 1e-4f)

        assertSame(
            QingPredictiveBackDefaults.cachedRoundedShape(14.05f),
            QingPredictiveBackDefaults.cachedRoundedShape(14.08f),
        )
    }

    @Test
    fun `available vertical height subtracts system insets and release velocity follows swipe edge`() {
        val marginPx = 24f // 8dp at 3.0 density
        val verticalSystemInsetsPx = 200f
        assertEquals(
            86f,
            QingPredictiveBackDefaults.computeMaxVerticalShiftPx(
                containerHeightPx = 2400f,
                verticalSystemInsetsPx = verticalSystemInsetsPx,
                marginPx = marginPx,
            ),
            1e-4f,
        )
        assertEquals(
            0f,
            QingPredictiveBackDefaults.computeMaxVerticalShiftPx(
                containerHeightPx = 400f,
                verticalSystemInsetsPx = 200f,
                marginPx = marginPx,
            ),
            1e-4f,
        )

        val leftFling = QingPredictiveBackDefaults.computeReleaseVelocity(
            prevProgress = 0.05f,
            prevDeltaY = 10f,
            prevTimeNanos = 1_000_000_000L,
            lastProgress = 0.35f,
            lastDeltaY = 90f,
            lastTimeNanos = 1_020_000_000L,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            viewportWidthPx = 1080f,
            viewportHeightPx = 2400f,
            verticalSystemInsetsPx = verticalSystemInsetsPx,
            marginPx = marginPx,
        )
        assertTrue(leftFling.x > 0f)
        assertTrue(leftFling.y > 0f)

        val rightFling = QingPredictiveBackDefaults.computeReleaseVelocity(
            prevProgress = 0.05f,
            prevDeltaY = 0f,
            prevTimeNanos = 1_000_000_000L,
            lastProgress = 0.35f,
            lastDeltaY = 0f,
            lastTimeNanos = 1_020_000_000L,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
            viewportWidthPx = 1080f,
            viewportHeightPx = 2400f,
            verticalSystemInsetsPx = verticalSystemInsetsPx,
            marginPx = marginPx,
        )
        assertTrue(rightFling.x < 0f)
        assertEquals(0f, rightFling.y, 1e-4f)

        assertEquals(
            Offset.Zero,
            QingPredictiveBackDefaults.computeReleaseVelocity(
                prevProgress = 0.1f,
                prevDeltaY = 0f,
                prevTimeNanos = 1_000_000_000L,
                lastProgress = 0.2f,
                lastDeltaY = 0f,
                lastTimeNanos = 1_001_000_000L, // < 4ms dt guard
                swipeEdge = BackEventCompat.EDGE_LEFT,
                viewportWidthPx = 1080f,
                viewportHeightPx = 2400f,
                verticalSystemInsetsPx = verticalSystemInsetsPx,
                marginPx = marginPx,
            ),
        )
    }

    @Test
    fun `secondary nav backdrop shows only while two non-transparent routes hand off`() {
        assertFalse(
            shouldRenderSecondaryNavBackdrop(
                currentRoute = QingRoute.OVERLAY_EMPTY,
                previousRoute = null,
                visibleRoutes = listOf(QingRoute.OVERLAY_EMPTY),
            ),
        )
        assertFalse(
            shouldRenderSecondaryNavBackdrop(
                currentRoute = QingRoute.ABOUT,
                previousRoute = QingRoute.OVERLAY_EMPTY,
                visibleRoutes = listOf(QingRoute.OVERLAY_EMPTY, QingRoute.ABOUT),
            ),
        )
        // Predictive back drag on UPDATE_LOG: visibleEntries still only has UPDATE_LOG before commit,
        // so currentRoute + previousRoute must keep the backdrop mounted from the very first drag pixel.
        assertTrue(
            shouldRenderSecondaryNavBackdrop(
                currentRoute = QingRoute.UPDATE_LOG,
                previousRoute = QingRoute.ABOUT,
                visibleRoutes = listOf(QingRoute.UPDATE_LOG),
            ),
        )
        assertTrue(
            shouldRenderSecondaryNavBackdrop(
                currentRoute = QingRoute.UPDATE_LOG,
                previousRoute = QingRoute.ABOUT,
                visibleRoutes = listOf(QingRoute.ABOUT, QingRoute.UPDATE_LOG),
            ),
        )
        // Committed pop back to the first overlay route: previousRoute becomes OVERLAY_EMPTY, while
        // visibleEntries keeps both overlay entries until the 260ms fade-through finishes.
        assertTrue(
            shouldRenderSecondaryNavBackdrop(
                currentRoute = QingRoute.ABOUT,
                previousRoute = QingRoute.OVERLAY_EMPTY,
                visibleRoutes = listOf(QingRoute.ABOUT, QingRoute.UPDATE_LOG),
            ),
        )
        assertFalse(
            shouldRenderSecondaryNavBackdrop(
                currentRoute = QingRoute.ABOUT,
                previousRoute = QingRoute.OVERLAY_EMPTY,
                visibleRoutes = listOf(QingRoute.ABOUT),
            ),
        )
    }

    @Test
    fun `early predictive back guard intercepts only during enter transition or active early back`() {
        // Without a handler, never intercept.
        assertFalse(
            shouldInterceptEarlyPredictiveBack(
                hasImmediateBackHandler = false,
                currentState = EnterExitState.PreEnter,
                targetState = EnterExitState.Visible,
                isHandlingEarlyBack = false,
                isDismissingEarlyBack = false,
            ),
        )
        // Entering (PreEnter -> Visible): must intercept so NavHost does not seekTo(currentState).
        assertTrue(
            shouldInterceptEarlyPredictiveBack(
                hasImmediateBackHandler = true,
                currentState = EnterExitState.PreEnter,
                targetState = EnterExitState.Visible,
                isHandlingEarlyBack = false,
                isDismissingEarlyBack = false,
            ),
        )
        // Settled (Visible -> Visible) and idle: hand control back to NavHost native predictive back.
        assertFalse(
            shouldInterceptEarlyPredictiveBack(
                hasImmediateBackHandler = true,
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.Visible,
                isHandlingEarlyBack = false,
                isDismissingEarlyBack = false,
            ),
        )
        // Settled mid-gesture: keep ownership until gesture completes or cancels.
        assertTrue(
            shouldInterceptEarlyPredictiveBack(
                hasImmediateBackHandler = true,
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.Visible,
                isHandlingEarlyBack = true,
                isDismissingEarlyBack = false,
            ),
        )
        // Dismissing early back: keep ownership until pop finishes.
        assertTrue(
            shouldInterceptEarlyPredictiveBack(
                hasImmediateBackHandler = true,
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.Visible,
                isHandlingEarlyBack = false,
                isDismissingEarlyBack = true,
            ),
        )
        // Normal exit (Visible -> PostExit): do not intercept.
        assertFalse(
            shouldInterceptEarlyPredictiveBack(
                hasImmediateBackHandler = true,
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.PostExit,
                isHandlingEarlyBack = false,
                isDismissingEarlyBack = false,
            ),
        )
    }

    @Test
    fun `top bar back requests wait until the enter transition settles`() {
        assertTrue(isRouteTransitionEntering(EnterExitState.PreEnter, EnterExitState.Visible))
        assertFalse(isRouteTransitionSettled(EnterExitState.PreEnter, EnterExitState.Visible))
        assertTrue(isRouteTransitionSettled(EnterExitState.Visible, EnterExitState.Visible))
        assertFalse(isRouteTransitionEntering(EnterExitState.Visible, EnterExitState.Visible))
        assertFalse(isRouteTransitionSettled(EnterExitState.Visible, EnterExitState.PostExit))
    }

    @Test
    fun `early back pop suppresses redundant overlay reveal fade from black`() {
        val revealState = OverlayRevealState()
        val scaleProvider = { 0f }
        val alphaProvider = { 0f }

        // Normal pop reveal binds providers so ShellOverlayGate runs 110%->100% + fade-in.
        var suppressed = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = true,
            wasSuppressedForTransition = false,
            scaleProvider = scaleProvider,
            alphaProvider = alphaProvider,
        )
        assertFalse(suppressed)
        assertNotNull(revealState.activeScaleProvider)
        assertNotNull(revealState.activeAlphaProvider)

        // Settling clears providers.
        suppressed = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = false,
            wasSuppressedForTransition = suppressed,
            scaleProvider = scaleProvider,
            alphaProvider = alphaProvider,
        )
        assertFalse(suppressed)
        assertNull(revealState.activeScaleProvider)
        assertNull(revealState.activeAlphaProvider)

        // Early-back pop sets suppressNextReveal = true before popBackStack().
        revealState.suppressNextReveal = true
        suppressed = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = true,
            wasSuppressedForTransition = false,
            scaleProvider = scaleProvider,
            alphaProvider = alphaProvider,
        )
        assertTrue(suppressed)
        assertFalse(revealState.suppressNextReveal)
        assertNull(revealState.activeScaleProvider)
        assertNull(revealState.activeAlphaProvider)

        // Subsequent recompositions during the same pop transition remain suppressed.
        suppressed = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = true,
            wasSuppressedForTransition = suppressed,
            scaleProvider = scaleProvider,
            alphaProvider = alphaProvider,
        )
        assertTrue(suppressed)
        assertNull(revealState.activeScaleProvider)
        assertNull(revealState.activeAlphaProvider)

        // Once transition settles, the next normal pop reveal works again.
        suppressed = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = false,
            wasSuppressedForTransition = suppressed,
            scaleProvider = scaleProvider,
            alphaProvider = alphaProvider,
        )
        assertFalse(suppressed)
        suppressed = syncOverlayRevealState(
            revealState = revealState,
            isPopReveal = true,
            wasSuppressedForTransition = suppressed,
            scaleProvider = scaleProvider,
            alphaProvider = alphaProvider,
        )
        assertFalse(suppressed)
        assertNotNull(revealState.activeScaleProvider)
        assertNotNull(revealState.activeAlphaProvider)
    }

    @Test
    fun `background tap scrim is disabled while dismissing or exiting`() {
        assertTrue(shouldSwallowBackgroundTaps(isDismissingEarlyBack = false, targetState = EnterExitState.Visible))
        assertTrue(shouldSwallowBackgroundTaps(isDismissingEarlyBack = false, targetState = EnterExitState.PreEnter))
        assertFalse(shouldSwallowBackgroundTaps(isDismissingEarlyBack = true, targetState = EnterExitState.Visible))
        assertFalse(shouldSwallowBackgroundTaps(isDismissingEarlyBack = false, targetState = EnterExitState.PostExit))
    }
}
