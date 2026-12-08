package io.github.wg2038.qinggallery.core.designsystem.component

import android.graphics.Path as AndroidPath
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationEndReason
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.toPath
import io.github.wg2038.qinggallery.core.designsystem.theme.M3ExpressiveShapes
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Motion of the Material 3 Expressive indeterminate loading indicator.
 *
 * Every visual detail here matters; the three that make it read as one continuous, liquid motion
 * instead of a spinning sticker are:
 *
 * 1. the 90° step is carried by the morph progress itself (`progress * 90f`), never snapped,
 * 2. the morphed path is re-centered on the interpolated polygon center every frame,
 * 3. all shapes are scaled by a shared factor so the silhouette never pulses in size.
 */
@Stable
class MorphLoadingState internal constructor(
    private val steps: List<M3ExpressiveShapes.MorphStep>,
    private val scaleFactor: Float,
    private val morphProgress: Animatable<Float, AnimationVector1D>,
    private val globalRotation: Animatable<Float, AnimationVector1D>,
    private val rotationTargetAngle: MutableFloatState,
    private val currentIndex: MutableIntState,
) {
    private val androidPath = AndroidPath()
    private val composePath = androidPath.asComposePath()
    private val scaleMatrix = Matrix()

    fun draw(scope: DrawScope, color: Color) {
        val progress = morphProgress.value.coerceIn(0f, 1f)
        val step = steps[currentIndex.intValue % steps.size]
        step.morph.toPath(progress = progress, path = androidPath)
        M3ExpressiveShapes.processPath(
            path = composePath,
            size = scope.size,
            scaleFactor = scaleFactor,
            matrix = scaleMatrix,
            normalizedCenter = step.centerAt(progress),
        )
        val angle = (progress * 90f + rotationTargetAngle.floatValue + globalRotation.value) % 360f
        scope.rotate(degrees = angle, pivot = scope.center) {
            drawPath(path = composePath, color = color, style = Fill)
        }
    }
}

@Composable
fun rememberMorphLoadingState(
    morphHoldMillis: Long = MORPH_HOLD_MILLIS,
    rotationPeriodMillis: Int = MORPH_ROTATION_MILLIS,
): MorphLoadingState {
    val morphSequence = remember { M3ExpressiveShapes.buildMorphSequence() }
    val shapesScaleFactor = remember {
        M3ExpressiveShapes.calculateScaleFactor(M3ExpressiveShapes.sequence) * 0.92f
    }

    val morphProgress = remember { Animatable(0f) }
    val globalRotation = remember { Animatable(0f) }
    val rotationTargetAngle = remember { mutableFloatStateOf(90f) }
    val currentIndex = remember { mutableIntStateOf(0) }

    LaunchedEffect(morphHoldMillis, rotationPeriodMillis) {
        val morphSpec = spring<Float>(
            dampingRatio = 0.88f,
            stiffness = 180f,
            visibilityThreshold = 0.005f,
        )

        launch {
            while (true) {
                val deferred = async {
                    val result = morphProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = morphSpec,
                    )
                    if (result.endReason == AnimationEndReason.Finished) {
                        morphProgress.snapTo(0f)
                        currentIndex.intValue = (currentIndex.intValue + 1) % morphSequence.size
                        rotationTargetAngle.floatValue = (rotationTargetAngle.floatValue + 90f) % 360f
                    }
                }
                delay(morphHoldMillis)
                deferred.await()
            }
        }

        launch {
            while (true) {
                val current = globalRotation.value % 360f
                globalRotation.snapTo(current)
                val remainingMs = (rotationPeriodMillis * ((360f - current) / 360f))
                    .toInt()
                    .coerceAtLeast(1)
                globalRotation.animateTo(
                    targetValue = 360f,
                    animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing),
                )
                globalRotation.snapTo(0f)
            }
        }
    }

    return remember(morphSequence, shapesScaleFactor) {
        MorphLoadingState(
            steps = morphSequence,
            scaleFactor = shapesScaleFactor,
            morphProgress = morphProgress,
            globalRotation = globalRotation,
            rotationTargetAngle = rotationTargetAngle,
            currentIndex = currentIndex,
        )
    }
}

/**
 * Material 3 Expressive indeterminate progress shape: an organic silhouette that continuously morphs
 * through the Expressive shape family while turning.
 */
@Composable
fun QingMorphLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    state: MorphLoadingState = rememberMorphLoadingState(),
) {
    Box(
        modifier = modifier
            .size(size)
            .drawBehind { state.draw(this, color) },
    )
}

internal const val MORPH_HOLD_MILLIS: Long = 850L
internal const val MORPH_ROTATION_MILLIS: Int = 5_600
