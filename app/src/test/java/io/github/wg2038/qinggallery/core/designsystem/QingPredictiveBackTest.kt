package io.github.wg2038.qinggallery.core.designsystem

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QingPredictiveBackTest {

    @Test
    fun `fullscreen surface predictive specs use early fade-out and overlapping destination fade-in without white-flash gap`() {
        val predictiveSpatial: FiniteAnimationSpec<Float> = QingMotionTokens.navPredictiveSpatial()
        val predictiveFadeOut: FiniteAnimationSpec<Float> = QingMotionTokens.navPredictiveFadeOut()
        val predictiveFadeIn: FiniteAnimationSpec<Float> = QingMotionTokens.navPredictiveFadeIn()
        val forwardSpatial: FiniteAnimationSpec<Float> = QingMotionTokens.navForwardSpatial()
        val forwardFade: FiniteAnimationSpec<Float> = QingMotionTokens.navForwardFade()

        assertTrue(predictiveSpatial is TweenSpec<Float>)
        assertTrue(predictiveFadeOut is TweenSpec<Float>)
        assertTrue(predictiveFadeIn is TweenSpec<Float>)
        assertTrue(forwardSpatial is TweenSpec<Float>)
        assertTrue(forwardFade is TweenSpec<Float>)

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

        assertEquals(200, fadeInTween.durationMillis)
        assertEquals(30, fadeInTween.delay)
        assertEquals(expectedEasing, fadeInTween.easing)

        assertTrue(fadeInTween.delay < fadeOutTween.delay + fadeOutTween.durationMillis)
        assertTrue(fadeOutTween.delay + fadeOutTween.durationMillis <= spatialTween.durationMillis)
        assertTrue(fadeInTween.delay + fadeInTween.durationMillis <= spatialTween.durationMillis)

        assertTrue(QingMotionTokens.spatialNoBouncy<Float>() is SpringSpec<Float>)
        assertTrue(QingMotionTokens.spatialExpressive<Float>() is SpringSpec<Float>)
        assertTrue(QingMotionTokens.effectsDefault<Float>() is SpringSpec<Float>)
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
    fun `route scrim grows monotonically with drag progress and never exceeds its cap`() {
        assertEquals(0f, QingPredictiveBackDefaults.computeRouteScrimAlpha(0f), 1e-4f)
        assertEquals(0f, QingPredictiveBackDefaults.computeRouteScrimAlpha(-0.4f), 1e-4f)

        val mid = QingPredictiveBackDefaults.computeRouteScrimAlpha(0.5f)
        assertTrue(mid > 0f)
        assertTrue(mid < QingPredictiveBackDefaults.ROUTE_SCRIM_MAX_ALPHA)

        assertEquals(
            QingPredictiveBackDefaults.ROUTE_SCRIM_MAX_ALPHA,
            QingPredictiveBackDefaults.computeRouteScrimAlpha(1f),
            1e-4f,
        )
        assertEquals(
            QingPredictiveBackDefaults.ROUTE_SCRIM_MAX_ALPHA,
            QingPredictiveBackDefaults.computeRouteScrimAlpha(2.5f),
            1e-4f,
        )
        assertTrue(QingPredictiveBackDefaults.ROUTE_SCRIM_MAX_ALPHA in 0.2f..0.4f)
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
}
