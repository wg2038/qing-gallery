@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.activity.BackEventCompat
import androidx.compose.material3.MotionScheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.media3.exoplayer.ExoPlayer
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.data.media.GRID_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.findCachedThumbnailKey
import io.github.wg2038.qinggallery.data.media.mediaThumbnailCacheKey
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.DragDismissMath
import io.github.wg2038.qinggallery.domain.usecase.ExifSwipeMath
import io.github.wg2038.qinggallery.domain.usecase.HeroBoundsMath
import io.github.wg2038.qinggallery.domain.usecase.HeroBoundsRect
import io.github.wg2038.qinggallery.ui.viewer.ViewerCornerRadii
import io.github.wg2038.qinggallery.domain.usecase.ViewerGestureMath
import io.github.wg2038.qinggallery.domain.usecase.ViewerTransform
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** Full-resolution decode ceiling used for the base viewer layer; tiled zoom takes over past it. */
private const val MAX_VIEWER_DECODE_PX = 2048

/** Floor used before the window reports its container size, so the first frame never decodes 1px. */
private const val MIN_VIEWER_DECODE_PX = 512

/** Vertical drag-to-dismiss / EXIF-swipe only wins when it dominates horizontal travel 2:1. */
private const val VERTICAL_DOMINANCE_RATIO = 2.0f

/** Minimum release speed for zoomed-image inertial panning. */
private const val FLING_MIN_VELOCITY_PX_PER_SEC = 120f

data class HeroDismissTrigger(
    val translationX: Float,
    val translationY: Float,
    val scale: Float,
    val cornerRadiusDp: Float,
    val dragProgress: Float,
    val velocityX: Float,
    val velocityY: Float,
    val mediaWidth: Float,
    val mediaHeight: Float,
)

@Stable
class ActivePageHeroSource {
    var mediaId: Long = -1L
    var translationX: Float = 0f
    var translationY: Float = 0f
    var scale: Float = 1f
    var cornerRadiusDp: Float = 0f
    var dragProgress: Float = 0f
    var mediaWidth: Float = 0f
    var mediaHeight: Float = 0f
}

@Stable
class HeroViewerTransitionState {
    var isClosing by mutableStateOf(false)
    var isFadingOutWithoutBounds by mutableStateOf(false)
    var enterReady by mutableStateOf(false)
    var isEnterAnimating by mutableStateOf(true)
    var hasSourceBounds by mutableStateOf(false)
    var localSourceRect by mutableStateOf<Rect?>(null)
    var localSourceCornerRadii by mutableStateOf(ViewerCornerRadii.Zero)

    val enterProgress = Animatable(0f)

    val predictiveBackProgress = Animatable(0f)
    var predictiveBackSwipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
    val predictiveBackVerticalDelta = Animatable(0f)

    var closingStartTx by mutableFloatStateOf(0f)
    var closingStartTy by mutableFloatStateOf(0f)
    var closingStartScale by mutableFloatStateOf(1f)
    var closingStartClip by mutableStateOf(Rect.Zero)
    var closingStartCornerDp by mutableFloatStateOf(0f)

    var closingTargetTx by mutableFloatStateOf(0f)
    var closingTargetTy by mutableFloatStateOf(0f)
    var closingTargetScale by mutableFloatStateOf(1f)
    var closingTargetClip by mutableStateOf(Rect.Zero)
    var closingTargetCornerRadii by mutableStateOf(ViewerCornerRadii.Zero)

    val closingProgress = Animatable(0f)
    val closingMomentum = Animatable(Offset.Zero, Offset.VectorConverter)
    val closingAlpha = Animatable(1f)
    val closingBackdropAlpha = Animatable(1f)
}

private data class ResolvedInteractivePose(
    val localScale: Float,
    val localTx: Float,
    val localTy: Float,
    val localCornerDp: Float,
    val dragProgress: Float,
    val finalScale: Float,
    val finalTx: Float,
    val finalTy: Float,
    val finalCornerDp: Float,
)

private fun computeInteractivePose(
    density: Density,
    viewportWidth: Float,
    viewportHeight: Float,
    verticalSystemInsetsPx: Float,
    effectiveScale: Float,
    effectivePanOffset: Offset,
    dismissOffset: Offset,
    dismissThresholdPx: Float,
    isActivePage: Boolean,
    heroTransition: HeroViewerTransitionState?,
): ResolvedInteractivePose {
    val dismissVisuals = DragDismissMath.visualsForOffset(dismissOffset.y, dismissThresholdPx)
    val localScale = effectiveScale * dismissVisuals.contentScale
    val localTx = effectivePanOffset.x + dismissOffset.x
    val localTy = effectivePanOffset.y + dismissOffset.y

    val pb = if (isActivePage) heroTransition?.predictiveBackProgress?.value ?: 0f else 0f
    val pbTransform = if (pb > 0f && heroTransition != null) {
        QingPredictiveBackDefaults.computeTransform(pb, heroTransition.predictiveBackSwipeEdge)
    } else {
        null
    }
    val marginPx = with(density) { QingPredictiveBackDefaults.CARD_MARGIN_DP.dp.toPx() }
    val pbTx = if (pbTransform != null) {
        pbTransform.shiftDirection * pbTransform.easedProgress *
            QingPredictiveBackDefaults.computeMaxShiftPx(viewportWidth, marginPx)
    } else {
        0f
    }
    val pbTy = if (pbTransform != null && heroTransition != null) {
        QingPredictiveBackDefaults.computeVerticalShiftPx(
            deltaY = heroTransition.predictiveBackVerticalDelta.value,
            containerHeightPx = viewportHeight,
            maxShiftY = QingPredictiveBackDefaults.computeMaxVerticalShiftPx(
                containerHeightPx = viewportHeight,
                verticalSystemInsetsPx = verticalSystemInsetsPx,
                marginPx = marginPx,
            ),
        )
    } else {
        0f
    }
    val pbScale = pbTransform?.scale ?: 1f
    val finalScale = localScale * pbScale
    val finalTx = localTx * pbScale + pbTx
    val finalTy = localTy * pbScale + pbTy
    val finalCornerDp = maxOf(
        dismissVisuals.cornerRadiusDp,
        pbTransform?.cornerRadiusDp ?: 0f,
    )
    return ResolvedInteractivePose(
        localScale = localScale,
        localTx = localTx,
        localTy = localTy,
        localCornerDp = dismissVisuals.cornerRadiusDp,
        dragProgress = dismissVisuals.progress,
        finalScale = finalScale,
        finalTx = finalTx,
        finalTy = finalTy,
        finalCornerDp = finalCornerDp,
    )
}

private data class HeroClipShape(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val topLeftRadiusPx: Float,
    val topRightRadiusPx: Float,
    val bottomRightRadiusPx: Float,
    val bottomLeftRadiusPx: Float,
) : Shape {
    constructor(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        cornerRadiusPx: Float,
    ) : this(
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        topLeftRadiusPx = cornerRadiusPx,
        topRightRadiusPx = cornerRadiusPx,
        bottomRightRadiusPx = cornerRadiusPx,
        bottomLeftRadiusPx = cornerRadiusPx,
    )

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Rounded(
        RoundRect(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            topLeftCornerRadius = CornerRadius(topLeftRadiusPx, topLeftRadiusPx),
            topRightCornerRadius = CornerRadius(topRightRadiusPx, topRightRadiusPx),
            bottomRightCornerRadius = CornerRadius(bottomRightRadiusPx, bottomRightRadiusPx),
            bottomLeftCornerRadius = CornerRadius(bottomLeftRadiusPx, bottomLeftRadiusPx),
        ),
    )
}

internal fun HeroBoundsRect.toComposeRect(): Rect = Rect(left, top, right, bottom)

internal fun Rect.toHeroRect(): HeroBoundsRect = HeroBoundsRect(left, top, right, bottom)

/**
 * Conflict-free media page container combining:
 * - Double-tap focus zoom & reset
 * - Two-finger pinch zoom
 * - Zoomed pan with automatic boundary handoff to parent `HorizontalPager`
 * - Vertical drag-to-dismiss with real-time scale, corner interpolation, and Hero Return handoff
 * - Upward swipe gesture to open the EXIF Info Sheet
 * - Embedded Media3 ExoPlayer when inspecting videos
 */
@OptIn(ExperimentalLayoutApi::class)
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
    isAutoPlayReady: Boolean = true,
    resumePositionMs: Long? = null,
    resumePlayWhenReady: Boolean? = null,
    onResumeStateConsumed: () -> Unit = {},
    isMotionPhoto: Boolean = false,
    motionPreviewFile: File? = null,
    isMotionPlaying: Boolean = false,
    motionLoop: Boolean = false,
    onMotionLongPressStart: () -> Unit = {},
    onMotionLongPressEnd: () -> Unit = {},
    onMotionPlaybackFinished: () -> Unit = {},
    heroTransition: HeroViewerTransitionState? = null,
    activePageHeroSource: ActivePageHeroSource? = null,
    onCommitHeroDismiss: ((HeroDismissTrigger) -> Unit)? = null,
    isClosing: Boolean = false,
    isVideoPlaybackActive: Boolean = isActivePage,
    isVideoPlayerPending: Boolean = false,
    sharedExoPlayer: ExoPlayer? = null,
    isPagerScrolling: () -> Boolean = { false },
    onDismissDragStateChanged: (Boolean) -> Unit = {},
    onZoomedStateChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val cachedThumb = remember(media.id, media.dateModifiedSeconds) {
        val memoryCache = SingletonImageLoader.get(context).memoryCache
        val matchedKey = findCachedThumbnailKey(
            memoryCache = memoryCache,
            mediaId = media.id,
            dateModifiedSeconds = media.dateModifiedSeconds,
            mediaType = media.mediaType,
        )
        if (matchedKey != null) {
            matchedKey to memoryCache?.get(MemoryCache.Key(matchedKey))?.image
        } else {
            mediaThumbnailCacheKey(
                mediaId = media.id,
                dateModifiedSeconds = media.dateModifiedSeconds,
                targetPx = GRID_THUMBNAIL_TARGET_PX,
                mediaType = media.mediaType,
            ) to null
        }
    }

    var viewportW by remember { mutableIntStateOf(1) }
    var viewportH by remember { mutableIntStateOf(1) }
    var resolvedMediaW by remember(media.id) {
        mutableFloatStateOf(
            cachedThumb.second?.width?.takeIf { it > 0 }?.toFloat()
                ?: media.width.takeIf { it > 0 }?.toFloat()
                ?: 0f,
        )
    }
    var resolvedMediaH by remember(media.id) {
        mutableFloatStateOf(
            cachedThumb.second?.height?.takeIf { it > 0 }?.toFloat()
                ?: media.height.takeIf { it > 0 }?.toFloat()
                ?: 0f,
        )
    }
    var transform by remember(media.id) { mutableStateOf(ViewerTransform()) }
    var isDismissCommitted by remember(media.id) { mutableStateOf(false) }

    // Live gesture values are plain snapshot state so pointer events update them directly
    // without allocating a coroutine per frame. Animated transitions still use coroutine jobs.
    var animScale by remember(media.id) { mutableFloatStateOf(1f) }
    var animOffset by remember(media.id) { mutableStateOf(Offset.Zero) }
    var animDismiss by remember(media.id) { mutableStateOf(Offset.Zero) }
    var zoomAnimJob by remember(media.id) { mutableStateOf<Job?>(null) }
    var dismissAnimJob by remember(media.id) { mutableStateOf<Job?>(null) }

    val dismissThresholdPx = with(density) { 150.dp.toPx() }
    val exifSwipeThresholdPx = with(density) { 64.dp.toPx() }
    val exifLiftMaxPx = with(density) { 24.dp.toPx() }

    val latestToggleChrome by rememberUpdatedState(onToggleChrome)
    val latestDismissProgress by rememberUpdatedState(onDragDismissProgress)
    val latestDismiss by rememberUpdatedState(onDismiss)
    val latestCommitHeroDismiss by rememberUpdatedState(onCommitHeroDismiss)
    val latestOpenExif by rememberUpdatedState(onOpenExifSheet)
    val latestMotionStart by rememberUpdatedState(onMotionLongPressStart)
    val latestMotionEnd by rememberUpdatedState(onMotionLongPressEnd)
    val latestMotionPhoto by rememberUpdatedState(isMotionPhoto)
    val latestIsPagerScrolling by rememberUpdatedState(isPagerScrolling)
    val latestDismissDragStateChanged by rememberUpdatedState(onDismissDragStateChanged)
    val latestOnZoomedStateChanged by rememberUpdatedState(onZoomedStateChanged)
    var motionHoldActive by remember(media.id) { mutableStateOf(false) }
    var multiTouchActive by remember(media.id) { mutableStateOf(false) }
    var suppressTapAfterHold by remember(media.id) { mutableStateOf(false) }

    val effectiveClosing = isClosing || heroTransition?.isClosing == true || isDismissCommitted

    // Window-bounded base decode: fast page turns no longer decode full-sensor originals.
    // Anything sharper is delivered by TiledRegionImageLayer once the user actually zooms.
    // `LocalWindowInfo` reports pixel container size and skips the unrelated configuration
    // changes (font scale, theme, ...) that would otherwise invalidate this composition.
    val windowSize = LocalWindowInfo.current.containerSize
    val baseDecodePx = remember(windowSize) {
        val edge = maxOf(windowSize.width, windowSize.height)
        val requested = if (edge > 0) edge else MIN_VIEWER_DECODE_PX
        requested.coerceIn(MIN_VIEWER_DECODE_PX, MAX_VIEWER_DECODE_PX)
    }

    val verticalSystemInsetsPx = with(WindowInsets.systemBarsIgnoringVisibility) {
        getTop(density).toFloat() + getBottom(density).toFloat()
    }

    // One pose computation per frame shared by the clip and transform layers: the derived state
    // caches its result, so both graphicsLayer blocks read it instead of recomputing twice.
    val interactivePoseState = remember(isActivePage, heroTransition, density, dismissThresholdPx, verticalSystemInsetsPx) {
        derivedStateOf {
            computeInteractivePose(
                density = density,
                viewportWidth = viewportW.toFloat(),
                viewportHeight = viewportH.toFloat(),
                verticalSystemInsetsPx = verticalSystemInsetsPx,
                effectiveScale = animScale,
                effectivePanOffset = animOffset,
                dismissOffset = animDismiss,
                dismissThresholdPx = dismissThresholdPx,
                isActivePage = isActivePage,
                heroTransition = heroTransition,
            )
        }
    }

    val reportDismissProgress: (Float) -> Unit = { offsetY ->
        val progress = DragDismissMath.visualsForOffset(offsetY, dismissThresholdPx).progress
        latestDismissProgress(progress)
    }

    fun snapDismissTo(offset: Offset) {
        dismissAnimJob?.cancel()
        dismissAnimJob = null
        animDismiss = offset
        reportDismissProgress(offset.y)
    }

    fun springBackDismiss(startOffset: Offset) {
        if (animDismiss == Offset.Zero && startOffset == Offset.Zero) {
            reportDismissProgress(0f)
            return
        }
        dismissAnimJob?.cancel()
        if (animDismiss != startOffset) {
            animDismiss = startOffset
        }
        // Non-overshooting spring: the image behind the EXIF drawer must settle once instead of
        // bouncing back and forth while the sheet is open.
        dismissAnimJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            Animatable(startOffset, Offset.VectorConverter).animateTo(
                targetValue = Offset.Zero,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) {
                animDismiss = value
                reportDismissProgress(value.y)
            }
            animDismiss = Offset.Zero
            reportDismissProgress(0f)
        }
    }

    fun startZoomedFling(velocity: Velocity) {
        val current = transform
        if (!current.isZoomed || animScale <= ViewerGestureMath.ZOOMED_THRESHOLD) return
        zoomAnimJob?.cancel()
        val scale = current.scale
        val state = AnimationState(
            typeConverter = Offset.VectorConverter,
            initialValue = Offset(current.offsetX, current.offsetY),
            initialVelocity = Offset(velocity.x, velocity.y),
        )
        zoomAnimJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            state.animateDecay(
                animationSpec = exponentialDecay<Offset>(
                    frictionMultiplier = 1f,
                    absVelocityThreshold = 1f,
                ),
            ) {
                val clamped = ViewerGestureMath.clamp(
                    scale = scale,
                    offsetX = value.x,
                    offsetY = value.y,
                    viewportWidth = viewportW.toFloat(),
                    viewportHeight = viewportH.toFloat(),
                    mediaWidth = resolvedMediaW,
                    mediaHeight = resolvedMediaH,
                )
                transform = clamped
                animOffset = Offset(clamped.offsetX, clamped.offsetY)
                // Only stop once decay is pinned on both axes. Cancelling when a single axis
                // reaches its edge killed the remaining glide on the still-free axis (common for
                // photos whose fitted height already matches the viewport, where maxY is 0).
                if (abs(clamped.offsetX - value.x) > 0.01f &&
                    abs(clamped.offsetY - value.y) > 0.01f
                ) {
                    cancelAnimation()
                }
            }
        }
    }

    fun finishEarlyEnterIfNeeded() {
        if (heroTransition != null && heroTransition.isEnterAnimating && !heroTransition.isClosing) {
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                heroTransition.enterProgress.snapTo(1f)
            }
            heroTransition.isEnterAnimating = false
        }
    }

    fun commitHeroDismiss(finalOffset: Offset, velocity: androidx.compose.ui.unit.Velocity) {
        isDismissCommitted = true
        zoomAnimJob?.cancel()
        zoomAnimJob = null
        dismissAnimJob?.cancel()
        dismissAnimJob = null
        val visuals = DragDismissMath.visualsForOffset(finalOffset.y, dismissThresholdPx)
        val currentScale = animScale * visuals.contentScale
        val currentPan = animOffset
        val commitHandler = latestCommitHeroDismiss
        if (commitHandler != null) {
            commitHandler(
                HeroDismissTrigger(
                    translationX = currentPan.x + finalOffset.x,
                    translationY = currentPan.y + finalOffset.y,
                    scale = currentScale,
                    cornerRadiusDp = visuals.cornerRadiusDp,
                    dragProgress = visuals.progress,
                    velocityX = velocity.x,
                    velocityY = velocity.y,
                    mediaWidth = resolvedMediaW,
                    mediaHeight = resolvedMediaH,
                ),
            )
        } else {
            latestDismiss()
        }
    }

    LaunchedEffect(effectiveClosing) {
        if (effectiveClosing && motionHoldActive) {
            motionHoldActive = false
            latestMotionEnd()
        }
        if (effectiveClosing) {
            zoomAnimJob?.cancel()
            zoomAnimJob = null
            dismissAnimJob?.cancel()
            dismissAnimJob = null
        }
    }

    // Lock the parent pager as soon as the active page owns a multi-touch or carries any visual
    // zoom/pan. Relying on child event consumption alone left a window where a pinch that started
    // with one finger, or a sub-threshold/resetting scale, could still nudge the pager and expose
    // the neighbouring page underneath the zoomed content.
    LaunchedEffect(isActivePage, media.id) {
        if (!isActivePage) {
            latestOnZoomedStateChanged(false)
            return@LaunchedEffect
        }
        snapshotFlow {
            multiTouchActive ||
                transform.isZoomed ||
                animScale > 1.001f ||
                animOffset != Offset.Zero
        }
            .distinctUntilChanged()
            .collect { latestOnZoomedStateChanged(it) }
    }

    // Reset zoom and uncommitted vertical displacement if user swipes to another page
    LaunchedEffect(isActivePage) {
        if (!isActivePage && !effectiveClosing) {
            zoomAnimJob?.cancel()
            zoomAnimJob = null
            if (transform.isZoomed || animScale > 1.001f || animOffset != Offset.Zero) {
                transform = ViewerTransform()
                animScale = 1f
                animOffset = Offset.Zero
            }
            if (animDismiss != Offset.Zero) {
                dismissAnimJob?.cancel()
                val startOffset = animDismiss
                dismissAnimJob = coroutineScope.launch {
                    Animatable(startOffset, Offset.VectorConverter).animateTo(
                        targetValue = Offset.Zero,
                        animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                    ) {
                        animDismiss = value
                    }
                    animDismiss = Offset.Zero
                }
            }
        }
    }

    val doubleTapScaleSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }
    val doubleTapOffsetSpec = remember {
        spring<Offset>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    val gestureModifier = if (!effectiveClosing) {
        Modifier
            // Keys stay limited to identity: re-keying a live pointerInput (for example when the
            // motion photo state resolves) cancels the gesture the user already started, which is
            // what made a swipe occasionally do nothing. The motion-photo gate lives in the lambda.
            .pointerInput(media.id, media.mediaType) {
                detectTapGestures(
                    onPress = {
                        var released = false
                        try {
                            released = tryAwaitRelease()
                        } finally {
                            if (motionHoldActive) {
                                motionHoldActive = false
                                latestMotionEnd()
                            }
                            // If the hold turned into a drag or was cancelled, detectTapGestures
                            // will not invoke onTap; clear the suppression flag now so the next
                            // single tap is not swallowed.
                            if (!released) {
                                suppressTapAfterHold = false
                            }
                        }
                    },
                    // Long press is intentionally not handled here: detectTapGestures consumes every
                    // remaining change once it fires, which cancels a pager drag that started late.
                    // It is timed from the drag detector below instead, so a swipe always survives.
                    onTap = {
                        if (suppressTapAfterHold) {
                            suppressTapAfterHold = false
                        } else {
                            latestToggleChrome()
                        }
                    },
                    onDoubleTap = { tapOffset ->
                        finishEarlyEnterIfNeeded()
                        zoomAnimJob?.cancel()
                        val liveScale = animScale
                        val liveOffset = animOffset
                        val target = ViewerGestureMath.onDoubleTap(
                            current = ViewerTransform(
                                scale = liveScale,
                                offsetX = liveOffset.x,
                                offsetY = liveOffset.y,
                            ),
                            tapX = tapOffset.x,
                            tapY = tapOffset.y,
                            viewportWidth = viewportW.toFloat(),
                            viewportHeight = viewportH.toFloat(),
                            mediaWidth = resolvedMediaW,
                            mediaHeight = resolvedMediaH,
                        )
                        transform = target
                        val scaleAnimation = Animatable(animScale)
                        val offsetAnimation = Animatable(animOffset, Offset.VectorConverter)
                        val targetOffset = Offset(target.offsetX, target.offsetY)
                        zoomAnimJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            coroutineScope {
                                launch {
                                    scaleAnimation.animateTo(target.scale, doubleTapScaleSpec) {
                                        animScale = value
                                    }
                                }
                                launch {
                                    offsetAnimation.animateTo(targetOffset, doubleTapOffsetSpec) {
                                        animOffset = value
                                    }
                                }
                            }
                        }
                    },
                )
            }
            .pointerInput(media.id, media.mediaType) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)

                    if (dismissAnimJob?.isActive == true) {
                        dismissAnimJob?.cancel()
                        dismissAnimJob = null
                    }
                    if (zoomAnimJob?.isActive == true) {
                        zoomAnimJob?.cancel()
                        zoomAnimJob = null
                        transform = ViewerTransform(
                            scale = animScale,
                            offsetX = animOffset.x,
                            offsetY = animOffset.y,
                        )
                    }

                    // Motion photo hold-to-play, timed here so it never competes for the pointer
                    // stream: the timer is dropped the moment the finger becomes a drag.
                    val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                    var motionHoldJob: Job? = if (latestMotionPhoto &&
                        media.mediaType == MediaType.IMAGE
                    ) {
                        coroutineScope.launch {
                            delay(longPressTimeout)
                            if (!motionHoldActive &&
                                animScale <= ViewerGestureMath.ZOOMED_THRESHOLD &&
                                !transform.isZoomed
                            ) {
                                finishEarlyEnterIfNeeded()
                                suppressTapAfterHold = true
                                motionHoldActive = true
                                latestMotionStart()
                            }
                        }
                    } else {
                        null
                    }

                    val velocityTracker = VelocityTracker().apply {
                        addPosition(firstDown.uptimeMillis, firstDown.position)
                    }
                    val activeTouchSlop = viewConfiguration.touchSlop
                    val pinchTouchSlop = activeTouchSlop * 1.5f
                    val minPinchSpanPx = 48.dp.toPx()
                    var totalDx = 0f
                    var totalDy = 0f
                    var verticalGestureMode = 0 // 0=undecided, 1=dismiss-down, 2=exif-up, -1=horizontal/pinch
                    var exifTriggered = false
                    var trackedDismissOffset = animDismiss
                    val dismissStartOffset = Offset(animDismiss.x, animDismiss.y.coerceAtLeast(0f))
                    var dismissDragActive = false
                    var zoomedPanActive = false
                    var hadMultiTouch = false
                    var pinchPastTouchSlop = false
                    var accumulatedPinchSpanDelta = 0f
                    var accumulatedPinchPan = Offset.Zero
                    var lastSinglePointerId: PointerId? = firstDown.id
                    fun updateDismissDragState(active: Boolean) {
                        if (dismissDragActive != active) {
                            dismissDragActive = active
                            latestDismissDragStateChanged(active)
                        }
                    }

                    try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        val enterBlocking = heroTransition != null &&
                            heroTransition.isEnterAnimating &&
                            heroTransition.enterProgress.value < 0.85f

                        if (pressed.size >= 2 && !enterBlocking) {
                            multiTouchActive = true
                            if (!hadMultiTouch) {
                                hadMultiTouch = true
                                lastSinglePointerId = null
                                velocityTracker.resetTracking()
                            }
                            motionHoldJob?.cancel()
                            motionHoldJob = null
                            zoomedPanActive = false
                            finishEarlyEnterIfNeeded()
                            if (zoomAnimJob?.isActive == true) {
                                zoomAnimJob?.cancel()
                                zoomAnimJob = null
                                transform = ViewerTransform(
                                    scale = animScale,
                                    offsetX = animOffset.x,
                                    offsetY = animOffset.y,
                                )
                            }
                            if (verticalGestureMode == 1) {
                                updateDismissDragState(false)
                            }
                            if (verticalGestureMode == 1 || verticalGestureMode == 2) {
                                springBackDismiss(trackedDismissOffset)
                            }
                            verticalGestureMode = -1
                            trackedDismissOffset = Offset.Zero
                            // Always consume every pointer change in multi-touch so the first
                            // pinch frame never leaks to detectTapGestures as a stray tap.
                            event.changes.forEach { it.consume() }

                            val previousSpan = event.calculateCentroidSize(useCurrent = false) * 2f
                            val currentSpan = event.calculateCentroidSize(useCurrent = true) * 2f
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (!pinchPastTouchSlop) {
                                if (previousSpan > 0f && currentSpan > 0f) {
                                    val effectivePrev = maxOf(previousSpan, minPinchSpanPx)
                                    val effectiveCurr = maxOf(currentSpan, minPinchSpanPx)
                                    accumulatedPinchSpanDelta += abs(effectiveCurr - effectivePrev)
                                }
                                accumulatedPinchPan += pan
                                if (accumulatedPinchSpanDelta >= pinchTouchSlop ||
                                    accumulatedPinchPan.getDistance() >= pinchTouchSlop
                                ) {
                                    pinchPastTouchSlop = true
                                }
                            }
                            if (pinchPastTouchSlop &&
                                centroid.isSpecified &&
                                centroid.x.isFinite() &&
                                centroid.y.isFinite()
                            ) {
                                val zoom = ViewerGestureMath.computeSafePinchZoom(
                                    previousSpan = previousSpan,
                                    currentSpan = currentSpan,
                                    minSpanPx = minPinchSpanPx,
                                )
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
                                        mediaWidth = resolvedMediaW,
                                        mediaHeight = resolvedMediaH,
                                    )
                                    transform = next
                                    animScale = next.scale
                                    animOffset = Offset(next.offsetX, next.offsetY)
                                }
                            }
                        } else if (pressed.size == 1 && hadMultiTouch) {
                            // Consume the lingering single finger after a pinch until all fingers
                            // lift so uneven finger release never pans or triggers a stray fling.
                            event.changes.forEach { it.consume() }
                        } else if (pressed.size == 1) {
                            val change = pressed.first()
                            if (lastSinglePointerId != change.id) {
                                lastSinglePointerId = change.id
                                velocityTracker.resetTracking()
                            }
                            val delta = change.positionChange()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)

                            val isCurrentlyZoomed = transform.isZoomed ||
                                (zoomAnimJob?.isActive == true && animScale > ViewerGestureMath.ZOOMED_THRESHOLD)
                            if (isCurrentlyZoomed) {
                                if (zoomAnimJob?.isActive == true) {
                                    zoomAnimJob?.cancel()
                                    zoomAnimJob = null
                                    transform = ViewerTransform(
                                        scale = animScale,
                                        offsetX = animOffset.x,
                                        offsetY = animOffset.y,
                                    )
                                }
                                val panResult = ViewerGestureMath.onZoomedPan(
                                    current = transform,
                                    panDx = delta.x,
                                    panDy = delta.y,
                                    viewportWidth = viewportW.toFloat(),
                                    viewportHeight = viewportH.toFloat(),
                                    mediaWidth = resolvedMediaW,
                                    mediaHeight = resolvedMediaH,
                                )
                                transform = panResult.transform
                                animOffset = Offset(
                                    panResult.transform.offsetX,
                                    panResult.transform.offsetY,
                                )
                                if (panResult.consumedHorizontal || panResult.consumedVertical) {
                                    zoomedPanActive = true
                                    change.consume()
                                }
                            } else {
                                if (verticalGestureMode == 0 &&
                                    (change.isConsumed || latestIsPagerScrolling())
                                ) {
                                    verticalGestureMode = -1
                                }
                                totalDx += delta.x
                                totalDy += delta.y
                                val pendingHold = motionHoldJob
                                if (pendingHold != null &&
                                    (abs(totalDx) > activeTouchSlop || abs(totalDy) > activeTouchSlop)
                                ) {
                                    pendingHold.cancel()
                                    motionHoldJob = null
                                }

                                var enteredModeThisEvent = false
                                if (verticalGestureMode == 0 &&
                                    !enterBlocking &&
                                    (abs(totalDy) > activeTouchSlop * 1.5f || abs(totalDx) > activeTouchSlop)
                                ) {
                                    verticalGestureMode = when {
                                        // Horizontal travel is already dominant: hand off to HorizontalPager.
                                        abs(totalDx) >= abs(totalDy) -> -1
                                        totalDy > activeTouchSlop * 1.5f &&
                                            abs(totalDy) > abs(totalDx) * VERTICAL_DOMINANCE_RATIO -> 1
                                        totalDy < -activeTouchSlop * 1.5f &&
                                            abs(totalDy) > abs(totalDx) * VERTICAL_DOMINANCE_RATIO -> 2
                                        abs(totalDx) > activeTouchSlop -> -1 // horizontal -> let HorizontalPager take over
                                        else -> 0
                                    }
                                    enteredModeThisEvent = verticalGestureMode == 1 || verticalGestureMode == 2
                                    if (enteredModeThisEvent) {
                                        finishEarlyEnterIfNeeded()
                                    }
                                    if (verticalGestureMode == 1) {
                                        updateDismissDragState(true)
                                    }
                                }

                                // Once horizontal travel overtakes a started vertical gesture, release
                                // the pointer stream back to the pager instead of stealing the swipe.
                                if ((verticalGestureMode == 1 || verticalGestureMode == 2) &&
                                    abs(totalDx) > abs(totalDy)
                                ) {
                                    if (verticalGestureMode == 1) {
                                        updateDismissDragState(false)
                                    }
                                    verticalGestureMode = -1
                                    if (trackedDismissOffset != Offset.Zero) {
                                        springBackDismiss(trackedDismissOffset)
                                        trackedDismissOffset = Offset.Zero
                                    }
                                }

                                when (verticalGestureMode) {
                                    1 -> {
                                        // Use the same accumulated drag that the EXIF up-swipe uses
                                        // instead of restarting from the activation frame: subtracting
                                        // only the touch-slop threshold keeps the image following the
                                        // finger continuously with no initial sticky lag.
                                        val activationSlop = activeTouchSlop * 1.5f
                                        val dragBeyondSlop = (totalDy - activationSlop).coerceAtLeast(0f)
                                        val nextOffset = Offset(
                                            x = dismissStartOffset.x + totalDx * 0.65f,
                                            y = dismissStartOffset.y + dragBeyondSlop,
                                        )
                                        trackedDismissOffset = nextOffset
                                        snapDismissTo(nextOffset)
                                        change.consume()
                                    }

                                    2 -> {
                                        val nextOffset = Offset(
                                            x = 0f,
                                            y = ExifSwipeMath.dampedLiftOffsetY(
                                                rawDragY = totalDy,
                                                maxLiftPx = exifLiftMaxPx,
                                            ),
                                        )
                                        trackedDismissOffset = nextOffset
                                        snapDismissTo(nextOffset)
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

                    motionHoldJob?.cancel()
                    motionHoldJob = null

                    if (hadMultiTouch &&
                        animScale in 1.001f..ViewerGestureMath.PINCH_SNAP_RESET_MAX_SCALE
                    ) {
                        zoomAnimJob?.cancel()
                        transform = ViewerTransform()
                        val scaleAnimation = Animatable(animScale)
                        val offsetAnimation = Animatable(animOffset, Offset.VectorConverter)
                        zoomAnimJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            coroutineScope {
                                launch {
                                    scaleAnimation.animateTo(1f, doubleTapScaleSpec) {
                                        animScale = value
                                    }
                                }
                                launch {
                                    offsetAnimation.animateTo(Offset.Zero, doubleTapOffsetSpec) {
                                        animOffset = value
                                    }
                                }
                            }
                            animScale = 1f
                            animOffset = Offset.Zero
                        }
                    } else if (!hadMultiTouch && zoomedPanActive && !latestIsPagerScrolling()) {
                        val velocity = velocityTracker.calculateVelocity()
                        if (abs(velocity.x) >= FLING_MIN_VELOCITY_PX_PER_SEC ||
                            abs(velocity.y) >= FLING_MIN_VELOCITY_PX_PER_SEC
                        ) {
                            startZoomedFling(velocity)
                        }
                    }

                    when (verticalGestureMode) {
                        1 -> {
                            val velocity = velocityTracker.calculateVelocity()
                            val finalOffset = trackedDismissOffset
                            if (DragDismissMath.shouldDismiss(finalOffset.y, velocity.y, dismissThresholdPx)) {
                                commitHeroDismiss(finalOffset, velocity)
                            } else {
                                updateDismissDragState(false)
                                springBackDismiss(finalOffset)
                            }
                        }

                        2 -> {
                            val velocityY = velocityTracker.calculateVelocity().y
                            val finalOffset = trackedDismissOffset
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
                            springBackDismiss(finalOffset)
                        }

                        else -> {
                            updateDismissDragState(false)
                            if (!isDismissCommitted && animDismiss != Offset.Zero) {
                                springBackDismiss(animDismiss)
                            }
                        }
                    }
                    } finally {
                        multiTouchActive = false
                        motionHoldJob?.cancel()
                        motionHoldJob = null
                        if (dismissDragActive && !isDismissCommitted) {
                            dismissDragActive = false
                            latestDismissDragStateChanged(false)
                        }
                    }
                }
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                viewportW = size.width.coerceAtLeast(1)
                viewportH = size.height.coerceAtLeast(1)
            }
            .then(gestureModifier),
    ) {
        val outerClipModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val heroClosing = heroTransition?.isClosing == true && isActivePage
                val heroEntering = heroTransition != null &&
                    (heroTransition.isEnterAnimating || !heroTransition.enterReady) &&
                    isActivePage &&
                    !heroClosing

                when {
                    heroClosing -> {
                        val p = heroTransition.closingProgress.value.coerceIn(0f, 1f)
                        val m = heroTransition.closingMomentum.value
                        val rect = lerp(
                            heroTransition.closingStartClip,
                            heroTransition.closingTargetClip,
                            p,
                        ).translate(m.x, m.y)
                        val startRadiusPx = heroTransition.closingStartCornerDp.coerceAtLeast(0f).dp.toPx()
                        val targetRadii = heroTransition.closingTargetCornerRadii
                        val topLeftPx = lerp(startRadiusPx, targetRadii.topLeft.coerceAtLeast(0f).dp.toPx(), p)
                        val topRightPx = lerp(startRadiusPx, targetRadii.topRight.coerceAtLeast(0f).dp.toPx(), p)
                        val bottomRightPx = lerp(startRadiusPx, targetRadii.bottomRight.coerceAtLeast(0f).dp.toPx(), p)
                        val bottomLeftPx = lerp(startRadiusPx, targetRadii.bottomLeft.coerceAtLeast(0f).dp.toPx(), p)
                        if (rect.width > 0.5f && rect.height > 0.5f) {
                            shape = HeroClipShape(
                                left = rect.left,
                                top = rect.top,
                                right = rect.right,
                                bottom = rect.bottom,
                                topLeftRadiusPx = topLeftPx,
                                topRightRadiusPx = topRightPx,
                                bottomRightRadiusPx = bottomRightPx,
                                bottomLeftRadiusPx = bottomLeftPx,
                            )
                            clip = true
                        } else {
                            clip = false
                        }
                    }

                    heroEntering -> {
                        val src = heroTransition.localSourceRect
                        if (heroTransition.hasSourceBounds && src != null) {
                            val p = heroTransition.enterProgress.value
                            val fitted = HeroBoundsMath.computeFittedBounds(
                                viewportWidth = size.width,
                                viewportHeight = size.height,
                                mediaWidth = resolvedMediaW,
                                mediaHeight = resolvedMediaH,
                            ).toComposeRect()
                            val clipRect = lerp(src, fitted, p)
                            val clampedP = p.coerceIn(0f, 1f)
                            val srcRadii = heroTransition.localSourceCornerRadii
                            val topLeftPx = lerp(srcRadii.topLeft.coerceAtLeast(0f).dp.toPx(), 0f, clampedP)
                            val topRightPx = lerp(srcRadii.topRight.coerceAtLeast(0f).dp.toPx(), 0f, clampedP)
                            val bottomRightPx = lerp(srcRadii.bottomRight.coerceAtLeast(0f).dp.toPx(), 0f, clampedP)
                            val bottomLeftPx = lerp(srcRadii.bottomLeft.coerceAtLeast(0f).dp.toPx(), 0f, clampedP)
                            if (clipRect.width > 0.5f && clipRect.height > 0.5f) {
                                shape = HeroClipShape(
                                    left = clipRect.left,
                                    top = clipRect.top,
                                    right = clipRect.right,
                                    bottom = clipRect.bottom,
                                    topLeftRadiusPx = topLeftPx,
                                    topRightRadiusPx = topRightPx,
                                    bottomRightRadiusPx = bottomRightPx,
                                    bottomLeftRadiusPx = bottomLeftPx,
                                )
                                clip = true
                            } else {
                                clip = false
                            }
                        } else {
                            clip = false
                        }
                    }

                    else -> {
                        val pose = interactivePoseState.value

                        if (pose.finalCornerDp > 0.1f) {
                            val fitted = HeroBoundsMath.computeFittedBounds(
                                viewportWidth = size.width,
                                viewportHeight = size.height,
                                mediaWidth = resolvedMediaW,
                                mediaHeight = resolvedMediaH,
                            )
                            val clipRect = HeroBoundsMath.computeCurrentScreenClipRect(
                                fittedBounds = fitted,
                                viewportWidth = size.width,
                                viewportHeight = size.height,
                                scale = pose.finalScale,
                                translationX = pose.finalTx,
                                translationY = pose.finalTy,
                            )
                            shape = HeroClipShape(
                                left = clipRect.left,
                                top = clipRect.top,
                                right = clipRect.right,
                                bottom = clipRect.bottom,
                                cornerRadiusPx = pose.finalCornerDp.dp.toPx(),
                            )
                            clip = true
                        } else {
                            clip = false
                        }
                    }
                }
            }

        val pageModifier = Modifier
            .fillMaxSize()
            .then(sharedElementModifier)
            .graphicsLayer {
                val heroClosing = heroTransition?.isClosing == true && isActivePage
                val heroEntering = heroTransition != null &&
                    (heroTransition.isEnterAnimating || !heroTransition.enterReady) &&
                    isActivePage &&
                    !heroClosing

                when {
                    heroClosing -> {
                        val p = heroTransition.closingProgress.value.coerceIn(0f, 1f)
                        val m = heroTransition.closingMomentum.value
                        val s = lerp(
                            heroTransition.closingStartScale,
                            heroTransition.closingTargetScale,
                            p,
                        )
                        scaleX = s
                        scaleY = s
                        translationX = lerp(
                            heroTransition.closingStartTx,
                            heroTransition.closingTargetTx,
                            p,
                        ) + m.x
                        translationY = lerp(
                            heroTransition.closingStartTy,
                            heroTransition.closingTargetTy,
                            p,
                        ) + m.y
                        alpha = heroTransition.closingAlpha.value
                    }

                    heroEntering -> {
                        val src = heroTransition.localSourceRect
                        val p = heroTransition.enterProgress.value
                        if (heroTransition.hasSourceBounds && src != null) {
                            val fitted = HeroBoundsMath.computeFittedBounds(
                                viewportWidth = size.width,
                                viewportHeight = size.height,
                                mediaWidth = resolvedMediaW,
                                mediaHeight = resolvedMediaH,
                            )
                            val target = HeroBoundsMath.computeTargetTransform(
                                fittedBounds = fitted,
                                viewportWidth = size.width,
                                viewportHeight = size.height,
                                targetRect = src.toHeroRect(),
                            )
                            val s = lerp(target.scale, 1f, p)
                            scaleX = s
                            scaleY = s
                            translationX = lerp(target.translationX, 0f, p)
                            translationY = lerp(target.translationY, 0f, p)
                            alpha = 1f
                        } else {
                            // No slot to expand from (bounds not registered yet): still a deliberate
                            // grow-in instead of an almost invisible 6% nudge.
                            val s = lerp(0.86f, 1f, p)
                            scaleX = s
                            scaleY = s
                            translationX = 0f
                            translationY = 0f
                            alpha = p.coerceIn(0f, 1f)
                        }
                    }

                    else -> {
                        val pose = interactivePoseState.value

                        scaleX = pose.finalScale
                        scaleY = pose.finalScale
                        translationX = pose.finalTx
                        translationY = pose.finalTy
                        alpha = 1f

                        if (isActivePage && activePageHeroSource != null) {
                            activePageHeroSource.mediaId = media.id
                            activePageHeroSource.translationX = pose.localTx
                            activePageHeroSource.translationY = pose.localTy
                            activePageHeroSource.scale = pose.localScale
                            activePageHeroSource.cornerRadiusDp = pose.localCornerDp
                            activePageHeroSource.dragProgress = pose.dragProgress
                            activePageHeroSource.mediaWidth = resolvedMediaW
                            activePageHeroSource.mediaHeight = resolvedMediaH
                        }
                    }
                }
            }

        Box(modifier = outerClipModifier) {
            if (media.mediaType == MediaType.VIDEO) {
                ViewerVideoPlayer(
                    media = media,
                    isActivePage = isVideoPlaybackActive,
                    isMuted = isMuted,
                    autoPlay = autoPlayVideo,
                    isAutoPlayReady = isAutoPlayReady,
                    resumePositionMs = resumePositionMs,
                    resumePlayWhenReady = resumePlayWhenReady,
                    onResumeStateConsumed = onResumeStateConsumed,
                    showControls = showChrome,
                    onToggleMute = onToggleMute,
                    isClosing = effectiveClosing,
                    preferThumbnailSurface = effectiveClosing && heroTransition?.isFadingOutWithoutBounds == true,
                    sharedPlayerPending = isVideoPlayerPending,
                    sharedExoPlayer = sharedExoPlayer,
                    onVideoSizeResolved = { w, h ->
                        if (w > 0f && h > 0f) {
                            resolvedMediaW = w
                            resolvedMediaH = h
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    videoContentModifier = pageModifier,
                )
            } else {
                Box(modifier = pageModifier) {
                    AsyncImage(
                        model = remember(
                            media.id,
                            media.dateModifiedSeconds,
                            media.contentUri,
                            cachedThumb.first,
                            baseDecodePx,
                        ) {
                            val viewerCacheKey =
                                "viewer_${media.id}_${media.dateModifiedSeconds}_$baseDecodePx"
                            // The disk cache stores the encoded source, so it must stay keyed by the
                            // media identity only: rotating the window or changing the decode
                            // ceiling must not write the original file to disk a second time.
                            val viewerDiskKey = "viewer_src_${media.id}_${media.dateModifiedSeconds}"
                            ImageRequest.Builder(context)
                                .data(media.contentUri)
                                .size(baseDecodePx, baseDecodePx)
                                .precision(Precision.INEXACT)
                                .memoryCacheKey(viewerCacheKey)
                                .diskCacheKey(viewerDiskKey)
                                .placeholderMemoryCacheKey(cachedThumb.first)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = media.displayName,
                        contentScale = ContentScale.Fit,
                        onSuccess = { success ->
                            val intrinsic = success.painter.intrinsicSize
                            if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
                                resolvedMediaW = intrinsic.width
                                resolvedMediaH = intrinsic.height
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isActivePage &&
                        !effectiveClosing &&
                        !(isMotionPlaying && motionPreviewFile != null) &&
                        media.mediaType == MediaType.IMAGE &&
                        !media.isAnimatedOrGif &&
                        !media.isRaw &&
                        max(media.width, media.height) > 2048
                    ) {
                        // Stays mounted for the whole active page: the decoder is pre-warmed in the
                        // background and survives zooming back out, so pinching never mounts or
                        // tears down a native BitmapRegionDecoder mid-gesture.
                        TiledRegionImageLayer(
                            media = media,
                            scaleProvider = { animScale },
                            offsetProvider = { animOffset },
                            viewportWidth = viewportW,
                            viewportHeight = viewportH,
                            isActivePage = isActivePage,
                        )
                    }
                    if (isActivePage && !effectiveClosing && isMotionPlaying && motionPreviewFile != null) {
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
}
