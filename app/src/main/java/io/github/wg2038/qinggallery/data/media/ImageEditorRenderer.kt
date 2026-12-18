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
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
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
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Android Canvas / pixel pipeline rendering non-destructive edits, sharpening,
 * pixelated mosaic privacy strokes, and geometric crop transforms.
 */
object ImageEditorRenderer {

    internal fun copyToMutableArgb8888OrThrow(
        bitmap: Bitmap,
        recycleOld: Boolean,
        copyFn: (Bitmap) -> Bitmap? = { it.copy(Bitmap.Config.ARGB_8888, true) },
    ): Bitmap {
        val copy: Bitmap? = copyFn(bitmap)
        if (copy == null) {
            throw OutOfMemoryError("Failed to copy bitmap to mutable ARGB_8888")
        }
        if (recycleOld && copy !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return copy
    }

    fun buildTransformedStageBitmap(
        source: Bitmap,
        transform: EditorTransformState,
        applyCrop: Boolean,
        recycleSource: Boolean = false,
    ): Bitmap {
        val quarterTurns = ((transform.rotationQuarterTurns % 4) + 4) % 4
        var current = source
        var ownedTemp: Bitmap? = if (recycleSource) source else null

        try {
            if (quarterTurns != 0 || transform.flipHorizontal) {
                val matrix = Matrix().apply {
                    if (quarterTurns != 0) postRotate(quarterTurns * 90f)
                    if (transform.flipHorizontal) postScale(-1f, 1f)
                }
                val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                if (rotated !== current) {
                    if (ownedTemp != null && !ownedTemp.isRecycled) {
                        ownedTemp.recycle()
                    }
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
                if (ownedTemp != null && !ownedTemp.isRecycled) {
                    ownedTemp.recycle()
                }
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
                    if (ownedTemp != null && !ownedTemp.isRecycled) {
                        ownedTemp.recycle()
                    }
                    current = cropped
                    ownedTemp = cropped
                }
            }

            return if (current === source) {
                if (recycleSource && source.isMutable && source.config == Bitmap.Config.ARGB_8888) {
                    source
                } else {
                    copyToMutableArgb8888OrThrow(source, recycleOld = recycleSource)
                }
            } else if (!current.isMutable) {
                copyToMutableArgb8888OrThrow(current, recycleOld = ownedTemp != null)
            } else {
                current
            }
        } catch (t: Throwable) {
            if (ownedTemp != null && ownedTemp !== source && !ownedTemp.isRecycled) {
                ownedTemp.recycle()
            }
            throw t
        }
    }

    fun renderFullEditedBitmap(
        source: Bitmap,
        transform: EditorTransformState,
        adjustments: EditorAdjustments,
        preset: EditorFilterPreset,
        strokes: List<MarkupStroke>,
        filterIntensity: Float = 1f,
        recycleSource: Boolean = false,
    ): Bitmap {
        val stage = buildTransformedStageBitmap(
            source = source,
            transform = transform,
            applyCrop = true,
            recycleSource = recycleSource,
        )
        var out: Bitmap? = null
        try {
            val (mosaicStrokes, overlayStrokes) = strokes.partition { it.tool == MarkupTool.MOSAIC_BLUR }
            // Align with preview (rebuildStagePreview + ImageEditorCanvas): sharpening runs on the
            // transformed stage before mosaic and the colour/optical pass, mosaic strokes bake onto
            // the stage before the colour matrix, and non-mosaic markup strokes render unfiltered on
            // top after tone rolloff and grain.
            if (adjustments.sharpness > 0.02f) {
                applyUnsharpMaskInPlace(stage, adjustments.sharpness)
            }
            if (mosaicStrokes.isNotEmpty()) {
                drawMarkupStrokes(Canvas(stage), stage, mosaicStrokes)
            }
            // Optical shader order: vignette multiplies RGB before the colour
            // matrix, unsharp already ran before vignette so film grain isn't
            // artificially sharpened, and overlay strokes render last.
            val opticalSpec = ImageEditorMath.effectiveOpticalSpec(preset, filterIntensity)
            if (opticalSpec != null) {
                applyVignetteInPlace(stage, opticalSpec)
            }
            val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(adjustments, preset, filterIntensity)
            val result: Bitmap
            val canvas: Canvas
            if (ImageEditorMath.isIdentityColorMatrix4x5(matrix)) {
                result = stage
                canvas = Canvas(result)
            } else {
                val filtered = createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888)
                out = filtered
                canvas = Canvas(filtered)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix(matrix))
                }
                canvas.drawBitmap(stage, 0f, 0f, paint)
                if (stage !== filtered && !stage.isRecycled) {
                    stage.recycle()
                }
                result = filtered
            }
            if (opticalSpec != null) {
                applyToneRolloffAndGrainInPlace(result, opticalSpec)
            }
            if (overlayStrokes.isNotEmpty()) {
                drawMarkupStrokes(canvas, result, overlayStrokes)
            }
            return result
        } catch (t: Throwable) {
            if (!stage.isRecycled && (recycleSource || stage !== source)) {
                stage.recycle()
            }
            if (out != null && out !== stage && !out.isRecycled) {
                out.recycle()
            }
            throw t
        }
    }

    /**
     * cos^4-style vignette pass mirroring OpticalShader: coordinates are
     * aspect-normalized so the corner radius is 1.0, falloff is a smoothstep
     * from [EditorFilterSpec.vigMidpoint], and RGB is multiplied (never
     * blended toward grey) before the colour matrix runs.
     */
    fun applyVignetteInPlace(bitmap: Bitmap, spec: EditorFilterSpec) {
        if (spec.vigStrength <= 0.0005f) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 2 || h < 2) return
        val aspect = w.toFloat() / h.toFloat()
        val cornerLength = sqrt(aspect * aspect + 1f)
        val row = IntArray(w)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            val centeredY = ((y + 0.5f) / h) * 2f - 1f
            for (x in 0 until w) {
                val centeredX = (((x + 0.5f) / w) * 2f - 1f) * aspect
                val radius = sqrt(centeredX * centeredX + centeredY * centeredY) / cornerLength
                val falloff = ImageEditorMath.smoothstep(spec.vigMidpoint, 1f, radius)
                val factor = 1f - spec.vigStrength * falloff.pow(2.2f)
                val pixel = row[x]
                val alpha = pixel and 0xFF000000.toInt()
                val r = (((pixel ushr 16) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
                val g = (((pixel ushr 8) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
                val b = ((pixel and 0xFF) * factor).roundToInt().coerceIn(0, 255)
                row[x] = alpha or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    /**
     * CPU mirror of the shader tone/grain stage: highlight rolloff above
     * luma 0.65, shadow lift+tint below 0.30, then midtone-weighted grain
     * with pure-black protection. [grainSeed] varies the noise field between
     * frames (0 = the still-image field).
     */
    fun applyToneRolloffAndGrainInPlace(bitmap: Bitmap, spec: EditorFilterSpec, grainSeed: Int = 0) {
        val hasTone = abs(spec.hlRolloff) > 0.0005f ||
            abs(spec.shLift) > 0.0005f ||
            abs(spec.tintR) > 0.0005f || abs(spec.tintG) > 0.0005f || abs(spec.tintB) > 0.0005f
        if (!hasTone && spec.grainIntensity <= 0.0005f) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 1 || h < 1) return
        val row = IntArray(w)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            val blockY = (y / spec.grainSizePx.coerceAtLeast(0.001f)).toInt()
            for (x in 0 until w) {
                val pixel = row[x]
                val alpha = pixel and 0xFF000000.toInt()
                var r = ((pixel ushr 16) and 0xFF) / 255f
                var g = ((pixel ushr 8) and 0xFF) / 255f
                var b = (pixel and 0xFF) / 255f

                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                if (hasTone) {
                    val hlMask = ImageEditorMath.smoothstep(0.65f, 1f, luma)
                    val hlFactor = 1f + spec.hlRolloff * hlMask
                    r *= hlFactor
                    g *= hlFactor
                    b *= hlFactor
                    val shMask = 1f - ImageEditorMath.smoothstep(0f, 0.30f, luma)
                    r += (spec.shLift + spec.tintR) * shMask
                    g += (spec.shLift + spec.tintG) * shMask
                    b += (spec.shLift + spec.tintB) * shMask
                }

                if (spec.grainIntensity > 0.0005f) {
                    val grainLuma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    val blackMask = ImageEditorMath.smoothstep(0f, 0.03f, grainLuma)
                    val mid = (grainLuma - 0.48f) / 0.32f
                    val midWeight = exp(-mid * mid)
                    val effGrain = spec.grainIntensity * blackMask * midWeight
                    if (effGrain > 0.0005f) {
                        val blockX = (x / spec.grainSizePx.coerceAtLeast(0.001f)).toInt()
                        val base = grainNoise(blockX, blockY, channel = 0, seed = grainSeed)
                        val noiseR = base + (grainNoise(blockX, blockY, channel = 1, seed = grainSeed) - base) * spec.grainChroma
                        val noiseB = base + (grainNoise(blockX, blockY, channel = 2, seed = grainSeed) - base) * spec.grainChroma
                        r += (noiseR - 0.5f) * 2f * effGrain
                        g += (base - 0.5f) * 2f * effGrain
                        b += (noiseB - 0.5f) * 2f * effGrain
                    }
                }

                val outR = (r.coerceIn(0f, 1f) * 255f).roundToInt()
                val outG = (g.coerceIn(0f, 1f) * 255f).roundToInt()
                val outB = (b.coerceIn(0f, 1f) * 255f).roundToInt()
                row[x] = alpha or (outR shl 16) or (outG shl 8) or outB
            }
            bitmap.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    /** Deterministic integer hash noise in 0..1 for one grain block/channel. */
    fun grainNoise(blockX: Int, blockY: Int, channel: Int, seed: Int = 0): Float {
        var hash = (blockX * 374761393) xor (blockY * 668265263) xor
            (channel * 0x2545F491) xor (seed * 1274126177)
        hash = (hash xor (hash ushr 13)) * 1274126177
        hash = hash xor (hash ushr 16)
        return ((hash ushr 8) and 0xFFFFFF) / 16777216f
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
            val strokePx = (stroke.widthFraction * refSize).coerceIn(4f, max(4f, refSize * 0.14f))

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
                        pixelatedBitmap = tiny
                        // Sample the tiny bitmap directly and let the shader matrix
                        // stretch each texel to a mosaic block: materializing a
                        // full-resolution pixelated copy costs a second full-size
                        // allocation on large images for no visual gain.
                        mosaicShader = BitmapShader(tiny, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                            setLocalMatrix(
                                Matrix().apply {
                                    setScale(
                                        backdropBitmap.width.toFloat() / tinyW,
                                        backdropBitmap.height.toFloat() / tinyH,
                                    )
                                },
                            )
                        }
                    }
                    val path = Path()
                    val first = stroke.points.first()
                    path.moveTo(first.x * w, first.y * h)
                    for (i in 1 until stroke.points.size) {
                        val p = stroke.points[i]
                        path.lineTo(p.x * w, p.y * h)
                    }
                    // A lone tap has no segment to stroke; nudge the endpoint so
                    // the round cap paints a visible mosaic dot.
                    if (stroke.points.size == 1) {
                        path.lineTo(first.x * w + 0.01f, first.y * h)
                    }
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = strokePx * 2.1f
                        isFilterBitmap = false
                        shader = mosaicShader
                    }
                    canvas.drawPath(path, paint)
                }
            }
        }
        } finally {
            // scale() returns the backdrop itself when the tiny size equals the
            // full size (e.g. 8x8); never recycle the caller's output bitmap.
            if (pixelatedBitmap !== backdropBitmap) {
                pixelatedBitmap?.recycle()
            }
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
