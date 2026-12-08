@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import io.github.wg2038.qinggallery.core.designsystem.theme.cubicsToPath

/**
 * Strong S-curve for the per-segment travel: each morph races through the ambiguous in-between
 * silhouette and decelerates into the recognisable MaterialShapes outline, which is what makes the
 * seven-shape loop read as seven crisp shapes instead of a slow, smeared deformation.
 */
private val MorphSegmentEasing = CubicBezierEasing(0.75f, 0f, 0.25f, 1f)

/**
 * Continuous MaterialShapes silhouette loader.
 *
 * The official [androidx.compose.material3.LoadingIndicator] holds each morph at its target for
 * ~650ms before starting the next segment, which reads as a hitch in a large brand badge or a
 * persistent startup loader. This indicator instead walks the full multi-shape sequence as one
 * seamless loop: the shape list is closed end-to-start into a ring of [Morph]s and a single
 * continuous progress value sweeps over it, so the silhouette never holds, snaps or reverses.
 * Every segment is eased with [MorphSegmentEasing] so the travel between shapes is quick and the
 * recognisable outlines get the most screen time.
 */
@Composable
fun QingMorphingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    rotationDurationMillis: Int = 6000,
    morphDurationMillis: Int = 1100,
    polygons: List<RoundedPolygon> = LoadingIndicatorDefaults.IndeterminateIndicatorPolygons,
) {
    // Closing the sequence end-to-start keeps the loop seamless: the last polygon morphs back into
    // the first one instead of jumping. A single-shape list degrades to a static silhouette.
    val morphs = remember(polygons) {
        if (polygons.size < 2) {
            val single = polygons.firstOrNull() ?: MaterialShapes.Circle
            listOf(Morph(single, single))
        } else {
            List(polygons.size) { index ->
                Morph(polygons[index], polygons[(index + 1) % polygons.size])
            }
        }
    }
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
    val morphProgress = transition.animateFloat(
        initialValue = 0f,
        targetValue = morphs.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = morphDurationMillis * morphs.size,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "qing_morphing_indicator_morph",
    )

    Canvas(modifier = modifier.progressSemantics()) {
        val raw = morphProgress.value % morphs.size
        val segmentIndex = raw.toInt().coerceIn(0, morphs.lastIndex)
        // No hold frames at either end of a morph, so consecutive segments blend into one
        // uninterrupted deformation, but the strong S-curve keeps the travel between two outlines
        // fast and the seven official silhouettes themselves readable.
        val localFraction = (raw - segmentIndex).coerceIn(0f, 1f)
        val easedFraction = MorphSegmentEasing.transform(localFraction)
        drawPath(
            path = cubicsToPath(
                cubics = morphs[segmentIndex].asCubics(easedFraction),
                size = size,
                rotationDegrees = rotation.value,
            ),
            color = color,
        )
    }
}
