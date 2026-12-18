@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.editor

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.domain.usecase.CropHandle
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
import io.github.wg2038.qinggallery.domain.usecase.MarkupStroke
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import io.github.wg2038.qinggallery.domain.usecase.OpticalShader
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import io.github.wg2038.qinggallery.domain.usecase.NormalizedPoint
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun ImageEditorCanvas(
    stageBitmap: Bitmap?,
    originalBitmap: Bitmap?,
    isComparingOriginal: Boolean,
    colorMatrix4x5: FloatArray,
    opticalSpec: EditorFilterSpec?,
    activeTab: EditorTab,
    cropRect: NormalizedCropRect,
    markupTool: MarkupTool,
    markupColorArgb: Int,
    markupWidthFraction: Float,
    onCropDrag: (CropHandle, Float, Float) -> Unit,
    onStrokeCommitted: (List<NormalizedPoint>) -> Unit,
    modifier: Modifier = Modifier,
    onCanvasInteraction: () -> Unit = {},
    isCropApplied: Boolean = false,
    comparePillVisible: Boolean = false,
    onCompareChanged: (Boolean) -> Unit = {},
    strokes: List<MarkupStroke> = emptyList(),
) {
    val activeBitmap = if (isComparingOriginal) originalBitmap else stageBitmap
    if (activeBitmap == null) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    val colorFilter = if (isComparingOriginal) null else ColorFilter.colorMatrix(ColorMatrix(colorMatrix4x5))
    val activePoints = remember { mutableStateListOf<NormalizedPoint>() }
    DisposableEffect(activeTab, isComparingOriginal) {
        if (activeTab != EditorTab.MARKUP || isComparingOriginal) {
            activePoints.clear()
        }
        onDispose {
            activePoints.clear()
        }
    }
    val latestCropRect by rememberUpdatedState(cropRect)
    val latestOnCropDrag by rememberUpdatedState(onCropDrag)
    val latestOnCommit by rememberUpdatedState(onStrokeCommitted)
    val latestOnCanvasInteraction by rememberUpdatedState(onCanvasInteraction)
    val latestOnCompareChanged by rememberUpdatedState(onCompareChanged)
    // pointerInput only restarts on its keys, so the drag handler must read
    // the tool through an updated-state delegate instead of capturing it.
    val latestMarkupTool by rememberUpdatedState(markupTool)

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val maxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val bmpAspect = activeBitmap.width.toFloat() / activeBitmap.height.toFloat().coerceAtLeast(1f)
        val boxAspect = maxW / maxH
        val (fitW, fitH) = if (bmpAspect > boxAspect) {
            maxW to (maxW / bmpAspect)
        } else {
            (maxH * bmpAspect) to maxH
        }
        val fitWidthDp = with(density) { fitW.toDp() }
        val fitHeightDp = with(density) { fitH.toDp() }
        // AGSL optical pass (vignette before the colour matrix, then tone
        // rolloff and grain) when a master-optic spec is active; legacy
        // presets and adjustments keep the plain ColorMatrix path below.
        val opticalEffect = remember(
            colorMatrix4x5.contentHashCode(),
            opticalSpec,
            fitW,
            fitH,
            isComparingOriginal,
        ) {
            if (isComparingOriginal || opticalSpec == null) {
                null
            } else {
                OpticalShader.createPreviewRenderEffect(colorMatrix4x5, opticalSpec, fitW, fitH)
            }
        }

        Box(
            modifier = Modifier
                .size(fitWidthDp, fitHeightDp)
                .clipToBounds(),
        ) {
            val activeImageBitmap = remember(activeBitmap) { activeBitmap.asImageBitmap() }
            Image(
                bitmap = activeImageBitmap,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                // The AGSL shader already applies the colour matrix, so the
                // declarative ColorFilter is dropped while it is active.
                colorFilter = if (opticalEffect != null) null else colorFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (opticalEffect != null) {
                            Modifier.graphicsLayer {
                                renderEffect = opticalEffect.asComposeRenderEffect()
                            }
                        } else {
                            Modifier
                        },
                    ),
            )

            val showCommittedMarkup = !isComparingOriginal && (activeTab != EditorTab.CROP || isCropApplied)
            val overlayStrokes = remember(strokes) {
                strokes.filter { it.tool != MarkupTool.MOSAIC_BLUR }
            }
            if (showCommittedMarkup && overlayStrokes.isNotEmpty()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    overlayStrokes.forEach { stroke ->
                        if (stroke.points.isNotEmpty()) {
                            drawInProgressStroke(
                                points = stroke.points,
                                tool = stroke.tool,
                                colorArgb = stroke.colorArgb,
                                widthFraction = stroke.widthFraction,
                            )
                        }
                    }
                }
            }

            val cropInteractive = !isComparingOriginal && activeTab == EditorTab.CROP && !isCropApplied
            AnimatedVisibility(
                visible = cropInteractive,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                modifier = Modifier.fillMaxSize(),
            ) {
                var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
                val primaryColor = MaterialTheme.colorScheme.primary
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (cropInteractive) {
                                Modifier.pointerInput(fitW, fitH) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            latestOnCanvasInteraction()
                                            activeHandle = detectNearestCropHandle(
                                                point = start,
                                                width = fitW,
                                                height = fitH,
                                                rect = latestCropRect,
                                                thresholdPx = 28.dp.toPx(),
                                            )
                                        },
                                        onDragEnd = { activeHandle = null },
                                        onDragCancel = { activeHandle = null },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val handle = activeHandle ?: return@detectDragGestures
                                            latestOnCropDrag(
                                                handle,
                                                dragAmount.x / fitW,
                                                dragAmount.y / fitH,
                                            )
                                        },
                                    )
                                }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    drawCropOverlay(cropRect, primaryColor)
                }
            }

            if (!isComparingOriginal && activeTab == EditorTab.MARKUP) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(fitW, fitH) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    latestOnCanvasInteraction()
                                    activePoints.clear()
                                    activePoints.add(
                                        NormalizedPoint(
                                            x = (start.x / fitW).coerceIn(0f, 1f),
                                            y = (start.y / fitH).coerceIn(0f, 1f),
                                        ),
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pt = NormalizedPoint(
                                        x = (change.position.x / fitW).coerceIn(0f, 1f),
                                        y = (change.position.y / fitH).coerceIn(0f, 1f),
                                    )
                                    if (latestMarkupTool == MarkupTool.RECTANGLE || latestMarkupTool == MarkupTool.ARROW) {
                                        if (activePoints.size >= 2) {
                                            activePoints[activePoints.lastIndex] = pt
                                        } else {
                                            activePoints.add(pt)
                                        }
                                    } else {
                                        activePoints.add(pt)
                                    }
                                },
                                onDragEnd = {
                                    if (activePoints.size >= 2) {
                                        latestOnCommit(activePoints.toList())
                                    }
                                    activePoints.clear()
                                },
                                onDragCancel = { activePoints.clear() },
                            )
                        },
                ) {
                    if (activePoints.size >= 2) {
                        drawInProgressStroke(
                            points = activePoints,
                            tool = markupTool,
                            colorArgb = markupColorArgb,
                            widthFraction = markupWidthFraction,
                        )
                    }
                }
            }

        }

        // Anchored to the fixed outer viewport, not the aspect-fitted stage box: long-pressing to
        // compare swaps in the uncropped original, whose fitted size differs from the cropped
        // stage, and a button inside that box would jump away from the finger mid-gesture.
        if (comparePillVisible) {
            EditorCompareButton(
                onCompareChanged = onCompareChanged,
                isComparingOriginal = isComparingOriginal,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp),
            )
        }
    }
}

internal fun detectNearestCropHandle(
    point: Offset,
    width: Float,
    height: Float,
    rect: NormalizedCropRect,
    thresholdPx: Float,
): CropHandle? {
    val l = rect.left * width
    val t = rect.top * height
    val r = rect.right * width
    val b = rect.bottom * height
    val midX = (l + r) / 2f
    val midY = (t + b) / 2f
    val handles = listOf(
        CropHandle.TOP_LEFT to Offset(l, t),
        CropHandle.TOP_RIGHT to Offset(r, t),
        CropHandle.BOTTOM_LEFT to Offset(l, b),
        CropHandle.BOTTOM_RIGHT to Offset(r, b),
        CropHandle.TOP_EDGE to Offset(midX, t),
        CropHandle.BOTTOM_EDGE to Offset(midX, b),
        CropHandle.LEFT_EDGE to Offset(l, midY),
        CropHandle.RIGHT_EDGE to Offset(r, midY),
    )
    val nearest = handles.minByOrNull { (_, c) -> hypot(point.x - c.x, point.y - c.y) }
    if (nearest != null && hypot(point.x - nearest.second.x, point.y - nearest.second.y) <= thresholdPx) {
        return nearest.first
    }
    return if (point.x in l..r && point.y in t..b) CropHandle.MOVE else null
}

internal fun DrawScope.drawCropOverlay(rect: NormalizedCropRect, accentColor: Color) {
    val l = rect.left * size.width
    val t = rect.top * size.height
    val r = rect.right * size.width
    val b = rect.bottom * size.height
    val scrim = Color.Black.copy(alpha = 0.56f)

    drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, t))
    drawRect(scrim, topLeft = Offset(0f, b), size = Size(size.width, size.height - b))
    drawRect(scrim, topLeft = Offset(0f, t), size = Size(l, b - t))
    drawRect(scrim, topLeft = Offset(r, t), size = Size(size.width - r, b - t))

    val cw = r - l
    val ch = b - t
    val gridPaint = Color.White.copy(alpha = 0.35f)
    for (step in 1..2) {
        val x = l + cw * (step / 3f)
        val y = t + ch * (step / 3f)
        drawLine(gridPaint, Offset(x, t), Offset(x, b), strokeWidth = 1.dp.toPx())
        drawLine(gridPaint, Offset(l, y), Offset(r, y), strokeWidth = 1.dp.toPx())
    }
    drawRect(
        color = Color.White,
        topLeft = Offset(l, t),
        size = Size(cw, ch),
        style = Stroke(width = 2.dp.toPx()),
    )
    val handleLen = 20.dp.toPx()
    val strokeW = 4.dp.toPx()
    listOf(
        Offset(l, t) to (1f to 1f),
        Offset(r, t) to (-1f to 1f),
        Offset(l, b) to (1f to -1f),
        Offset(r, b) to (-1f to -1f),
    ).forEach { (pt, dir) ->
        drawLine(accentColor, pt, Offset(pt.x + handleLen * dir.first, pt.y), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(accentColor, pt, Offset(pt.x, pt.y + handleLen * dir.second), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
    // Edge-midpoint grab bars, matching the single-edge handles detectNearestCropHandle resolves.
    val edgeHalf = handleLen / 2f
    val midX = (l + r) / 2f
    val midY = (t + b) / 2f
    drawLine(accentColor, Offset(midX - edgeHalf, t), Offset(midX + edgeHalf, t), strokeWidth = strokeW, cap = StrokeCap.Round)
    drawLine(accentColor, Offset(midX - edgeHalf, b), Offset(midX + edgeHalf, b), strokeWidth = strokeW, cap = StrokeCap.Round)
    drawLine(accentColor, Offset(l, midY - edgeHalf), Offset(l, midY + edgeHalf), strokeWidth = strokeW, cap = StrokeCap.Round)
    drawLine(accentColor, Offset(r, midY - edgeHalf), Offset(r, midY + edgeHalf), strokeWidth = strokeW, cap = StrokeCap.Round)
}

private fun DrawScope.drawInProgressStroke(
    points: List<NormalizedPoint>,
    tool: MarkupTool,
    colorArgb: Int,
    widthFraction: Float,
) {
    if (points.isEmpty()) return
    val ref = min(size.width, size.height)
    val strokePx = (widthFraction * ref).coerceIn(4f, max(4f, ref * 0.14f))
    val baseColor = if (tool == MarkupTool.MOSAIC_BLUR) {
        Color.White.copy(alpha = 0.55f)
    } else {
        Color(colorArgb).let { if (tool == MarkupTool.HIGHLIGHTER) it.copy(alpha = 115f / 255f) else it }
    }

    when (tool) {
        MarkupTool.BRUSH, MarkupTool.HIGHLIGHTER, MarkupTool.MOSAIC_BLUR -> {
            val path = Path().apply {
                val first = points.first()
                moveTo(first.x * size.width, first.y * size.height)
                if (points.size == 1) {
                    lineTo(first.x * size.width + 0.01f, first.y * size.height)
                } else if (tool == MarkupTool.MOSAIC_BLUR) {
                    for (i in 1 until points.size) {
                        lineTo(points[i].x * size.width, points[i].y * size.height)
                    }
                } else {
                    for (i in 1 until points.size) {
                        val prev = points[i - 1]
                        val cur = points[i]
                        val midX = ((prev.x + cur.x) * 0.5f) * size.width
                        val midY = ((prev.y + cur.y) * 0.5f) * size.height
                        quadraticTo(prev.x * size.width, prev.y * size.height, midX, midY)
                    }
                    val last = points.last()
                    lineTo(last.x * size.width, last.y * size.height)
                }
            }
            val multiplier = when (tool) {
                MarkupTool.HIGHLIGHTER -> 1.8f
                MarkupTool.MOSAIC_BLUR -> 2.1f
                else -> 1f
            }
            drawPath(
                path = path,
                color = baseColor,
                style = Stroke(
                    width = strokePx * multiplier,
                    cap = if (tool == MarkupTool.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
        MarkupTool.RECTANGLE -> {
            if (points.size < 2) return
            val s = points.first()
            val e = points.last()
            val l = min(s.x, e.x) * size.width
            val t = min(s.y, e.y) * size.height
            val r = max(s.x, e.x) * size.width
            val b = max(s.y, e.y) * size.height
            drawRect(
                color = baseColor,
                topLeft = Offset(l, t),
                size = Size(r - l, b - t),
                style = Stroke(width = strokePx, join = StrokeJoin.Round),
            )
        }
        MarkupTool.ARROW -> {
            val s = points.first()
            val e = points.last()
            val p1 = Offset(s.x * size.width, s.y * size.height)
            val p2 = Offset(e.x * size.width, e.y * size.height)
            drawLine(baseColor, p1, p2, strokeWidth = strokePx, cap = StrokeCap.Round)
            val angle = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
            val headLen = max(24f, strokePx * 3.4f)
            val spread = PI / 6.0
            drawLine(
                baseColor,
                p2,
                Offset(p2.x - headLen * cos(angle - spread).toFloat(), p2.y - headLen * sin(angle - spread).toFloat()),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
            drawLine(
                baseColor,
                p2,
                Offset(p2.x - headLen * cos(angle + spread).toFloat(), p2.y - headLen * sin(angle + spread).toFloat()),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }
    }
}
