package io.github.wg2038.qinggallery.core.designsystem

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QingPredictiveBackTest {

    @Test
    fun `predictive back navigation specs use deterministic tween curves while spring tokens remain intact`() {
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

        val spatialTween = predictiveSpatial as TweenSpec<Float>
        val fadeOutTween = predictiveFadeOut as TweenSpec<Float>
        assertEquals(QingMotionTokens.NAV_PREDICTIVE_DURATION_MS, spatialTween.durationMillis)
        assertEquals(QingMotionTokens.NAV_PREDICTIVE_FADE_OUT_MS, fadeOutTween.durationMillis)
        assertEquals(QingMotionTokens.NAV_PREDICTIVE_FADE_IN_MS, (predictiveFadeIn as TweenSpec<Float>).durationMillis)
        assertEquals(QingMotionTokens.NavPredictiveScaleEasing, spatialTween.easing)
        assertEquals(QingMotionTokens.NavPredictiveFadeEasing, fadeOutTween.easing)

        assertTrue(QingMotionTokens.spatialNoBouncy<Float>() is SpringSpec<Float>)
        assertTrue(QingMotionTokens.spatialExpressive<Float>() is SpringSpec<Float>)
        assertTrue(QingMotionTokens.effectsDefault<Float>() is SpringSpec<Float>)
    }

    @Test
    fun `predictive back card transform maps progress and swipe edge accurately with clamping`() {
        val start = QingPredictiveBackDefaults.computeTransform(
            progress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        assertEquals(1f, start.scale, 1e-4f)
        assertEquals(0f, start.cornerRadiusDp, 1e-4f)
        assertEquals(1f, start.backdropAlphaMultiplier, 1e-4f)
        assertEquals(1f, start.shiftDirection, 1e-4f)

        val midLeft = QingPredictiveBackDefaults.computeTransform(
            progress = 0.5f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        assertEquals(0.94f, midLeft.scale, 1e-4f)
        assertEquals(14f, midLeft.cornerRadiusDp, 1e-4f)
        assertEquals(0.775f, midLeft.backdropAlphaMultiplier, 1e-4f)
        assertEquals(1f, midLeft.shiftDirection, 1e-4f)

        val endRight = QingPredictiveBackDefaults.computeTransform(
            progress = 1f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
        )
        assertEquals(0.88f, endRight.scale, 1e-4f)
        assertEquals(28f, endRight.cornerRadiusDp, 1e-4f)
        assertEquals(0.55f, endRight.backdropAlphaMultiplier, 1e-4f)
        assertEquals(-1f, endRight.shiftDirection, 1e-4f)

        val clamped = QingPredictiveBackDefaults.computeTransform(
            progress = 1.8f,
            swipeEdge = BackEventCompat.EDGE_NONE,
        )
        assertEquals(0.88f, clamped.scale, 1e-4f)
        assertEquals(28f, clamped.cornerRadiusDp, 1e-4f)
        assertEquals(0.55f, clamped.backdropAlphaMultiplier, 1e-4f)
        assertEquals(0f, clamped.shiftDirection, 1e-4f)
    }
}
