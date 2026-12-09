package io.github.wg2038.qinggallery.data.media

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorTransformState
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.MarkupStroke
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Android Canvas / pixel pipeline rendering non-destructive edits, sharpening,
 * pixelated mosaic privacy strokes, and geometric crop transforms.
 */
object ImageEditorRenderer {

    fun buildTransformedStageBitmap(
        source: Bitmap,
        transform: EditorTransformState,
        applyCrop: Boolean,
    ): Bitmap {
        val quarterTurns = ((transform.rotationQuarterTurns % 4) + 4) % 4
        var current = source
        var ownedTemp: Bitmap? = null

        if (quarterTurns != 0 || transform.flipHorizontal) {
            val matrix = Matrix().apply {
                if (quarterTurns != 0) postRotate(quarterTurns * 90f)
                if (transform.flipHorizontal) postScale(-1f, 1f)
            }
            val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (rotated !== current) {
                current = rotated
                ownedTemp = rotated
            }
        }

        if (abs(transform.straightenDegrees) > 0.1f) {
            val w = current.width
            val h = current.height
            val scale = ImageEditorMath.computeStraightenCoverScale(w, h, transform.straightenDegrees)
            val straightened = createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(straightened)
            val matrix = Matrix().apply {
                postTranslate(-w / 2f, -h / 2f)
                postScale(scale, scale)
                postRotate(transform.straightenDegrees)
                postTranslate(w / 2f, h / 2f)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(current, matrix, paint)
            ownedTemp?.recycle()
            current = straightened
            ownedTemp = straightened
        }

        // Width/height below 2 would make the coerceIn ranges below inverted
        // (max < min) and throw; a 1px stage has nothing meaningful to crop.
        if (applyCrop && !transform.cropRect.isFullFrame && current.width >= 2 && current.height >= 2) {
            val rect = transform.cropRect
            val leftPx = (rect.left * current.width).roundToInt().coerceIn(0, current.width - 2)
            val topPx = (rect.top * current.height).roundToInt().coerceIn(0, current.height - 2)
            val rightPx = (rect.right * current.width).roundToInt().coerceIn(leftPx + 1, current.width)
            val bottomPx = (rect.bottom * current.height).roundToInt().coerceIn(topPx + 1, current.height)
            val cropped = Bitmap.createBitmap(current, leftPx, topPx, rightPx - leftPx, bottomPx - topPx)
            if (cropped !== current) {
                ownedTemp?.recycle()
                current = cropped
                ownedTemp = cropped
            }
        }

        return if (current === source) {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } else if (!current.isMutable) {
            val copy = current.copy(Bitmap.Config.ARGB_8888, true)
            ownedTemp?.recycle()
            copy
        } else {
            current
        }
    }

    fun renderFullEditedBitmap(
        source: Bitmap,
        transform: EditorTransformState,
        adjustments: EditorAdjustments,
        preset: EditorFilterPreset,
        strokes: List<MarkupStroke>,
        filterIntensity: Float = 1f,
    ): Bitmap {
        val stage = buildTransformedStageBitmap(source, transform, applyCrop = true)
        val out = createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(adjustments, preset, filterIntensity)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(matrix))
        }
        canvas.drawBitmap(stage, 0f, 0f, paint)
        if (stage !== out) stage.recycle()

        if (adjustments.sharpness > 0.02f) {
            applyUnsharpMaskInPlace(out, adjustments.sharpness)
        }
        if (strokes.isNotEmpty()) {
            drawMarkupStrokes(canvas, out, strokes)
        }
        return out
    }

    fun drawMarkupStrokes(
        canvas: Canvas,
        backdropBitmap: Bitmap,
        strokes: List<MarkupStroke>,
    ) {
        val w = canvas.width.toFloat().coerceAtLeast(1f)
        val h = canvas.height.toFloat().coerceAtLeast(1f)
        val refSize = min(w, h)
        var pixelatedBitmap: Bitmap? = null
        var mosaicShader: BitmapShader? = null

        try {

        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            val strokePx = (stroke.widthFraction * refSize).coerceIn(4f, refSize * 0.14f)

            when (stroke.tool) {
                MarkupTool.BRUSH, MarkupTool.HIGHLIGHTER -> {
                    val path = Path()
                    val first = stroke.points.first()
                    path.moveTo(first.x * w, first.y * h)
                    for (i in 1 until stroke.points.size) {
                        val prev = stroke.points[i - 1]
                        val cur = stroke.points[i]
                        val midX = ((prev.x + cur.x) * 0.5f) * w
                        val midY = ((prev.y + cur.y) * 0.5f) * h
                        path.quadTo(prev.x * w, prev.y * h, midX, midY)
                    }
                    val last = stroke.points.last()
                    path.lineTo(last.x * w, last.y * h)

                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = if (stroke.tool == MarkupTool.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = strokePx * if (stroke.tool == MarkupTool.HIGHLIGHTER) 1.8f else 1f
                        color = stroke.colorArgb
                        if (stroke.tool == MarkupTool.HIGHLIGHTER) {
                            alpha = 115
                        }
                    }
                    canvas.drawPath(path, paint)
                }

                MarkupTool.RECTANGLE -> {
                    val start = stroke.points.first()
                    val end = stroke.points.last()
                    val left = min(start.x, end.x) * w
                    val top = min(start.y, end.y) * h
                    val right = max(start.x, end.x) * w
                    val bottom = max(start.y, end.y) * h
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = strokePx
                        strokeJoin = Paint.Join.ROUND
                        color = stroke.colorArgb
                    }
                    canvas.drawRect(left, top, right, bottom, paint)
                }

                MarkupTool.ARROW -> {
                    val start = stroke.points.first()
                    val end = stroke.points.last()
                    val x1 = start.x * w
                    val y1 = start.y * h
                    val x2 = end.x * w
                    val y2 = end.y * h
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = strokePx
                        color = stroke.colorArgb
                    }
                    canvas.drawLine(x1, y1, x2, y2, paint)

                    val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                    val headLen = max(24f, strokePx * 3.4f)
                    val spread = PI / 6.0
                    val ax1 = x2 - headLen * cos(angle - spread).toFloat()
                    val ay1 = y2 - headLen * sin(angle - spread).toFloat()
                    val ax2 = x2 - headLen * cos(angle + spread).toFloat()
                    val ay2 = y2 - headLen * sin(angle + spread).toFloat()
                    canvas.drawLine(x2, y2, ax1, ay1, paint)
                    canvas.drawLine(x2, y2, ax2, ay2, paint)
                }

                MarkupTool.MOSAIC_BLUR -> {
                    if (mosaicShader == null) {
                        val blockDivisor = max(12, (min(backdropBitmap.width, backdropBitmap.height) / 38))
                        val tinyW = (backdropBitmap.width / blockDivisor).coerceAtLeast(8)
                        val tinyH = (backdropBitmap.height / blockDivisor).coerceAtLeast(8)
                        val tiny = backdropBitmap.scale(tinyW, tinyH)
                        val pixelated = tiny.scale(backdropBitmap.width, backdropBitmap.height, filter = false)
                        if (tiny !== pixelated) tiny.recycle()
                        pixelatedBitmap = pixelated
                        mosaicShader = BitmapShader(pixelated, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    }
                    val path = Path()
                    val first = stroke.points.first()
                    path.moveTo(first.x * w, first.y * h)
                    for (i in 1 until stroke.points.size) {
                        val p = stroke.points[i]
                        path.lineTo(p.x * w, p.y * h)
                    }
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = strokePx * 2.1f
                        shader = mosaicShader
                    }
                    canvas.drawPath(path, paint)
                }
            }
        }
        } finally {
            pixelatedBitmap?.recycle()
        }
    }

    fun applyUnsharpMaskInPlace(bitmap: Bitmap, strength: Float) {
        val amount = (strength * 1.15f).coerceIn(0f, 1.4f)
        if (amount <= 0.02f) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return

        // Row-window processing: the kernel only needs rows y-1/y/y+1, so three
        // rolling row buffers (plus one output row) replace the two full-image
        // IntArray(w * h) copies and cap the extra heap at O(w) instead of O(w*h).
        // Border pixels stay untouched exactly as before (rows are copied into
        // the output row before interior pixels are overwritten).
        var prevRow = IntArray(w)
        var curRow = IntArray(w)
        var nextRow = IntArray(w)
        val outRow = IntArray(w)
        bitmap.getPixels(prevRow, 0, w, 0, 0, w, 1)
        bitmap.getPixels(curRow, 0, w, 0, 1, w, 1)

        for (y in 1 until h - 1) {
            bitmap.getPixels(nextRow, 0, w, 0, y + 1, w, 1)
            System.arraycopy(curRow, 0, outRow, 0, w)
            for (x in 1 until w - 1) {
                val c = curRow[x]
                val u = prevRow[x]
                val d = nextRow[x]
                val l = curRow[x - 1]
                val r = curRow[x + 1]

                val ca = c and 0xFF000000.toInt()
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((u ushr 16) and 0xFF) + ((d ushr 16) and 0xFF) + ((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF)) ushr 2
                val avgG = (((u ushr 8) and 0xFF) + ((d ushr 8) and 0xFF) + ((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF)) ushr 2
                val avgB = ((u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) ushr 2

                val nr = (cr + ((cr - avgR) * amount)).roundToInt().coerceIn(0, 255)
                val ng = (cg + ((cg - avgG) * amount)).roundToInt().coerceIn(0, 255)
                val nb = (cb + ((cb - avgB) * amount)).roundToInt().coerceIn(0, 255)
                outRow[x] = ca or (nr shl 16) or (ng shl 8) or nb
            }
            bitmap.setPixels(outRow, 0, w, 0, y, w, 1)
            val scratch = prevRow
            prevRow = curRow
            curRow = nextRow
            nextRow = scratch
        }
    }
}
