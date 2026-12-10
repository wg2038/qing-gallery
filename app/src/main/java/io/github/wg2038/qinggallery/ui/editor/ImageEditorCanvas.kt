package io.github.wg2038.qinggallery.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.usecase.CropHandle
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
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
    onCanvasInteraction: () -> Unit = {},
    comparePillVisible: Boolean = false,
    compareLabelRes: Int? = null,
    onCompareChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val activeBitmap = if (isComparingOriginal) originalBitmap else stageBitmap
    if (activeBitmap == null) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    val colorFilter = if (isComparingOriginal) null else ColorFilter.colorMatrix(ColorMatrix(colorMatrix4x5))
    val activePoints = remember { mutableStateListOf<NormalizedPoint>() }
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
                .size(fitWidthDp, fitHeightDp),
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

            if (!isComparingOriginal && activeTab == EditorTab.CROP) {
                var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
                val primaryColor = MaterialTheme.colorScheme.primary
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(fitW, fitH) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    latestOnCanvasInteraction()
                                    activeHandle = detectNearestCropHandle(
                                        point = start,
                                        width = fitW,
                                        height = fitH,
                                        rect = latestCropRect,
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
                        },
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

            // Anchored inside the fitted image bounds so the pill never
            // straddles the image edge on tall or narrow previews.
            if (comparePillVisible && compareLabelRes != null) {
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = Color.Black.copy(alpha = 0.56f),
                    contentColor = Color.White,
                    shadowElevation = 2.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    latestOnCompareChanged(true)
                                    tryAwaitRelease()
                                    latestOnCompareChanged(false)
                                },
                            )
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(QingIcons.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(compareLabelRes),
                            style = MaterialTheme.typography.labelMedium.emphasized(),
                        )
                    }
                }
            }
        }
    }
}

private fun detectNearestCropHandle(
    point: Offset,
    width: Float,
    height: Float,
    rect: NormalizedCropRect,
): CropHandle? {
    val l = rect.left * width
    val t = rect.top * height
    val r = rect.right * width
    val b = rect.bottom * height
    val threshold = 64f
    val corners = listOf(
        CropHandle.TOP_LEFT to Offset(l, t),
        CropHandle.TOP_RIGHT to Offset(r, t),
        CropHandle.BOTTOM_LEFT to Offset(l, b),
        CropHandle.BOTTOM_RIGHT to Offset(r, b),
    )
    val nearestCorner = corners.minByOrNull { (_, c) -> hypot(point.x - c.x, point.y - c.y) }
    if (nearestCorner != null && hypot(point.x - nearestCorner.second.x, point.y - nearestCorner.second.y) <= threshold) {
        return nearestCorner.first
    }
    return if (point.x in l..r && point.y in t..b) CropHandle.MOVE else null
}

private fun DrawScope.drawCropOverlay(rect: NormalizedCropRect, accentColor: Color) {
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
}

private fun DrawScope.drawInProgressStroke(
    points: List<NormalizedPoint>,
    tool: MarkupTool,
    colorArgb: Int,
    widthFraction: Float,
) {
    val ref = min(size.width, size.height)
    val strokePx = (widthFraction * ref).coerceIn(4f, ref * 0.14f)
    val baseColor = if (tool == MarkupTool.MOSAIC_BLUR) {
        Color.White.copy(alpha = 0.55f)
    } else {
        Color(colorArgb).let { if (tool == MarkupTool.HIGHLIGHTER) it.copy(alpha = 0.45f) else it }
    }

    when (tool) {
        MarkupTool.BRUSH, MarkupTool.HIGHLIGHTER, MarkupTool.MOSAIC_BLUR -> {
            val path = Path().apply {
                moveTo(points.first().x * size.width, points.first().y * size.height)
                for (i in 1 until points.size) {
                    lineTo(points[i].x * size.width, points[i].y * size.height)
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
            val s = points.first()
            val e = points.last()
            val l = min(s.x, e.x) * size.width
            val t = min(s.y, e.y) * size.height
            val r = max(s.x, e.x) * size.width
            val b = max(s.y, e.y) * size.height
            drawRect(baseColor, Offset(l, t), Size(r - l, b - t), style = Stroke(width = strokePx))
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
