@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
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

    val sliderState = rememberSliderState(
        value = value,
        steps = steps,
        trackRange = valueRange,
    )
    sliderState.value = value
    Slider(
        state = sliderState,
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
    val color = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(width = 4.dp, height = 38.dp)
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
    val range = state.trackRange
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    fun fractionOf(inValue: Float): Float =
        ((inValue - range.start) / span).coerceIn(0f, 1f)

    val thumbFraction = fractionOf(state.value)
    val centerFraction = centerValue?.let { fractionOf(it) } ?: 0f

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
    val activeDotColor = if (enabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val inactiveDotColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outline
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp),
    ) {
        val trackHeightPx = 16.dp.toPx()
        val halfTrack = trackHeightPx / 2f
        val centerY = size.height / 2f
        // Horizontal safety margin: thumbWidth / 2 + 2.dp, so the rounded
        // track end caps stay intact when the thumb sits at either extreme.
        val insetPx = 4.dp.toPx()
        val leftEdge = insetPx
        val rightEdge = size.width - insetPx
        val usable = (rightEdge - leftEdge).coerceAtLeast(0f)
        fun xFor(fraction: Float): Float = leftEdge + fraction.coerceIn(0f, 1f) * usable

        val gapPx = 6.dp.toPx()
        val outerRadius = 8.dp.toPx()
        val innerRadius = 2.dp.toPx()
        val thumbX = xFor(thumbFraction)

        fun segment(startX: Float, endX: Float, startRadius: Float, endRadius: Float, color: Color) {
            val widthPx = endX - startX
            if (widthPx < 0.5f) return
            val startR = minOf(startRadius, halfTrack, widthPx / 2f)
            val endR = minOf(endRadius, halfTrack, widthPx / 2f)
            val top = centerY - halfTrack
            val bottom = centerY + halfTrack
            val path = Path().apply {
                moveTo(startX + startR, top)
                lineTo(endX - endR, top)
                arcTo(Rect(endX - 2f * endR, top, endX, bottom), -90f, 90f, false)
                lineTo(endX, bottom - endR)
                arcTo(Rect(endX - 2f * endR, top, endX, bottom), 0f, 90f, false)
                lineTo(startX + startR, bottom)
                arcTo(Rect(startX, top, startX + 2f * startR, bottom), 90f, 90f, false)
                lineTo(startX, top + startR)
                arcTo(Rect(startX, top, startX + 2f * startR, bottom), 180f, 90f, false)
                close()
            }
            drawPath(path, color)
        }

        // Inactive track runs on both sides of the thumb gap.
        segment(leftEdge, thumbX - gapPx, outerRadius, innerRadius, inactiveColor)
        segment(thumbX + gapPx, rightEdge, innerRadius, outerRadius, inactiveColor)

        // Active track runs from the centre stop (or the start edge for
        // unidirectional sliders) toward the thumb, never entering the gap.
        val centerX = xFor(centerFraction)
        if (thumbFraction > centerFraction) {
            segment(
                startX = centerX,
                endX = thumbX - gapPx,
                startRadius = if (centerFraction == 0f) outerRadius else innerRadius,
                endRadius = innerRadius,
                color = activeColor,
            )
        } else if (thumbFraction < centerFraction) {
            segment(
                startX = thumbX + gapPx,
                endX = centerX,
                startRadius = innerRadius,
                endRadius = innerRadius,
                color = activeColor,
            )
        }

        if (stopCount > 1) {
            val activeMin = minOf(centerFraction, thumbFraction)
            val activeMax = maxOf(centerFraction, thumbFraction)
            // Endpoint stops are intentionally skipped: a dot centred on the
            // track's rounded end cap would bite a visible notch out of the
            // 8.dp corner. Intermediate stops keep the step rhythm.
            for (index in 1 until stopCount - 1) {
                val dotFraction = index.toFloat() / (stopCount - 1).toFloat()
                val isActive = activeMax > activeMin &&
                    dotFraction >= activeMin - 0.001f &&
                    dotFraction <= activeMax + 0.001f
                drawCircle(
                    color = if (isActive) activeDotColor else inactiveDotColor,
                    radius = 2.dp.toPx(),
                    center = Offset(xFor(dotFraction), centerY),
                )
            }
        }
    }
}
