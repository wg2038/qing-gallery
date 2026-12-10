@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared M3 Expressive discrete slider for both editors.
 *
 * The slider operates in caller-defined *step units* (for example 0..10 for
 * filter intensity, -5..5 for a bipolar adjustment, -45..45 degrees for
 * straighten): callers convert to and from their internal render values.
 * [steps] is forwarded to Material [Slider] as interior tick count, so the
 * thumb snaps to whole step values. [centerValue], when given, draws the
 * active track from that centre stop toward the thumb instead of from the
 * start edge, and crossing onto the centre stop fires a confirm haptic
 * instead of a tick. All haptics are deduplicated on the rounded step, never
 * on raw float changes. Set [hapticsEnabled] = false for sliders whose caller
 * owns custom step logic (the straighten magnet).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QingExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    centerValue: Float? = null,
    stopIndicatorCount: Int? = null,
    hapticsEnabled: Boolean = true,
) {
    val view = LocalView.current
    var lastStep by remember(valueRange.start, valueRange.endInclusive) {
        mutableIntStateOf(value.roundToInt())
    }
    val confirmStep = centerValue?.roundToInt()

    Slider(
        value = value,
        onValueChange = { newValue ->
            val newStep = newValue.roundToInt()
            if (hapticsEnabled && enabled && newStep != lastStep) {
                if (confirmStep != null && newStep == confirmStep) {
                    QingEditorHaptics.confirm(view)
                } else {
                    QingEditorHaptics.tick(view)
                }
                lastStep = newStep
            }
            onValueChange(newValue)
        },
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        thumb = { state -> QingExpressiveThumb(isDragging = state.isDragging, enabled = enabled) },
        track = { state ->
            QingExpressiveTrack(
                state = state,
                centerValue = centerValue,
                stopCount = stopIndicatorCount ?: if (steps > 0) steps + 2 else 0,
                enabled = enabled,
            )
        },
    )
}

@Composable
private fun QingExpressiveThumb(isDragging: Boolean, enabled: Boolean) {
    val width by animateDpAsState(
        targetValue = if (isDragging) 10.dp else 5.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "qing_expressive_slider_thumb_width",
    )
    val color = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(width = width, height = 28.dp)
            .clip(RoundedCornerShape(50))
            .background(color),
    )
}

@Composable
private fun QingExpressiveTrack(
    state: SliderState,
    centerValue: Float?,
    stopCount: Int,
    enabled: Boolean,
) {
    val range = state.valueRange
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    fun fractionOf(inValue: Float): Float =
        ((inValue - range.start) / span).coerceIn(0f, 1f)

    val thumbFraction = fractionOf(state.value)
    val centerFraction = centerValue?.let { fractionOf(it) } ?: 0f
    val activeStart = min(centerFraction, thumbFraction)
    val activeEnd = max(centerFraction, thumbFraction)

    val inactiveColor = if (enabled) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val activeColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(inactiveColor),
        )
        if (activeEnd > activeStart) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset {
                        IntOffset(
                            x = (activeStart * maxWidth.toPx()).roundToInt(),
                            y = 0,
                        )
                    }
                    .width(maxWidth * (activeEnd - activeStart))
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(activeColor),
            )
        }
        if (stopCount > 1) {
            val onActiveDot = MaterialTheme.colorScheme.onPrimary
            val onInactiveDot = MaterialTheme.colorScheme.primary
            for (index in 0 until stopCount) {
                val dotFraction = index.toFloat() / (stopCount - 1).toFloat()
                val isActive = dotFraction >= activeStart - 0.001f &&
                    dotFraction <= activeEnd + 0.001f &&
                    activeEnd > activeStart
                val dotColor: Color = if (isActive && enabled) onActiveDot else onInactiveDot
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset {
                            IntOffset(
                                x = (dotFraction * maxWidth.toPx()).roundToInt() - 2.dp.roundToPx() / 2,
                                y = 0,
                            )
                        }
                        .size(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(dotColor),
                )
            }
        }
    }
}
