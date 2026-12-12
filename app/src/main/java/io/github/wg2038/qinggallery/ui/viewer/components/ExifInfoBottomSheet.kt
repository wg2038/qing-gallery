@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.ImageHistogram
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedCard
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedGroup
import java.util.Locale

private val CompactIconBadgeShape = RoundedCornerShape(10.dp)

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
) {
    val visibilityState = remember { MutableTransitionState(false) }
    visibilityState.targetState = visible

    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdCapPx = with(density) { 108.dp.toPx() }
    val flingVelocityThresholdPx = with(density) { 650.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }

    // Reset offset cleanly when the sheet becomes visible or finishes exiting.
    LaunchedEffect(visible, visibilityState.currentState, visibilityState.targetState) {
        if (visible && dragOffsetY.value != 0f) {
            dragOffsetY.snapTo(0f)
        } else if (!visible && !visibilityState.currentState && !visibilityState.targetState) {
            dragOffsetY.snapTo(0f)
        }
    }

    // Intercept system back only while visible == true. The instant a downward fling or scrim tap
    // invokes onDismiss(), visible flips to false on the same frame and MediaViewerScreen's
    // PredictiveBackHandler takes over immediately — no lingering Dialog window swallowing back.
    BackHandler(enabled = visible) {
        latestOnDismiss()
    }

    // Pre-warm the sheet's composition slots and Skia glyph/surface pipeline once while idle so
    // the very first swipe-up runs at 120Hz instead of paying cold-composition cost mid-animation.
    var hasPrewarmed by remember { mutableStateOf(false) }
    val isPrewarming = prewarm && !hasPrewarmed && !visible && !visibilityState.currentState && !visibilityState.targetState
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

    val settleOrDismiss: (Float) -> Unit = { velocityY ->
        val threshold = if (sheetHeightPx > 0f) {
            minOf(sheetHeightPx * 0.25f, dismissThresholdCapPx)
        } else {
            dismissThresholdCapPx
        }
        if (velocityY > flingVelocityThresholdPx || dragOffsetY.value > threshold) {
            latestOnDismiss()
        } else {
            coroutineScope.launch {
                dragOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    val nestedScrollConnection = remember(dismissThresholdCapPx, flingVelocityThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val deltaY = available.y
                if (deltaY < 0f && dragOffsetY.value > 0f) {
                    val consumed = maxOf(deltaY, -dragOffsetY.value)
                    coroutineScope.launch {
                        dragOffsetY.snapTo((dragOffsetY.value + consumed).coerceAtLeast(0f))
                    }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val deltaY = available.y
                if (deltaY > 0f && source == NestedScrollSource.UserInput) {
                    coroutineScope.launch {
                        dragOffsetY.snapTo((dragOffsetY.value + deltaY).coerceAtLeast(0f))
                    }
                    return Offset(0f, deltaY)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetY.value > 0f) {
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
            .then(if (isPrewarming) Modifier.graphicsLayer { alpha = 0f } else Modifier),
    ) {
        // Dim scrim; taps only dismiss while visible so exit animation never blocks viewer touches.
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = fadeIn(animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val dragFade = if (sheetHeightPx > 0f) {
                            (1f - (dragOffsetY.value / sheetHeightPx)).coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                        drawRect(Color.Black.copy(alpha = 0.32f * dragFade))
                    }
                    .then(
                        if (visible) {
                            Modifier.pointerInput(Unit) {
                                detectTapGestures { latestOnDismiss() }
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
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                initialOffsetY = { it },
            ),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
                targetOffsetY = { it },
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 48.dp),
        ) {
            Surface(
                shape = QingShapeTokens.SheetTop,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                    .graphicsLayer { translationY = dragOffsetY.value.coerceAtLeast(0f) }
                    .nestedScroll(nestedScrollConnection)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            coroutineScope.launch {
                                dragOffsetY.snapTo((dragOffsetY.value + delta).coerceAtLeast(0f))
                            }
                        },
                        onDragStopped = { velocity -> settleOrDismiss(velocity) },
                    ),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        BottomSheetDefaults.DragHandle()
                    }
                    if (isLoading || metadata == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .navigationBarsPadding(),
                            contentAlignment = Alignment.Center,
                        ) {
                            QingMorphingIndicator(modifier = Modifier.size(36.dp))
                        }
                    } else {
                        ExifInfoSheetContent(
                            metadata = metadata,
                            onCopyPath = onCopyPath,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExifInfoSheetContent(
    metadata: ExifMetadata,
    onCopyPath: (String) -> Unit,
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
            val locationLocale = LocalConfiguration.current.locales.get(0) ?: Locale.getDefault()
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
                if (metadata.isVideo) {
                    metadata.colorSpaceLabel
                } else {
                    listOfNotNull(metadata.colorSpaceLabel, metadata.software)
                        .joinToString(" · ")
                        .takeIf { it.isNotEmpty() }
                }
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
                        overflow = TextOverflow.Ellipsis,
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

                    item { shape ->
                        CompactMetadataRowCard(
                            shape = shape,
                            icon = if (metadata.isVideo) QingIcons.AspectRatio else QingIcons.Photos,
                            title = dimensionLine,
                            subtitle = dimensionSubtitle,
                            titleTabular = true,
                            singleLineTitle = true,
                            histogram = metadata.histogram,
                        )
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
                        CompactMetadataRowCard(
                            shape = shape,
                            icon = QingIcons.Folder,
                            title = stringResource(R.string.exif_path_section),
                            subtitle = metadata.storagePathText,
                            subtitleMaxLines = 2,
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
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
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
    title: String,
    subtitle: String? = null,
    titleTabular: Boolean = false,
    subtitleTabular: Boolean = false,
    singleLineTitle: Boolean = false,
    subtitleMaxLines: Int = 1,
    copyContentDescription: String? = null,
    onCopyClick: (() -> Unit)? = null,
    histogram: ImageHistogram? = null,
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
        if (histogram != null) {
            HistogramSparkline(
                histogram = histogram,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        }
    }
}

@Composable
private fun HistogramSparkline(
    histogram: ImageHistogram,
    modifier: Modifier = Modifier,
) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    // A fixed deep-neutral plot background keeps the red channel readable
    // under pale or pink dynamic color schemes.
    val containerColor = Color(0xFF181A1F)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp)),
    ) {
        val topPadding = 6.dp.toPx()
        val usableHeight = size.height - topPadding
        fun pointsOf(values: List<Float>): List<Offset> {
            if (values.isEmpty()) return emptyList()
            val stepX = if (values.size > 1) size.width / (values.size - 1) else size.width
            return values.mapIndexed { index, value ->
                Offset(
                    x = index * stepX,
                    y = size.height - value.coerceIn(0f, 1f) * usableHeight,
                )
            }
        }
        fun smoothPath(values: List<Float>, closeToBottom: Boolean): Path {
            val path = Path()
            val points = pointsOf(values)
            if (points.isEmpty()) return path
            path.moveTo(points.first().x, points.first().y)
            if (points.size == 2) {
                path.lineTo(points[1].x, points[1].y)
            } else {
                for (index in 1 until points.lastIndex) {
                    val current = points[index]
                    val next = points[index + 1]
                    val midX = (current.x + next.x) / 2f
                    val midY = (current.y + next.y) / 2f
                    path.quadraticTo(current.x, current.y, midX, midY)
                }
                path.lineTo(points.last().x, points.last().y)
            }
            if (closeToBottom) {
                path.lineTo(size.width, size.height)
                path.lineTo(0f, size.height)
                path.close()
            }
            return path
        }
        val referenceColor = Color.White.copy(alpha = 0.10f)
        listOf(0.25f, 0.50f, 0.75f).forEach { fraction ->
            val x = size.width * fraction
            drawLine(
                color = referenceColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 0.8.dp.toPx(),
            )
        }
        val channelStroke = Stroke(
            width = 1.1.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        fun drawChannel(
            values: List<Float>,
            fillColor: Color,
            strokeColor: Color,
        ) {
            drawPath(smoothPath(values, closeToBottom = true), fillColor)
            drawPath(smoothPath(values, closeToBottom = false), strokeColor, style = channelStroke)
        }
        drawChannel(
            histogram.red,
            Color(0xFFFF5252).copy(alpha = 0.34f),
            Color(0xFFFF6E6E).copy(alpha = 0.82f),
        )
        drawChannel(
            histogram.green,
            Color(0xFF4CAF50).copy(alpha = 0.32f),
            Color(0xFF69F0AE).copy(alpha = 0.78f),
        )
        drawChannel(
            histogram.blue,
            Color(0xFF448AFF).copy(alpha = 0.34f),
            Color(0xFF82B1FF).copy(alpha = 0.82f),
        )
        drawPath(
            smoothPath(histogram.luma, closeToBottom = false),
            Color.White.copy(alpha = 0.72f),
            style = channelStroke,
        )
    }
}
