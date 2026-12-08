@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.graphics.shapes.Morph
import io.github.wg2038.qinggallery.core.designsystem.theme.cubicsToPath

/**
 * Continuous MaterialShapes silhouette loader.
 *
 * The official [androidx.compose.material3.LoadingIndicator] holds each morph at its target for
 * ~650ms before starting the next segment, which reads as a hitch in a large brand badge or a
 * persistent startup loader. This indicator drives rotation and a reverse morph from one infinite
 * transition instead: the rotation loops seamlessly and the morph eases to a stop at both ends of
 * its reversal, so the silhouette never pauses or snaps.
 */
@Composable
fun QingMorphingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    rotationDurationMillis: Int = 6000,
    morphDurationMillis: Int = 2200,
) {
    val shapeMorph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val transition = rememberInfiniteTransition(label = "qing_morphing_indicator")
    val rotation = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = rotationDurationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "qing_morphing_indicator_rotation",
    )
    val morph = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = morphDurationMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "qing_morphing_indicator_morph",
    )

    Canvas(modifier = modifier.progressSemantics()) {
        drawPath(
            path = cubicsToPath(
                cubics = shapeMorph.asCubics(morph.value),
                size = size,
                rotationDegrees = rotation.value,
            ),
            color = color,
        )
    }
}
