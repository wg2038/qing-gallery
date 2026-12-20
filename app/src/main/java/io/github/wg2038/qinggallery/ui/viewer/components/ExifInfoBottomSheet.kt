@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material3.MotionScheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.HeroEnterEasing
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.exif.AiGeneratorCatalog
import io.github.wg2038.qinggallery.domain.model.AiMediaKind
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.ImageHistogram
import io.github.wg2038.qinggallery.domain.model.MediaProvenance
import io.github.wg2038.qinggallery.domain.model.ProvenanceSignal
import io.github.wg2038.qinggallery.domain.model.ProvenanceTrust
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedCard
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedGroup
import java.util.Locale

private val CompactIconBadgeShape = RoundedCornerShape(10.dp)

internal const val EXIF_GESTURE_EXIT_VISIBILITY_THRESHOLD = 1.5f

/**
 * Compact M3E metadata bottom sheet displaying capture timestamp, filename & format badge,
 * and segmented EXIF/file/location/path cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExifInfoBottomSheet(
    visible: Boolean,
    metadata: ExifMetadata?,
    isLoading: Boolean,
    onCopyPath: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    prewarm: Boolean = false,
    showHistogramPlaceholder: Boolean = false,
) {
    val visibilityState = remember { MutableTransitionState(false) }
    visibilityState.targetState = visible

    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdCapPx = with(density) { 108.dp.toPx() }
    val flingVelocityThresholdPx = with(density) { 650.dp.toPx() }
    val minExitVelocityPx = with(density) { 650.dp.toPx() }
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val fallbackExitHeightPx = if (windowHeightPx > 0) {
        windowHeightPx.toFloat()
    } else {
        with(density) { 640.dp.toPx() }
    }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var dragResetJob by remember { mutableStateOf<Job?>(null) }
    var isGestureDismissing by remember { mutableStateOf(false) }
    val predictiveBackProgress = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var lastContentHeightPx by remember { mutableIntStateOf(0) }
    val sheetExitHeightPx = if (sheetHeightPx > 0f) sheetHeightPx else fallbackExitHeightPx

    // Reset offset cleanly when the sheet becomes visible or finishes exiting.
    LaunchedEffect(visible, visibilityState.currentState, visibilityState.targetState) {
        if (visible) {
            isGestureDismissing = false
            if (dragOffsetY != 0f) {
                dragResetJob?.cancel()
                dragResetJob = null
                dragOffsetY = 0f
            }
            if (predictiveBackProgress.value != 0f) predictiveBackProgress.snapTo(0f)
        } else if (!visibilityState.currentState && !visibilityState.targetState) {
            isGestureDismissing = false
            dragResetJob?.cancel()
            dragResetJob = null
            dragOffsetY = 0f
            predictiveBackProgress.snapTo(0f)
        }
    }

    // Swallow system back while the gesture-driven exit animation owns the sheet so it never
    // leaks into the viewer's predictive-back handler mid-transition.
    BackHandler(enabled = isGestureDismissing) { }

    // Drive bottom-anchored compression preview on back gesture while visible == true. The instant
    // dismiss flips visible to false, MediaViewerScreen's PredictiveBackHandler regains ownership
    // on the same frame — no lingering Dialog window swallowing back.
    PredictiveBackHandler(enabled = visible && !isGestureDismissing) { progressFlow ->
        try {
            progressFlow.collect { event ->
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            latestOnDismiss()
        } catch (cancelled: CancellationException) {
            coroutineScope.launch {
                predictiveBackProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                )
            }
            throw cancelled
        }
    }

    // Pre-warm the real sheet content (segmented cards, tabular glyphs, histogram shaders) once
    // metadata is ready while idle, so the first swipe-up runs smoothly at 120Hz.
    var hasPrewarmed by remember { mutableStateOf(false) }
    val isPrewarming = prewarm &&
        metadata != null &&
        !hasPrewarmed &&
        !visible &&
        !visibilityState.currentState &&
        !visibilityState.targetState
    if (isPrewarming) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            withFrameNanos { }
            hasPrewarmed = true
        }
    }

    if (!visible && !visibilityState.currentState && !visibilityState.targetState && !isPrewarming) {
        return
    }

    val settleOrDismiss: (Float) -> Unit = settle@{ velocityY ->
        if (isGestureDismissing) return@settle
        if (
            shouldDismissExifSheet(
                velocityY = velocityY,
                dragOffsetY = dragOffsetY,
                sheetHeightPx = sheetHeightPx,
                dismissThresholdCapPx = dismissThresholdCapPx,
                flingVelocityThresholdPx = flingVelocityThresholdPx,
            )
        ) {
            dragResetJob?.cancel()
            dragResetJob = null
            isGestureDismissing = true
            val startOffset = dragOffsetY.coerceAtLeast(0f)
            val exitTarget = resolveExifGestureExitTargetPx(
                sheetHeightPx = sheetHeightPx,
                fallbackHeightPx = fallbackExitHeightPx,
                dragOffsetY = startOffset,
            )
            val initialVelocity = velocityY.coerceAtLeast(minExitVelocityPx)
            dragResetJob = coroutineScope.launch {
                if (startOffset < exitTarget) {
                    animate(
                        initialValue = startOffset,
                        targetValue = exitTarget,
                        initialVelocity = initialVelocity,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 550f,
                            visibilityThreshold = EXIF_GESTURE_EXIT_VISIBILITY_THRESHOLD,
                        ),
                    ) { value, _ ->
                        dragOffsetY = value.coerceAtLeast(0f)
                    }
                }
                dragOffsetY = exitTarget
                latestOnDismiss()
            }
        } else {
            dragResetJob?.cancel()
            val startOffset = dragOffsetY
            if (startOffset == 0f) {
                dragResetJob = null
            } else {
                dragResetJob = coroutineScope.launch {
                    animate(
                        initialValue = startOffset,
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 200, easing = HeroEnterEasing),
                    ) { value, _ ->
                        dragOffsetY = value.coerceAtLeast(0f)
                    }
                    dragOffsetY = 0f
                }
            }
        }
    }

    val nestedScrollConnection = remember(
        dismissThresholdCapPx,
        flingVelocityThresholdPx,
        minExitVelocityPx,
        fallbackExitHeightPx,
    ) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isGestureDismissing) return Offset.Zero
                val deltaY = available.y
                if (deltaY < 0f && dragOffsetY > 0f) {
                    val consumed = maxOf(deltaY, -dragOffsetY)
                    dragResetJob?.cancel()
                    dragResetJob = null
                    dragOffsetY = (dragOffsetY + consumed).coerceAtLeast(0f)
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (isGestureDismissing) return Offset.Zero
                val deltaY = available.y
                if (deltaY > 0f && source == NestedScrollSource.UserInput) {
                    dragResetJob?.cancel()
                    dragResetJob = null
                    dragOffsetY = (dragOffsetY + deltaY).coerceAtLeast(0f)
                    return Offset(0f, deltaY)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (isGestureDismissing) return available
                if (dragOffsetY > 0f) {
                    settleOrDismiss(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (isPrewarming) Modifier.graphicsLayer { alpha = 0f } else Modifier)
            .pointerInput(isGestureDismissing) {
                if (isGestureDismissing) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { change -> change.consume() }
                        }
                    }
                }
            },
    ) {
        // Dim scrim; taps only dismiss while visible so exit animation never blocks viewer touches.
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = fadeIn(animationSpec = QingMotionTokens.sheetScrimFadeIn()),
            exit = if (isGestureDismissing) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = QingMotionTokens.sheetScrimFadeOut())
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val dragFade = (1f - (dragOffsetY / sheetExitHeightPx)).coerceIn(0f, 1f)
                        val pbEased = QingPredictiveBackDefaults.StandardDecelerateEasing.transform(
                            predictiveBackProgress.value.coerceIn(0f, 1f),
                        )
                        val pbFade = (1f - pbEased * QingPredictiveBackDefaults.BACKDROP_FADE_FACTOR)
                            .coerceIn(0f, 1f)
                        drawRect(Color.Black.copy(alpha = 0.32f * dragFade * pbFade))
                    }
                    .then(
                        if (visible) {
                            Modifier.pointerInput(isGestureDismissing) {
                                detectTapGestures {
                                    if (!isGestureDismissing) latestOnDismiss()
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            )
        }

        val sheetVisibilityState = if (isPrewarming) {
            remember { MutableTransitionState(true) }
        } else {
            visibilityState
        }

        AnimatedVisibility(
            visibleState = sheetVisibilityState,
            enter = slideInVertically(
                animationSpec = QingMotionTokens.sheetEnterSpatial<IntOffset>(),
                initialOffsetY = { it },
            ),
            exit = if (isGestureDismissing) {
                ExitTransition.None
            } else {
                slideOutVertically(
                    animationSpec = QingMotionTokens.sheetExitSpatial<IntOffset>(),
                    targetOffsetY = { it },
                )
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 48.dp),
        ) {
            Surface(
                shape = QingShapeTokens.SheetTop,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(
                    width = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                    .graphicsLayer {
                        val pbEased = QingPredictiveBackDefaults.StandardDecelerateEasing.transform(
                            predictiveBackProgress.value.coerceIn(0f, 1f),
                        )
                        translationY = dragOffsetY.coerceAtLeast(0f)
                        if (pbEased > 0f) {
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            scaleX = 1f - pbEased * 0.04f
                            scaleY = 1f - pbEased * 0.12f
                        } else {
                            scaleX = 1f
                            scaleY = 1f
                        }
                    }
                    .nestedScroll(nestedScrollConnection)
                    .draggable(
                        orientation = Orientation.Vertical,
                        enabled = !isGestureDismissing,
                        state = rememberDraggableState { delta ->
                            if (!isGestureDismissing) {
                                dragResetJob?.cancel()
                                dragResetJob = null
                                dragOffsetY = (dragOffsetY + delta).coerceAtLeast(0f)
                            }
                        },
                        onDragStopped = { velocity -> settleOrDismiss(velocity) },
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isPrewarming) {
                                Modifier
                            } else {
                                Modifier.animateContentSize(animationSpec = QingMotionTokens.sheetEnterSpatial())
                            },
                        ),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        BottomSheetDefaults.DragHandle()
                    }
                    if (isLoading || metadata == null) {
                        val fallbackHeightDp = with(density) { (fallbackExitHeightPx * 0.55f).toDp() }
                            .coerceIn(220.dp, 420.dp)
                        val placeholderHeight = if (lastContentHeightPx > 0) {
                            with(density) { lastContentHeightPx.toDp() }.coerceIn(220.dp, 480.dp)
                        } else {
                            fallbackHeightDp
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(placeholderHeight)
                                .then(
                                    if (lastContentHeightPx > 0) Modifier else Modifier.navigationBarsPadding(),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            QingMorphingIndicator(modifier = Modifier.size(36.dp))
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { size ->
                                    if (size.height > 0) {
                                        lastContentHeightPx = size.height
                                    }
                                },
                        ) {
                            ExifInfoSheetContent(
                                metadata = metadata,
                                onCopyPath = onCopyPath,
                                showHistogramPlaceholder = showHistogramPlaceholder,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun shouldDismissExifSheet(
    velocityY: Float,
    dragOffsetY: Float,
    sheetHeightPx: Float,
    dismissThresholdCapPx: Float,
    flingVelocityThresholdPx: Float,
): Boolean {
    val threshold = if (sheetHeightPx > 0f) {
        minOf(sheetHeightPx * 0.25f, dismissThresholdCapPx)
    } else {
        dismissThresholdCapPx
    }
    return velocityY > flingVelocityThresholdPx || dragOffsetY > threshold
}

internal fun resolveExifGestureExitTargetPx(
    sheetHeightPx: Float,
    fallbackHeightPx: Float,
    dragOffsetY: Float,
): Float {
    val baseHeight = if (sheetHeightPx > 0f) sheetHeightPx else fallbackHeightPx
    return maxOf(baseHeight, dragOffsetY)
}

@Composable
private fun ExifInfoSheetContent(
    metadata: ExifMetadata,
    onCopyPath: (String) -> Unit,
    showHistogramPlaceholder: Boolean = false,
) {

            val formatBadge = remember(metadata.mimeType, metadata.displayName) {
                ExifFormatter.formatMediaBadge(metadata.mimeType, metadata.displayName)
            }
            val flashLabel = if (metadata.flashFired == true) {
                stringResource(R.string.exif_flash_fired)
            } else {
                null
            }
            val whiteBalanceLabel = when (metadata.whiteBalanceManual) {
                true -> stringResource(R.string.exif_wb_manual)
                false -> stringResource(R.string.exif_wb_auto)
                null -> null
            }
            val cameraSpecs = remember(metadata, flashLabel, whiteBalanceLabel) {
                listOfNotNull(
                    metadata.apertureFormatted,
                    metadata.shutterSpeedFormatted?.replace(" s", "s"),
                    metadata.isoFormatted,
                    metadata.focalLengthFormatted,
                    metadata.exposureBiasFormatted,
                    flashLabel,
                    whiteBalanceLabel,
                )
            }
            val videoSpecs = remember(metadata) {
                // Duration already headlines the resolution card below, so the
                // chips here only carry frame rate and bitrate.
                listOfNotNull(
                    metadata.videoFrameRateFormatted,
                    metadata.videoBitrateFormatted,
                )
            }
            val locationLocale = LocalLocale.current.platformLocale
            val displayLocation = remember(metadata.resolvedLocation, locationLocale) {
                LocationNormalizer.formatForDisplay(metadata.resolvedLocation, locationLocale)
            }
            val dimensionLine = remember(metadata) {
                val resolutionPart = metadata.resolutionText.takeIf { it.isNotBlank() && it != "—" }
                val parts = if (metadata.isVideo) {
                    listOfNotNull(
                        metadata.durationFormatted,
                        resolutionPart,
                        metadata.fileSizeFormatted.takeIf { it.isNotBlank() },
                    )
                } else {
                    listOfNotNull(
                        metadata.megapixelsText,
                        resolutionPart,
                        metadata.fileSizeFormatted.takeIf { it.isNotBlank() },
                    )
                }
                parts.joinToString(" · ").ifEmpty { metadata.resolutionText }
            }
            val locationSubtitle = remember(metadata) {
                val coordinates = metadata.coordinatesFormatted
                if (coordinates != null && metadata.altitudeFormatted != null) {
                    "$coordinates · ${metadata.altitudeFormatted}"
                } else {
                    coordinates
                }
            }
            val dimensionSubtitle = remember(metadata) {
                formatDimensionSubtitle(metadata)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
            ) {
                Text(
                    text = metadata.dateTimeFormatted,
                    style = MaterialTheme.typography.titleLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = metadata.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (formatBadge.isNotEmpty() && !(metadata.isRaw && formatBadge == "RAW")) {
                            HeaderToneBadge(
                                text = formatBadge,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (metadata.isRaw) {
                            HeaderToneBadge(
                                text = stringResource(R.string.badge_raw),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (metadata.isUltraHdr) {
                            HeaderToneBadge(
                                text = stringResource(R.string.badge_ultra_hdr),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        if (metadata.provenance?.aiKind != null) {
                            HeaderToneBadge(
                                text = stringResource(R.string.badge_ai),
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        metadata.videoHdrLabel?.let { hdrLabel ->
                            HeaderToneBadge(
                                text = hdrLabel,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                SettingsSegmentedGroup {
                    if (metadata.isVideo) {
                        if (metadata.videoCodecLabel != null ||
                            metadata.audioSpecFormatted != null ||
                            videoSpecs.isNotEmpty()
                        ) {
                            item { shape ->
                                CameraSpecsSegmentedCard(
                                    shape = shape,
                                    cameraName = metadata.videoCodecLabel
                                        ?: stringResource(R.string.exif_video_section),
                                    cameraSpecs = videoSpecs,
                                    subtitle = metadata.audioSpecFormatted,
                                    icon = QingIcons.VideoCam,
                                )
                            }
                        }
                    } else if (metadata.cameraName != null || cameraSpecs.isNotEmpty()) {
                        item { shape ->
                            CameraSpecsSegmentedCard(
                                shape = shape,
                                cameraName = metadata.cameraName ?: stringResource(R.string.exif_camera_section),
                                cameraSpecs = cameraSpecs,
                            )
                        }
                    }

                    metadata.lensName?.takeIf { it.isNotBlank() }?.let { lensName ->
                        item { shape ->
                            CompactMetadataRowCard(
                                shape = shape,
                                icon = QingIcons.Lens,
                                title = stringResource(R.string.exif_lens_section),
                                subtitle = lensName,
                                subtitleMaxLines = 2,
                            )
                        }
                    }

                    item { shape ->
                        CompactMetadataRowCard(
                            shape = shape,
                            icon = if (metadata.isVideo) QingIcons.AspectRatio else QingIcons.Photos,
                            title = dimensionLine,
                            subtitle = dimensionSubtitle,
                            titleTabular = true,
                            singleLineTitle = true,
                            histogram = metadata.histogram,
                            showHistogramPlaceholder = showHistogramPlaceholder,
                        )
                    }

                    val provenance = metadata.provenance
                    if (provenance != null && (provenance.aiKind != null || provenance.hasContentCredentials)) {
                        item { shape ->
                            val aiTitle = when (provenance.aiKind) {
                                AiMediaKind.GENERATED -> stringResource(R.string.exif_ai_generated_title)
                                AiMediaKind.EDITED -> stringResource(R.string.exif_ai_edited_title)
                                null -> stringResource(R.string.exif_content_credentials_title)
                            }
                            val signerName = provenance.signerName?.takeIf { it.isNotBlank() }
                            val signerLabel = when {
                                provenance.hasContentCredentials &&
                                    provenance.trust == ProvenanceTrust.INVALID ->
                                    stringResource(R.string.exif_ai_signature_invalid)
                                signerName == null -> null
                                provenance.trust == ProvenanceTrust.TRUSTED ||
                                    provenance.trust == ProvenanceTrust.SIGNED -> signerName
                                else -> null
                            }
                            val trustIcon = when {
                                !provenance.hasContentCredentials -> QingIcons.Sparkle
                                provenance.trust == ProvenanceTrust.TRUSTED -> QingIcons.Verified
                                provenance.trust == ProvenanceTrust.INVALID -> QingIcons.Warning
                                else -> QingIcons.Shield
                            }
                            val trustIconDescription = when {
                                !provenance.hasContentCredentials -> null
                                provenance.trust == ProvenanceTrust.TRUSTED ->
                                    stringResource(R.string.exif_ai_trust_verified)
                                provenance.trust == ProvenanceTrust.INVALID ->
                                    stringResource(R.string.exif_ai_signature_invalid)
                                else -> stringResource(R.string.exif_ai_trust_untrusted)
                            }
                            val aiSubtitle = formatAiProvenanceSubtitle(
                                provenance = provenance,
                                contentCredentialsLabel = stringResource(
                                    R.string.exif_content_credentials_label,
                                ),
                                xmpLabel = stringResource(R.string.exif_ai_signal_xmp),
                                parametersLabel = stringResource(R.string.exif_ai_signal_parameters),
                                signerLabel = signerLabel,
                                signerBrand = signerName?.let {
                                    AiGeneratorCatalog.findSigner(it)?.displayName
                                },
                            )
                            CompactMetadataRowCard(
                                shape = shape,
                                icon = trustIcon,
                                iconContentDescription = trustIconDescription,
                                title = aiTitle,
                                subtitle = aiSubtitle,
                                subtitleMaxLines = 1,
                            )
                        }
                    }

                    // No coordinates means there is nothing to say: keep the row out entirely.
                    if (metadata.coordinatesFormatted != null) {
                        item { shape ->
                            CompactMetadataRowCard(
                                shape = shape,
                                icon = QingIcons.Location,
                                title = displayLocation
                                    ?: stringResource(R.string.exif_location_section),
                                subtitle = locationSubtitle,
                                subtitleTabular = true,
                                copyContentDescription = stringResource(R.string.exif_copy_info),
                                onCopyClick = { onCopyPath(metadata.coordinatesFormatted) },
                            )
                        }
                    }

                    item { shape ->
                        val sourceAppName = metadata.provenance?.sourceAppName?.takeIf { it.isNotBlank() }
                        val pathTitle = if (sourceAppName != null) {
                            stringResource(R.string.exif_path_from_app, sourceAppName)
                        } else {
                            stringResource(R.string.exif_path_section)
                        }
                        CompactMetadataRowCard(
                            shape = shape,
                            icon = QingIcons.Folder,
                            title = pathTitle,
                            subtitle = formatStorageDirectory(metadata.storagePathText),
                            subtitleMaxLines = 1,
                            copyContentDescription = stringResource(R.string.exif_copy_path),
                            onCopyClick = { onCopyPath(metadata.storagePathText) },
                        )
                    }
                }
            }
}

@Composable
private fun HeaderToneBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = QingShapeTokens.Pill,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.emphasized(),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun CameraSpecsSegmentedCard(
    shape: RoundedCornerShape,
    cameraName: String,
    cameraSpecs: List<String>,
    subtitle: String? = null,
    icon: ImageVector = QingIcons.Camera,
) {
    SettingsSegmentedCard(shape = shape) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = CompactIconBadgeShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cameraName,
                        style = MaterialTheme.typography.titleSmall.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            if (cameraSpecs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    cameraSpecs.forEach { spec ->
                        Surface(
                            shape = QingShapeTokens.ThumbnailChip,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(
                                width = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f),
                            ),
                        ) {
                            Text(
                                text = spec,
                                style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMetadataRowCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    iconContentDescription: String? = null,
    title: String,
    subtitle: String? = null,
    titleTabular: Boolean = false,
    subtitleTabular: Boolean = false,
    singleLineTitle: Boolean = false,
    subtitleMaxLines: Int = 1,
    copyContentDescription: String? = null,
    onCopyClick: (() -> Unit)? = null,
    histogram: ImageHistogram? = null,
    showHistogramPlaceholder: Boolean = false,
) {
    SettingsSegmentedCard(shape = shape) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = CompactIconBadgeShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = iconContentDescription,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                val baseTitleStyle = MaterialTheme.typography.titleSmall.emphasized()
                Text(
                    text = title,
                    style = if (titleTabular) baseTitleStyle.tabularNumbers() else baseTitleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (singleLineTitle) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    val baseSubtitleStyle = MaterialTheme.typography.bodySmall
                    Text(
                        text = subtitle,
                        style = if (subtitleTabular) baseSubtitleStyle.tabularNumbers() else baseSubtitleStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = subtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (onCopyClick != null && copyContentDescription != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(
                            pressedScale = 0.88f,
                            role = Role.Button,
                            onClick = onCopyClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = QingIcons.Copy,
                        contentDescription = copyContentDescription,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (histogram != null || showHistogramPlaceholder) {
            HistogramSparkline(
                histogram = histogram,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        }
    }
}

private fun buildHistogramPath(
    values: List<Float>,
    width: Float,
    height: Float,
    usableHeight: Float,
    closeToBottom: Boolean,
): Path {
    val path = Path()
    if (values.isEmpty()) return path
    val count = values.size
    val stepX = if (count > 1) width / (count - 1) else width
    fun yAt(index: Int): Float = height - values[index].coerceIn(0f, 1f) * usableHeight

    path.moveTo(0f, yAt(0))
    if (count == 2) {
        path.lineTo(stepX, yAt(1))
    } else if (count > 2) {
        for (index in 1 until count - 1) {
            val cx = index * stepX
            val cy = yAt(index)
            val nx = (index + 1) * stepX
            val ny = yAt(index + 1)
            path.quadraticTo(cx, cy, (cx + nx) * 0.5f, (cy + ny) * 0.5f)
        }
        path.lineTo((count - 1) * stepX, yAt(count - 1))
    }
    if (closeToBottom) {
        path.lineTo(width, height)
        path.lineTo(0f, height)
        path.close()
    }
    return path
}

@Composable
private fun HistogramSparkline(
    histogram: ImageHistogram?,
    modifier: Modifier = Modifier,
) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    // A fixed deep-neutral plot background keeps the red channel readable
    // under pale or pink dynamic color schemes.
    val containerColor = Color(0xFF181A1F)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .drawWithCache {
                val cornerPx = 10.dp.toPx()
                val cornerRadius = CornerRadius(cornerPx, cornerPx)
                val borderStrokeWidth = 1.dp.toPx()
                val halfBorder = borderStrokeWidth * 0.5f
                val clipShapePath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            cornerRadius = cornerRadius,
                        ),
                    )
                }

                val topPadding = 6.dp.toPx()
                val usableHeight = size.height - topPadding
                val redFill = histogram?.let { buildHistogramPath(it.red, size.width, size.height, usableHeight, closeToBottom = true) }
                val redStroke = histogram?.let { buildHistogramPath(it.red, size.width, size.height, usableHeight, closeToBottom = false) }
                val greenFill = histogram?.let { buildHistogramPath(it.green, size.width, size.height, usableHeight, closeToBottom = true) }
                val greenStroke = histogram?.let { buildHistogramPath(it.green, size.width, size.height, usableHeight, closeToBottom = false) }
                val blueFill = histogram?.let { buildHistogramPath(it.blue, size.width, size.height, usableHeight, closeToBottom = true) }
                val blueStroke = histogram?.let { buildHistogramPath(it.blue, size.width, size.height, usableHeight, closeToBottom = false) }
                val lumaStroke = histogram?.let { buildHistogramPath(it.luma, size.width, size.height, usableHeight, closeToBottom = false) }

                val gridStrokeWidth = 0.8.dp.toPx()
                val channelStroke = Stroke(
                    width = 1.1.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val borderStroke = Stroke(width = borderStrokeWidth)
                val referenceColor = Color.White.copy(alpha = 0.10f)
                val redFillColor = Color(0xFFFF5252).copy(alpha = 0.34f)
                val redStrokeColor = Color(0xFFFF6E6E).copy(alpha = 0.82f)
                val greenFillColor = Color(0xFF4CAF50).copy(alpha = 0.32f)
                val greenStrokeColor = Color(0xFF69F0AE).copy(alpha = 0.78f)
                val blueFillColor = Color(0xFF448AFF).copy(alpha = 0.34f)
                val blueStrokeColor = Color(0xFF82B1FF).copy(alpha = 0.82f)
                val lumaStrokeColor = Color.White.copy(alpha = 0.72f)
                val gridX1 = size.width * 0.25f
                val gridX2 = size.width * 0.50f
                val gridX3 = size.width * 0.75f

                onDrawBehind {
                    clipPath(clipShapePath) {
                        drawRect(containerColor)
                        drawLine(referenceColor, Offset(gridX1, 0f), Offset(gridX1, size.height), gridStrokeWidth)
                        drawLine(referenceColor, Offset(gridX2, 0f), Offset(gridX2, size.height), gridStrokeWidth)
                        drawLine(referenceColor, Offset(gridX3, 0f), Offset(gridX3, size.height), gridStrokeWidth)
                        if (redFill != null && redStroke != null &&
                            greenFill != null && greenStroke != null &&
                            blueFill != null && blueStroke != null &&
                            lumaStroke != null
                        ) {
                            drawPath(redFill, redFillColor)
                            drawPath(redStroke, redStrokeColor, style = channelStroke)
                            drawPath(greenFill, greenFillColor)
                            drawPath(greenStroke, greenStrokeColor, style = channelStroke)
                            drawPath(blueFill, blueFillColor)
                            drawPath(blueStroke, blueStrokeColor, style = channelStroke)
                            drawPath(lumaStroke, lumaStrokeColor, style = channelStroke)
                        }
                    }
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(halfBorder, halfBorder),
                        size = androidx.compose.ui.geometry.Size(
                            width = (size.width - borderStrokeWidth).coerceAtLeast(0f),
                            height = (size.height - borderStrokeWidth).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(
                            (cornerPx - halfBorder).coerceAtLeast(0f),
                            (cornerPx - halfBorder).coerceAtLeast(0f),
                        ),
                        style = borderStroke,
                    )
                }
            },
    )
}

internal fun formatDimensionSubtitle(metadata: ExifMetadata): String? {
    val parts = if (metadata.isVideo) {
        listOfNotNull(
            metadata.colorSpaceLabel?.takeIf { it.isNotBlank() },
            metadata.aspectRatioText?.takeIf { it.isNotBlank() },
        )
    } else {
        listOfNotNull(
            metadata.colorSpaceLabel?.takeIf { it.isNotBlank() },
            metadata.aspectRatioText?.takeIf { it.isNotBlank() },
            metadata.software?.takeIf { it.isNotBlank() },
        )
    }
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

internal fun formatStorageDirectory(storagePathText: String): String? {
    val clean = storagePathText.trim()
    val lastSlash = clean.lastIndexOf('/')
    if (lastSlash <= 0) return null
    return clean.substring(0, lastSlash).trimEnd('/').takeIf { it.isNotEmpty() }
}

internal fun formatAiProvenanceSubtitle(
    provenance: MediaProvenance,
    contentCredentialsLabel: String = "Content Credentials",
    xmpLabel: String = "XMP metadata",
    parametersLabel: String = "Generation parameters",
    signerLabel: String? = null,
    signerBrand: String? = null,
): String? {
    // A manifest whose signature does not verify cannot vouch for a generator.
    val generator = provenance.generatorName?.takeIf { it.isNotBlank() }
        ?.takeUnless { provenance.trust == ProvenanceTrust.INVALID }
    // "OpenAI · signed by OpenAI OpCo, LLC" says the same company twice: drop the brand.
    val generatorSegment = generator?.takeUnless { brand ->
        signerBrand != null && brand.equals(signerBrand, ignoreCase = true)
    }
    val channelLabel = when {
        signerLabel != null -> null
        provenance.hasContentCredentials -> contentCredentialsLabel
        provenance.aiKind == null && generator == null -> null
        provenance.signal == ProvenanceSignal.XMP -> xmpLabel
        provenance.signal == ProvenanceSignal.GENERATION_PARAMETERS -> parametersLabel
        provenance.signal == ProvenanceSignal.CONTENT_CREDENTIALS -> contentCredentialsLabel
        else -> null
    }
    val detail = signerLabel ?: channelLabel
    return when {
        generatorSegment != null && detail != null -> {
            // Device models are long ("Galaxy S25 Edge"). Once a signing identity exists we
            // can drop the model instead of overflowing; without one, the tool is all we have.
            val fits = displayWidth(generatorSegment) + SEPARATOR_WIDTH +
                displayWidth(detail) <= MAX_SUBTITLE_WIDTH
            if (signerLabel != null && !fits) detail else "$generatorSegment · $detail"
        }
        generatorSegment != null -> generatorSegment
        detail != null && (provenance.aiKind != null || signerLabel != null) -> detail
        else -> null
    }
}

/** Rough terminal width: CJK glyphs count double, everything else counts once. */
private fun displayWidth(text: String): Int = text.sumOf { char ->
    if (char.code >= WIDE_CHAR_START) 2 else 1
}

private const val MAX_SUBTITLE_WIDTH = 30
private const val SEPARATOR_WIDTH = 3
private const val WIDE_CHAR_START = 0x2E80
