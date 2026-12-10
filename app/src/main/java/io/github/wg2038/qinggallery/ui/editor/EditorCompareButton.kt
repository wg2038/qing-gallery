@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens

/**
 * Shared press-and-hold "compare with original" button for the image and video editors.
 *
 * Icon-only by design: a 24dp glyph on a 44dp pill keeps the M3E circular icon-button footprint
 * without a text label. Callers anchor it in a fixed viewport corner (never inside the
 * aspect-fitted stage box), so its position cannot move when the compared original changes the
 * fitted size underneath the finger.
 *
 * The gesture rides [awaitEachGesture] + [waitForUpOrCancellation]: once the down lands, finger
 * micro-movement (or sliding off the pill) no longer cancels the comparison the way the old
 * tap-gesture `onPress` did, and the comparison always clears on up or cancellation.
 */
@Composable
fun EditorCompareButton(
    onCompareChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isComparingOriginal: Boolean = false,
) {
    val latestOnCompareChanged by rememberUpdatedState(onCompareChanged)
    val pressScale by animateFloatAsState(
        targetValue = if (isComparingOriginal) 0.92f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "editor_compare_press_scale",
    )
    Surface(
        shape = QingShapeTokens.Pill,
        color = Color.Black.copy(alpha = if (isComparingOriginal) 0.72f else 0.56f),
        contentColor = Color.White,
        shadowElevation = 2.dp,
        tonalElevation = 0.dp,
        modifier = modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    latestOnCompareChanged(true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        latestOnCompareChanged(false)
                    }
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = QingIcons.Compare,
                contentDescription = stringResource(R.string.editor_hold_compare),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
