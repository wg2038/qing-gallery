@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import android.app.WallpaperManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.qingPredictiveBackCard
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.component.rememberQingPredictiveBackState
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import io.github.wg2038.qinggallery.domain.usecase.ViewerGestureMath
import io.github.wg2038.qinggallery.domain.usecase.WallpaperCropMath
import io.github.wg2038.qinggallery.domain.usecase.WallpaperTransformState
import kotlin.math.abs

private val PreviewFrameShape = RoundedCornerShape(24.dp)

/**
 * Lightweight fullscreen M3E wallpaper framing overlay supporting screen-aspect preview,
 * pinch-zoom/drag composition, and direct target selection (Home / Lock / Both).
 */
@Composable
fun WallpaperPreviewOverlay(
    media: MediaItem,
    isApplying: Boolean,
    onApplyWallpaper: (flags: Int, crop: NormalizedCropRect) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isPreviewActive: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val (screenW, screenH) = remember(context, configuration) {
        WallpaperSetter.resolveDisplayPixelSize(context)
    }
    val screenAspect = screenW.toFloat() / screenH.toFloat()

    val backState = rememberQingPredictiveBackState(
        enabled = isPreviewActive && !isApplying,
        onBackCompleted = onDismiss,
    )
    BackHandler(enabled = isPreviewActive && isApplying) {}

    LaunchedEffect(isPreviewActive) {
        if (isPreviewActive) {
            backState.snapReset()
        } else if (backState.progress > 0f) {
            backState.animateToComplete()
        }
    }

    var imageW by remember(media.id) {
        mutableFloatStateOf(media.width.takeIf { it > 0 }?.toFloat() ?: screenW.toFloat())
    }
    var imageH by remember(media.id) {
        mutableFloatStateOf(media.height.takeIf { it > 0 }?.toFloat() ?: screenH.toFloat())
    }
    var frameSize by remember { mutableStateOf(IntSize.Zero) }
    var transform by remember(media.id) { mutableStateOf(WallpaperTransformState()) }

    LaunchedEffect(frameSize, screenAspect) {
        if (frameSize.width > 0 && frameSize.height > 0) {
            transform = WallpaperCropMath.applyGesture(
                current = transform,
                zoomFactor = 1f,
                panDx = 0f,
                panDy = 0f,
                imageWidth = imageW,
                imageHeight = imageH,
                frameWidth = frameSize.width.toFloat(),
                frameHeight = frameSize.height.toFloat(),
            )
        }
    }

    val frameW = frameSize.width.toFloat()
    val frameH = frameSize.height.toFloat()
    val currentCrop = remember(imageW, imageH, frameW, frameH, transform) {
        WallpaperCropMath.computeNormalizedCrop(
            imageWidth = imageW,
            imageHeight = imageH,
            frameWidth = frameW,
            frameHeight = frameH,
            transform = transform,
        )
    }

    val verticalSystemInsetsPx = with(WindowInsets.systemBars) {
        getTop(density).toFloat() + getBottom(density).toFloat()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backState.backdropAlpha(baseAlpha = 0.94f)))
            .pointerInput(Unit) {
                // Absorb background taps so viewer chrome doesn't toggle beneath overlay
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingPredictiveBackCard(
                    state = backState,
                    verticalSystemInsetsPx = verticalSystemInsetsPx,
                ),
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .qingSpringPress(
                        enabled = !isApplying,
                        pressedScale = 0.90f,
                        role = Role.Button,
                        onClick = onDismiss,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = QingShapeTokens.Pill,
                    color = Color.Black.copy(alpha = 0.36f),
                    contentColor = Color.White,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.Close,
                            contentDescription = stringResource(R.string.viewer_back),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.exif_set_wallpaper),
                style = MaterialTheme.typography.titleMedium.emphasized(),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (transform.scale > 1.01f || transform.offsetX != 0f || transform.offsetY != 0f) {
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = Color.Black.copy(alpha = 0.36f),
                    contentColor = Color.White,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(
                            enabled = !isApplying,
                            pressedScale = 0.94f,
                            role = Role.Button,
                            onClick = { transform = WallpaperTransformState() },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = QingIcons.Restart,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.wallpaper_reset_crop),
                            style = MaterialTheme.typography.labelMedium.emphasized(),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .aspectRatio(screenAspect, matchHeightConstraintsFirst = true)
                    .clip(PreviewFrameShape)
                    .border(1.5.dp, Color.White.copy(alpha = 0.22f), PreviewFrameShape)
                    .background(Color.Black)
                    .onSizeChanged { frameSize = it }
                    .pointerInput(media.id, imageW, imageH, frameW, frameH, isApplying) {
                        if (isApplying) return@pointerInput
                        val activeTouchSlop = viewConfiguration.touchSlop
                        val pinchTouchSlop = activeTouchSlop * 1.5f
                        val minPinchSpanPx = 48.dp.toPx()
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var gestureActive = false
                            var pinchActive = false
                            var accumulatedPan = Offset.Zero
                            var accumulatedSpanDelta = 0f
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                val pan = event.calculatePan()
                                if (pressed.size >= 2) {
                                    val previousSpan = event.calculateCentroidSize(useCurrent = false) * 2f
                                    val currentSpan = event.calculateCentroidSize(useCurrent = true) * 2f
                                    if (!pinchActive) {
                                        if (previousSpan > 0f && currentSpan > 0f) {
                                            val effectivePrev = maxOf(previousSpan, minPinchSpanPx)
                                            val effectiveCurr = maxOf(currentSpan, minPinchSpanPx)
                                            accumulatedSpanDelta += abs(effectiveCurr - effectivePrev)
                                        }
                                        accumulatedPan += pan
                                        if (accumulatedSpanDelta >= pinchTouchSlop ||
                                            accumulatedPan.getDistance() >= activeTouchSlop
                                        ) {
                                            pinchActive = true
                                            gestureActive = true
                                        }
                                    }
                                    if (pinchActive) {
                                        val zoom = ViewerGestureMath.computeSafePinchZoom(
                                            previousSpan = previousSpan,
                                            currentSpan = currentSpan,
                                            minSpanPx = minPinchSpanPx,
                                        )
                                        if (zoom != 1f || pan != Offset.Zero) {
                                            transform = WallpaperCropMath.applyGesture(
                                                current = transform,
                                                zoomFactor = zoom,
                                                panDx = pan.x,
                                                panDy = pan.y,
                                                imageWidth = imageW,
                                                imageHeight = imageH,
                                                frameWidth = frameW,
                                                frameHeight = frameH,
                                            )
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                } else {
                                    if (!gestureActive) {
                                        accumulatedPan += pan
                                        if (accumulatedPan.getDistance() >= activeTouchSlop) {
                                            gestureActive = true
                                        }
                                    }
                                    if (gestureActive && pan != Offset.Zero) {
                                        transform = WallpaperCropMath.applyGesture(
                                            current = transform,
                                            zoomFactor = 1f,
                                            panDx = pan.x,
                                            panDy = pan.y,
                                            imageWidth = imageW,
                                            imageHeight = imageH,
                                            frameWidth = frameW,
                                            frameHeight = frameH,
                                        )
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (frameSize.width > 0 && frameSize.height > 0) {
                        val baseScale = WallpaperCropMath.baseCoverScale(imageW, imageH, frameW, frameH)
                        val baseWidthDp = with(density) { (imageW * baseScale).coerceAtLeast(1f).toDp() }
                        val baseHeightDp = with(density) { (imageH * baseScale).coerceAtLeast(1f).toDp() }

                        AsyncImage(
                            model = remember(media.id, media.contentUri) {
                                ImageRequest.Builder(context)
                                    .data(media.contentUri)
                                    .size(2048, 2048)
                                    .precision(Precision.INEXACT)
                                    .build()
                            },
                            contentDescription = media.displayName,
                            contentScale = ContentScale.FillBounds,
                            onSuccess = { state ->
                                val intrinsic = state.painter.intrinsicSize
                                if (intrinsic.width > 0f && intrinsic.height > 0f) {
                                    imageW = intrinsic.width
                                    imageH = intrinsic.height
                                    transform = WallpaperCropMath.applyGesture(
                                        current = transform,
                                        zoomFactor = 1f,
                                        panDx = 0f,
                                        panDy = 0f,
                                        imageWidth = intrinsic.width,
                                        imageHeight = intrinsic.height,
                                        frameWidth = frameW,
                                        frameHeight = frameH,
                                    )
                                }
                            },
                            modifier = Modifier
                                .requiredSize(width = baseWidthDp, height = baseHeightDp)
                                .graphicsLayer {
                                    scaleX = transform.scale
                                    scaleY = transform.scale
                                    translationX = transform.offsetX
                                    translationY = transform.offsetY
                                },
                        )
                    }
                }

                // Subtle gesture-pill indicator mirroring system phone screen bottom cue
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .size(width = 44.dp, height = 4.dp)
                        .clip(QingShapeTokens.Pill)
                        .background(Color.White.copy(alpha = 0.45f)),
                )
            }
        }

        Surface(
            shape = QingShapeTokens.SheetTop,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(
                        if (isApplying) R.string.wallpaper_applying else R.string.wallpaper_preview_hint,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        enabled = !isApplying,
                        onClick = { onApplyWallpaper(WallpaperManager.FLAG_SYSTEM, currentCrop) },
                        shape = QingShapeTokens.Pill,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = QingIcons.Wallpaper,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.wallpaper_target_home),
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FilledTonalButton(
                        enabled = !isApplying,
                        onClick = { onApplyWallpaper(WallpaperManager.FLAG_LOCK, currentCrop) },
                        shape = QingShapeTokens.Pill,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = QingIcons.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.wallpaper_target_lock),
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Button(
                    enabled = !isApplying,
                    onClick = {
                        onApplyWallpaper(
                            WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
                            currentCrop,
                        )
                    },
                    shape = QingShapeTokens.Pill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    if (isApplying) {
                        QingMorphingIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = QingIcons.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.wallpaper_target_both),
                        style = MaterialTheme.typography.labelLarge.emphasized(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    }
}
