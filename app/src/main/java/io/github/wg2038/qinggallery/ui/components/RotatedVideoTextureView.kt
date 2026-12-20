package io.github.wg2038.qinggallery.ui.components

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.view.MotionEvent
import android.view.TextureView
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.roundToInt

/**
 * [TextureView] that applies a video stream's `unappliedRotationDegrees` matrix itself so
 * portrait clips render upright without Media3's `PlayerView`.
 */
internal class RotatedVideoTextureView(
    context: Context,
    private val passThroughTouch: Boolean,
    transparentBackground: Boolean,
) : TextureView(context) {

    constructor(context: Context) : this(
        context = context,
        passThroughTouch = false,
        transparentBackground = false,
    )

    private var boundPlayer: ExoPlayer? = null

    var unappliedRotation: Int = 0
        set(value) {
            if (field != value) {
                field = value
                applyRotationTransform()
            }
        }

    init {
        if (transparentBackground) {
            isOpaque = false
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
        }
    }

    fun bindPlayer(player: ExoPlayer) {
        if (boundPlayer !== player) {
            boundPlayer?.clearVideoTextureView(this)
            boundPlayer = player
            player.setVideoTextureView(this)
        }
    }

    fun unbindPlayer() {
        boundPlayer?.clearVideoTextureView(this)
        boundPlayer = null
    }

    fun requestFrameRedraw() {
        invalidate()
        postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyRotationTransform()
    }

    private fun applyRotationTransform() {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        val matrix = Matrix()
        if (viewWidth > 0f && viewHeight > 0f && unappliedRotation != 0) {
            val pivotX = viewWidth / 2f
            val pivotY = viewHeight / 2f
            matrix.postRotate(unappliedRotation.toFloat(), pivotX, pivotY)
            val originalRect = RectF(0f, 0f, viewWidth, viewHeight)
            val rotatedRect = RectF()
            matrix.mapRect(rotatedRect, originalRect)
            if (rotatedRect.width() > 0f && rotatedRect.height() > 0f) {
                matrix.postScale(
                    viewWidth / rotatedRect.width(),
                    viewHeight / rotatedRect.height(),
                    pivotX,
                    pivotY,
                )
            }
        }
        setTransform(matrix)
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean =
        if (passThroughTouch) false else super.dispatchTouchEvent(ev)

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean =
        if (passThroughTouch) false else super.onTouchEvent(event)
}

/**
 * Fits a child surface to [aspect] inside the available constraints, reproducing the
 * letterboxed fit behavior without relying on media3-ui's `PlayerView`.
 */
internal fun Modifier.fitVideoAspect(aspect: Float): Modifier = layout { measurable, constraints ->
    val maxW = constraints.maxWidth.coerceAtLeast(1).toFloat()
    val maxH = constraints.maxHeight.coerceAtLeast(1).toFloat()
    val boxAspect = maxW / maxH
    val (fitW, fitH) = if (aspect > boxAspect) {
        maxW.roundToInt() to (maxW / aspect).roundToInt().coerceAtLeast(1)
    } else {
        (maxH * aspect).roundToInt().coerceAtLeast(1) to maxH.roundToInt()
    }
    val placeable = measurable.measure(Constraints.fixed(fitW, fitH))
    layout(fitW, fitH) {
        placeable.place(0, 0)
    }
}
