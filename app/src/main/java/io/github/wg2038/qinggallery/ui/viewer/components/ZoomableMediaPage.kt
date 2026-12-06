package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.DragDismissMath
import io.github.wg2038.qinggallery.domain.usecase.ExifSwipeMath
import io.github.wg2038.qinggallery.domain.usecase.ViewerGestureMath
import io.github.wg2038.qinggallery.domain.usecase.ViewerTransform
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

/**
 * Conflict-free media page container combining:
 * - Double-tap focus zoom & reset
 * - Two-finger pinch zoom
 * - Zoomed pan with automatic boundary handoff to parent `HorizontalPager`
 * - Vertical drag-to-dismiss with real-time scale & corner interpolation
 * - Upward swipe gesture to open the EXIF Info Sheet
 * - Embedded Media3 ExoPlayer when inspecting videos
 */
@Composable
fun ZoomableMediaPage(
    media: MediaItem,
    isActivePage: Boolean,
    isMuted: Boolean,
    autoPlayVideo: Boolean,
    showChrome: Boolean,
    onToggleChrome: () -> Unit,
    onToggleMute: () -> Unit,
    onDragDismissProgress: (Float) -> Unit,
    onDismiss: () -> Unit,
    onOpenExifSheet: () -> Unit,
    modifier: Modifier = Modifier,
    sharedElementModifier: Modifier = Modifier,
    isMotionPhoto: Boolean = false,
    motionPreviewFile: File? = null,
    isMotionPlaying: Boolean = false,
    motionLoop: Boolean = false,
    onMotionLongPressStart: () -> Unit = {},
    onMotionLongPressEnd: () -> Unit = {},
    onMotionPlaybackFinished: () -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    var viewportW by remember { mutableIntStateOf(1) }
    var viewportH by remember { mutableIntStateOf(1) }
    var transform by remember(media.id) { mutableStateOf(ViewerTransform()) }
    var dismissOffset by remember(media.id) { mutableStateOf(Offset.Zero) }
    var isDraggingDismiss by remember(media.id) { mutableStateOf(false) }
    var isDraggingUpExif by remember(media.id) { mutableStateOf(false) }

    val animScale = remember(media.id) { Animatable(1f) }
    val animOffset = remember(media.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val animDismiss = remember(media.id) { Animatable(Offset.Zero, Offset.VectorConverter) }

    val dismissThresholdPx = with(density) { 150.dp.toPx() }
    val exifSwipeThresholdPx = with(density) { 64.dp.toPx() }
    val exifLiftMaxPx = with(density) { 24.dp.toPx() }

    val latestToggleChrome by rememberUpdatedState(onToggleChrome)
    val latestDismissProgress by rememberUpdatedState(onDragDismissProgress)
    val latestDismiss by rememberUpdatedState(onDismiss)
    val latestOpenExif by rememberUpdatedState(onOpenExifSheet)
    val latestMotionStart by rememberUpdatedState(onMotionLongPressStart)
    val latestMotionEnd by rememberUpdatedState(onMotionLongPressEnd)
    val latestMotionPhoto by rememberUpdatedState(isMotionPhoto)
    var motionHoldActive by remember(media.id) { mutableStateOf(false) }

    // Reset zoom smoothly if user swipes to another page
    LaunchedEffect(isActivePage) {
        if (!isActivePage && transform.isZoomed) {
            transform = ViewerTransform()
            animScale.snapTo(1f)
            animOffset.snapTo(Offset.Zero)
        }
    }

    val effectiveScale = if (animScale.isRunning) animScale.value else transform.scale
    val effectivePanOffset = if (animOffset.isRunning) {
        animOffset.value
    } else {
        Offset(transform.offsetX, transform.offsetY)
    }
    val currentDismissOffset = if (isDraggingDismiss || isDraggingUpExif) dismissOffset else animDismiss.value
    val dismissVisuals = DragDismissMath.visualsForOffset(currentDismissOffset.y, dismissThresholdPx)

    LaunchedEffect(dismissVisuals.progress) {
        latestDismissProgress(dismissVisuals.progress)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                viewportW = size.width.coerceAtLeast(1)
                viewportH = size.height.coerceAtLeast(1)
            }
            .pointerInput(media.id, media.mediaType) {
                detectTapGestures(
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            if (motionHoldActive) {
                                motionHoldActive = false
                                latestMotionEnd()
                            }
                        }
                    },
                    onLongPress = {
                        if (latestMotionPhoto && !transform.isZoomed && media.mediaType == MediaType.IMAGE) {
                            motionHoldActive = true
                            latestMotionStart()
                        }
                    },
                    onTap = { latestToggleChrome() },
                    onDoubleTap = { tapOffset ->
                        if (media.mediaType == MediaType.VIDEO) {
                            latestToggleChrome()
                            return@detectTapGestures
                        }
                        val target = ViewerGestureMath.onDoubleTap(
                            current = transform,
                            tapX = tapOffset.x,
                            tapY = tapOffset.y,
                            viewportWidth = viewportW.toFloat(),
                            viewportHeight = viewportH.toFloat(),
                        )
                        transform = target
                        coroutineScope.launch {
                            launch {
                                animScale.snapTo(effectiveScale)
                                animScale.animateTo(target.scale, QingMotionTokens.spatialExpressive())
                            }
                            launch {
                                animOffset.snapTo(effectivePanOffset)
                                animOffset.animateTo(
                                    Offset(target.offsetX, target.offsetY),
                                    QingMotionTokens.spatialExpressive(),
                                )
                            }
                        }
                    },
                )
            }
            .pointerInput(media.id, media.mediaType) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val velocityTracker = VelocityTracker()
                    val activeTouchSlop = viewConfiguration.touchSlop
                    var totalDx = 0f
                    var totalDy = 0f
                    var verticalGestureMode = 0 // 0=undecided, 1=dismiss-down, 2=exif-up
                    var exifTriggered = false

                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2 && media.mediaType == MediaType.IMAGE) {
                            if (isDraggingDismiss || isDraggingUpExif) {
                                isDraggingDismiss = false
                                isDraggingUpExif = false
                                dismissOffset = Offset.Zero
                                verticalGestureMode = -1
                            }
                            // Multi-touch pinch zoom
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (zoom != 1f || pan != Offset.Zero) {
                                val next = ViewerGestureMath.onPinchZoom(
                                    current = transform,
                                    zoomFactor = zoom,
                                    panDx = pan.x,
                                    panDy = pan.y,
                                    centroidX = centroid.x,
                                    centroidY = centroid.y,
                                    viewportWidth = viewportW.toFloat(),
                                    viewportHeight = viewportH.toFloat(),
                                )
                                transform = next
                                coroutineScope.launch {
                                    animScale.snapTo(next.scale)
                                    animOffset.snapTo(Offset(next.offsetX, next.offsetY))
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } else if (pressed.size == 1) {
                            val change = pressed.first()
                            val delta = change.positionChange()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)

                            if (transform.isZoomed && media.mediaType == MediaType.IMAGE) {
                                val panResult = ViewerGestureMath.onZoomedPan(
                                    current = transform,
                                    panDx = delta.x,
                                    panDy = delta.y,
                                    viewportWidth = viewportW.toFloat(),
                                    viewportHeight = viewportH.toFloat(),
                                )
                                transform = panResult.transform
                                coroutineScope.launch {
                                    animOffset.snapTo(
                                        Offset(panResult.transform.offsetX, panResult.transform.offsetY),
                                    )
                                }
                                if (panResult.consumedHorizontal || panResult.consumedVertical) {
                                    change.consume()
                                }
                            } else {
                                totalDx += delta.x
                                totalDy += delta.y

                                if (verticalGestureMode == 0 &&
                                    (abs(totalDy) > activeTouchSlop || abs(totalDx) > activeTouchSlop)
                                ) {
                                    verticalGestureMode = when {
                                        totalDy > activeTouchSlop && abs(totalDy) > abs(totalDx) * 1.15f -> 1
                                        totalDy < -activeTouchSlop && abs(totalDy) > abs(totalDx) * 1.15f -> 2
                                        else -> -1 // horizontal -> let HorizontalPager take over
                                    }
                                }

                                when (verticalGestureMode) {
                                    1 -> {
                                        isDraggingDismiss = true
                                        dismissOffset = Offset(
                                            x = dismissOffset.x + delta.x * 0.65f,
                                            y = (dismissOffset.y + delta.y).coerceAtLeast(0f),
                                        )
                                        change.consume()
                                    }

                                    2 -> {
                                        isDraggingUpExif = true
                                        dismissOffset = Offset(
                                            x = 0f,
                                            y = ExifSwipeMath.dampedLiftOffsetY(
                                                rawDragY = totalDy,
                                                maxLiftPx = exifLiftMaxPx,
                                            ),
                                        )
                                        change.consume()
                                        if (!exifTriggered && -totalDy > exifSwipeThresholdPx) {
                                            exifTriggered = true
                                            latestOpenExif()
                                        }
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (isDraggingDismiss) {
                        val velocityY = velocityTracker.calculateVelocity().y
                        val finalOffset = dismissOffset
                        isDraggingDismiss = false
                        if (DragDismissMath.shouldDismiss(finalOffset.y, velocityY, dismissThresholdPx)) {
                            latestDismiss()
                        } else {
                            dismissOffset = Offset.Zero
                            coroutineScope.launch {
                                animDismiss.snapTo(finalOffset)
                                animDismiss.animateTo(
                                    Offset.Zero,
                                    QingMotionTokens.spatialExpressive(),
                                )
                            }
                        }
                    } else if (isDraggingUpExif) {
                        val velocityY = velocityTracker.calculateVelocity().y
                        val finalOffset = dismissOffset
                        isDraggingUpExif = false
                        dismissOffset = Offset.Zero
                        if (!exifTriggered &&
                            ExifSwipeMath.shouldOpenExif(
                                dragOffsetY = totalDy,
                                velocityY = velocityY,
                                thresholdPx = exifSwipeThresholdPx,
                            )
                        ) {
                            exifTriggered = true
                            latestOpenExif()
                        }
                        coroutineScope.launch {
                            animDismiss.snapTo(finalOffset)
                            animDismiss.animateTo(
                                Offset.Zero,
                                QingMotionTokens.spatialExpressive(),
                            )
                        }
                    }
                }
            },
    ) {
        val pageModifier = Modifier
            .fillMaxSize()
            .then(sharedElementModifier)
            .graphicsLayer {
                val combinedScale = effectiveScale * dismissVisuals.contentScale
                scaleX = combinedScale
                scaleY = combinedScale
                translationX = effectivePanOffset.x + currentDismissOffset.x
                translationY = effectivePanOffset.y + currentDismissOffset.y
            }
            .clip(RoundedCornerShape(dismissVisuals.cornerRadiusDp.dp))

        if (media.mediaType == MediaType.VIDEO) {
            ViewerVideoPlayer(
                media = media,
                isActivePage = isActivePage,
                isMuted = isMuted,
                autoPlay = autoPlayVideo,
                showControls = showChrome,
                onToggleMute = onToggleMute,
                modifier = pageModifier,
            )
        } else {
            Box(modifier = pageModifier) {
                AsyncImage(
                    model = remember(media.id, media.dateModifiedSeconds, media.contentUri) {
                        ImageRequest.Builder(context)
                            .data(media.contentUri)
                            .placeholderMemoryCacheKey("ms_thumb_${media.id}_${media.dateModifiedSeconds}_360")
                            .crossfade(120)
                            .build()
                    },
                    contentDescription = media.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                if (isActivePage && !(isMotionPlaying && motionPreviewFile != null)) {
                    TiledRegionImageLayer(
                        media = media,
                        transform = transform,
                        viewportWidth = viewportW,
                        viewportHeight = viewportH,
                    )
                }
                if (isActivePage && isMotionPlaying && motionPreviewFile != null) {
                    MotionPhotoVideoOverlay(
                        videoFile = motionPreviewFile,
                        isMuted = isMuted,
                        loopWhilePlaying = motionLoop,
                        onPlaybackEnded = onMotionPlaybackFinished,
                    )
                }
            }
        }
    }
}
