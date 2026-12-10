@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.video

import android.graphics.Bitmap
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.view.TextureView
import androidx.annotation.OptIn as AndroidxOptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingEditorHaptics
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveSlider
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.OpticalShader
import io.github.wg2038.qinggallery.ui.components.SingleMediaPickerSheet
import io.github.wg2038.qinggallery.ui.editor.EditorFilterControls
import io.github.wg2038.qinggallery.ui.editor.EditorTopBarActionGroup
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@AndroidxOptIn(UnstableApi::class)
@Composable
fun VideoEditorScreen(
    viewModel: VideoEditorViewModel,
    onNavigateBack: () -> Unit,
    onExportedExit: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedMedia = state.selectedMedia
    var videoWidth by remember(selectedMedia?.id) {
        mutableFloatStateOf((selectedMedia?.width ?: 16).coerceAtLeast(1).toFloat())
    }
    var videoHeight by remember(selectedMedia?.id) {
        mutableFloatStateOf((selectedMedia?.height ?: 9).coerceAtLeast(1).toFloat())
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width * videoSize.pixelWidthHeightRatio
                    videoHeight = videoSize.height.toFloat()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(state.selectedMedia?.contentUri) {
        val uriStr = state.selectedMedia?.contentUri ?: return@LaunchedEffect
        exoPlayer.setMediaItem(Media3Item.fromUri(uriStr.toUri()))
        exoPlayer.prepare()
    }

    LaunchedEffect(state.muteAudio) {
        exoPlayer.volume = if (state.muteAudio) 0f else 1f
    }

    LaunchedEffect(state.playbackSpeed) {
        exoPlayer.setPlaybackSpeed(state.playbackSpeed)
    }

    // Trim bounds are read through updated-state delegates so dragging a trim
    // handle does not tear down and restart this polling coroutine on every
    // state change.
    val latestTrimStartMs by rememberUpdatedState(state.trimStartMs)
    val latestTrimEndMs by rememberUpdatedState(state.trimEndMs)
    LaunchedEffect(exoPlayer) {
        var lastPushedPositionMs = -1L
        var lastPushedIsPlaying = false
        while (isActive) {
            val dur = exoPlayer.duration
            if (dur > 0L) viewModel.onIntent(VideoEditorIntent.UpdateDurationIfUnknown(dur))
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val playing = exoPlayer.isPlaying
            val trimStartMs = latestTrimStartMs
            val trimEndMs = latestTrimEndMs
            if (playing && trimEndMs > trimStartMs && pos >= trimEndMs) {
                exoPlayer.seekTo(trimStartMs)
            }
            // While paused the position cannot move on its own: skip the
            // redundant 80ms state pushes and poll slower until playback or
            // a seek changes something.
            if (playing || pos != lastPushedPositionMs || playing != lastPushedIsPlaying) {
                viewModel.onIntent(VideoEditorIntent.UpdatePlaybackPosition(pos, playing))
                lastPushedPositionMs = pos
                lastPushedIsPlaying = playing
            }
            delay(if (playing) 80L else 250L)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is VideoEditorEffect.SeekPlayerTo -> exoPlayer.seekTo(effect.positionMs)
                is VideoEditorEffect.SetPlayerPlaying -> {
                    if (effect.play) exoPlayer.play() else exoPlayer.pause()
                }
                is VideoEditorEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                }
                VideoEditorEffect.VideoExportedExit -> onExportedExit()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                windowInsets = WindowInsets.statusBars,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    EditorTopBarActionGroup(
                        visible = state.hasAnyEdits,
                        showUndoRedo = false,
                        undoEnabled = false,
                        redoEnabled = false,
                        onUndo = {},
                        onRedo = {},
                        onReset = { viewModel.onIntent(VideoEditorIntent.ResetAllEdits) },
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(onClick = onNavigateBack) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    Button(
                        enabled = state.selectedMedia != null && state.durationMs > 0L && !state.isExportingVideo,
                        onClick = { viewModel.onIntent(VideoEditorIntent.ExportTrimmedVideo) },
                        shape = QingShapeTokens.Pill,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(QingIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.video_export_clip))
                    }
                },
            )
        },
        bottomBar = {
            if (state.selectedMedia != null) {
                VideoEditorControlsPanel(
                    state = state,
                    onIntent = viewModel::onIntent,
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (state.selectedMedia == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Text(
                        text = stringResource(R.string.video_pick_prompt),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                    FilledTonalButton(
                        onClick = { viewModel.onIntent(VideoEditorIntent.OpenMediaPicker) },
                        shape = QingShapeTokens.Pill,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    ) {
                        Icon(QingIcons.VideoCam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.toolbox_choose_video))
                    }
                }
            } else {
                RotatedVideoStagePreview(
                    exoPlayer = exoPlayer,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    rotationQuarterTurns = state.rotationQuarterTurns,
                    flipHorizontal = state.flipHorizontal,
                    previewColorMatrix4x5 = state.previewColorMatrix4x5,
                    previewOpticalSpec = state.previewOpticalSpec,
                    onTogglePlayPause = { viewModel.onIntent(VideoEditorIntent.TogglePlayPause) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                )

                if (state.hasVisualEdits) {
                    Surface(
                        shape = QingShapeTokens.Pill,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                        color = if (state.isComparingOriginal) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(18.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        viewModel.onIntent(VideoEditorIntent.SetComparingOriginal(true))
                                        tryAwaitRelease()
                                        viewModel.onIntent(VideoEditorIntent.SetComparingOriginal(false))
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
                                text = stringResource(
                                    if (state.isComparingOriginal) R.string.editor_original_badge
                                    else R.string.video_hold_compare,
                                ),
                                style = MaterialTheme.typography.labelMedium.emphasized(),
                            )
                        }
                    }
                }

                if (state.isExportingVideo) {
                    Surface(
                        shape = QingShapeTokens.AlbumCard,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(20.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.video_exporting_progress, state.exportProgressPercent),
                                style = MaterialTheme.typography.titleSmall.emphasized().tabularNumbers(),
                            )
                            LinearWavyProgressIndicator(
                                progress = { state.exportProgressPercent / 100f },
                                modifier = Modifier.width(220.dp),
                            )
                            TextButton(onClick = { viewModel.onIntent(VideoEditorIntent.CancelExport) }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.showMediaPicker) {
        SingleMediaPickerSheet(
            title = stringResource(R.string.toolbox_choose_video),
            items = state.availableVideos,
            onSelect = { viewModel.onIntent(VideoEditorIntent.PickVideo(it)) },
            onDismiss = {
                if (state.selectedMedia == null) onNavigateBack()
                else viewModel.onIntent(VideoEditorIntent.DismissMediaPicker)
            },
        )
    }
}

@Composable
private fun RotatedVideoStagePreview(
    exoPlayer: ExoPlayer,
    videoWidth: Float,
    videoHeight: Float,
    rotationQuarterTurns: Int,
    flipHorizontal: Boolean,
    previewColorMatrix4x5: FloatArray?,
    previewOpticalSpec: EditorFilterSpec?,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    // One TextureView for the whole preview: filter/adjust changes only swap
    // its RenderEffect, never rebuild the ExoPlayer GL pipeline.
    val textureView = remember { TextureView(context) }
    // The state derives a fresh FloatArray per read; key on its content so a
    // playback-position recomposition does not re-apply the same effect.
    val stableMatrix = remember(previewColorMatrix4x5?.contentHashCode()) {
        previewColorMatrix4x5
    }
    val animatedRotation by animateFloatAsState(
        targetValue = rotationQuarterTurns * 90f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "video_editor_rotation",
    )

    BoxWithConstraints(
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = LocalIndication.current,
            onClick = onTogglePlayPause,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val maxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val maxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val isRotated = (rotationQuarterTurns % 2) != 0
        val rawAspect = (videoWidth / videoHeight.coerceAtLeast(1f)).coerceIn(0.2f, 5f)
        val displayAspect = if (isRotated) 1f / rawAspect else rawAspect
        val boxAspect = maxW / maxH

        val (fitW, fitH) = if (displayAspect > boxAspect) {
            maxW to (maxW / displayAspect)
        } else {
            (maxH * displayAspect) to maxH
        }
        val texW = if (isRotated) fitH else fitW
        val texH = if (isRotated) fitW else fitH

        // Applied here, where the TextureView pixel size is known: the AGSL
        // shader needs the layer size for its aspect-normalized vignette.
        // Master-optic specs run the full optical shader; everything else
        // keeps the plain colour-matrix effect. Neither rebuilds ExoPlayer.
        LaunchedEffect(textureView, stableMatrix, previewOpticalSpec, texW, texH) {
            val matrix = stableMatrix
            textureView.setRenderEffect(
                when {
                    matrix == null -> null
                    previewOpticalSpec != null -> OpticalShader.createPreviewRenderEffect(
                        matrix,
                        previewOpticalSpec,
                        texW,
                        texH,
                    )
                    ImageEditorMath.isIdentityColorMatrix4x5(matrix) -> null
                    else -> RenderEffect.createColorFilterEffect(
                        ColorMatrixColorFilter(AndroidColorMatrix(matrix)),
                    )
                },
            )
        }

        Box(
            modifier = Modifier
                .size(
                    width = with(density) { fitW.toDp() },
                    height = with(density) { fitH.toDp() },
                )
                .clip(QingShapeTokens.HeroMemoryCard)
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = { ctx ->
                    textureView.also { tv -> exoPlayer.setVideoTextureView(tv) }
                },
                onRelease = { tv ->
                    tv.setRenderEffect(null)
                    exoPlayer.clearVideoTextureView(tv)
                },
                modifier = Modifier
                    .requiredSize(
                        width = with(density) { texW.toDp() },
                        height = with(density) { texH.toDp() },
                    )
                    .graphicsLayer {
                        rotationZ = animatedRotation
                        scaleX = if (flipHorizontal) -1f else 1f
                    },
            )
        }
    }
}

@Composable
private fun VideoEditorControlsPanel(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    Surface(
        shape = QingShapeTokens.SheetTop,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 8.dp, bottom = 6.dp),
        ) {
            AnimatedContent(
                targetState = state.activeTab,
                transitionSpec = {
                    (fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                        slideInVertically(spring(stiffness = Spring.StiffnessMedium)) { it / 12 })
                        .togetherWith(
                            fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                                slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { -it / 12 },
                        )
                },
                label = "video_tab_panel",
            ) { tab ->
            when (tab) {
                VideoEditorTab.TRIM -> VideoTrimTabContent(state, onIntent)
                VideoEditorTab.FILTER -> EditorFilterControls(
                    thumbBitmap = state.timelineThumbnails.getOrNull(
                        state.timelineThumbnails.lastIndex.coerceAtLeast(0) / 2,
                    ),
                    selectedPreset = state.filterPreset,
                    filterIntensity = state.filterIntensity,
                    selectedCategory = state.filterCategory,
                    onCategorySelected = { onIntent(VideoEditorIntent.SelectFilterCategory(it)) },
                    onSelectPreset = { onIntent(VideoEditorIntent.SelectFilterPreset(it)) },
                    onIntensityChange = { onIntent(VideoEditorIntent.SetFilterIntensity(it)) },
                    modifier = Modifier.padding(top = 2.dp),
                )
                VideoEditorTab.ADJUST -> VideoAdjustTabContent(state, onIntent)
            }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                VideoEditorTab.entries.forEach { tab ->
                    val (labelRes, icon) = when (tab) {
                        VideoEditorTab.TRIM -> R.string.video_tab_trim to QingIcons.Trim
                        VideoEditorTab.FILTER -> R.string.editor_tab_filters to QingIcons.Filter
                        VideoEditorTab.ADJUST -> R.string.editor_tab_adjust to QingIcons.Tune
                    }
                    NavigationBarItem(
                        selected = state.activeTab == tab,
                        onClick = {
                            QingEditorHaptics.confirm(view)
                            onIntent(VideoEditorIntent.SelectTab(tab))
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(stringResource(labelRes), maxLines = 1) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoTrimTabContent(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
) {
    val view = LocalView.current
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            FilledIconButton(
                onClick = { onIntent(VideoEditorIntent.TogglePlayPause) },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) QingIcons.Pause else QingIcons.Play,
                    contentDescription = stringResource(
                        if (state.isPlaying) R.string.viewer_pause else R.string.viewer_play,
                    ),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.video_trim_range_label,
                        formatTimestampMs(state.trimStartMs),
                        formatTimestampMs(state.trimEndMs),
                    ),
                    style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Text(
                    text = "${formatTimestampMs(state.currentPositionMs)} / ${formatTimestampMs(state.durationMs)}",
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Surface(
                shape = QingShapeTokens.Pill,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                val speedSuffix = if (abs(state.playbackSpeed - 1f) > 0.01f) {
                    " · ${formatVideoSpeedLabel(state.playbackSpeed)}"
                } else {
                    ""
                }
                Text(
                    text = "${formatTimestampMs(state.effectiveDurationMs)}$speedSuffix",
                    style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    maxLines = 1,
                )
            }
        }

        VideoFilmstripTimeline(
            thumbnails = state.timelineThumbnails,
            durationMs = state.durationMs,
            trimStartMs = state.trimStartMs,
            trimEndMs = state.trimEndMs,
            currentPositionMs = state.currentPositionMs,
            onTrimChanged = { startMs, endMs ->
                onIntent(VideoEditorIntent.UpdateTrimRange(startMs, endMs))
            },
            onSeekTo = { positionMs ->
                onIntent(VideoEditorIntent.SeekTo(positionMs))
            },
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            val speedModified = abs(state.playbackSpeed - 1f) > 0.01f
            FilterChip(
                selected = speedModified,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.CyclePlaybackSpeed)
                },
                leadingIcon = {
                    Icon(
                        imageVector = QingIcons.Speed,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = formatVideoSpeedLabel(state.playbackSpeed),
                        style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                    )
                },
            )

            val rotated = state.rotationDegrees != 0
            FilterChip(
                selected = rotated,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.Rotate90Clockwise)
                },
                leadingIcon = {
                    Icon(
                        imageVector = QingIcons.RotateRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = if (rotated) "${state.rotationDegrees}°" else stringResource(R.string.video_rotate_chip),
                        style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                    )
                },
            )

            FilterChip(
                selected = state.muteAudio,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.SetMuteAudio(!state.muteAudio))
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (state.muteAudio) QingIcons.VolumeOff else QingIcons.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(stringResource(R.string.video_mute_short)) },
            )

            FilterChip(
                selected = state.flipHorizontal,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.ToggleFlipHorizontal)
                },
                leadingIcon = {
                    Icon(
                        imageVector = QingIcons.Flip,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(stringResource(R.string.video_flip_short)) },
            )

            // Single cycling chip keeps the trim row to one thumb-reachable
            // control instead of three separate resolution chips.
            FilterChip(
                selected = state.exportResolution != VideoExportResolution.ORIGINAL,
                onClick = {
                    QingEditorHaptics.tick(view)
                    val next = VideoExportResolution.entries[
                        (state.exportResolution.ordinal + 1) % VideoExportResolution.entries.size
                    ]
                    onIntent(VideoEditorIntent.SelectExportResolution(next))
                },
                label = {
                    Text(
                        stringResource(
                            when (state.exportResolution) {
                                VideoExportResolution.ORIGINAL ->
                                    R.string.video_export_resolution_original
                                VideoExportResolution.FULL_HD_1080P ->
                                    R.string.video_export_resolution_1080p
                                VideoExportResolution.HD_720P ->
                                    R.string.video_export_resolution_720p
                            },
                        ),
                    )
                },
            )

            FilterChip(
                selected = false,
                enabled = !state.isExtractingFrame && !state.isExportingVideo,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.ExtractCurrentFrame)
                },
                leadingIcon = {
                    if (state.isExtractingFrame) {
                        QingMorphingIndicator(modifier = Modifier.size(14.dp))
                    } else {
                        Icon(
                            imageVector = QingIcons.CaptureFrame,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
                label = { Text(stringResource(R.string.video_extract_frame)) },
            )
        }
    }
}

@Composable
private fun VideoAdjustTabContent(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
) {
    val view = LocalView.current
    val kind = state.activeAdjustKind
    val value = videoAdjustmentValue(state.adjustments, kind)
    val range = videoAdjustmentRange(kind)
    val defaultValue = when (kind) {
        VideoAdjustKind.BRIGHTNESS, VideoAdjustKind.WARMTH -> 0f
        VideoAdjustKind.CONTRAST, VideoAdjustKind.SATURATION -> 1f
    }
    val sliderStep = ImageEditorMath.bipolarStepForValue(
        value,
        range.start,
        range.endInclusive,
        defaultValue,
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val pct = (((value - defaultValue) / ((range.endInclusive - range.start) * 0.5f)) * 100f)
                .roundToLong()
                .toInt()
            Text(
                text = if (pct > 0) "+$pct" else "$pct",
                style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(42.dp),
            )
            QingExpressiveSlider(
                value = sliderStep.toFloat(),
                onValueChange = { stepFloat ->
                    val internal = ImageEditorMath.bipolarValueForStep(
                        stepFloat.roundToInt(),
                        range.start,
                        range.endInclusive,
                        defaultValue,
                    )
                    onIntent(VideoEditorIntent.UpdateAdjustmentValue(kind, internal))
                },
                valueRange = -5f..5f,
                steps = 9,
                centerValue = 0f,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            VideoAdjustKind.entries.forEach { itemKind ->
                FilterChip(
                    selected = itemKind == kind,
                    onClick = {
                        QingEditorHaptics.tick(view)
                        onIntent(VideoEditorIntent.SelectAdjustKind(itemKind))
                    },
                    label = { Text(stringResource(videoAdjustLabelRes(itemKind))) },
                )
            }
        }
    }
}

private fun videoAdjustLabelRes(kind: VideoAdjustKind): Int = when (kind) {
    VideoAdjustKind.BRIGHTNESS -> R.string.editor_adj_brightness
    VideoAdjustKind.CONTRAST -> R.string.editor_adj_contrast
    VideoAdjustKind.SATURATION -> R.string.editor_adj_saturation
    VideoAdjustKind.WARMTH -> R.string.editor_adj_warmth
}

private enum class FilmstripDragTarget {
    NONE,
    START_HANDLE,
    END_HANDLE,
    PLAYHEAD,
}

@Composable
private fun VideoFilmstripTimeline(
    thumbnails: List<Bitmap>,
    durationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    currentPositionMs: Long,
    onTrimChanged: (Long, Long) -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val safeDuration = durationMs.coerceAtLeast(1000L)
    val startFraction = (trimStartMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val endFraction = (trimEndMs.toFloat() / safeDuration.toFloat()).coerceIn(startFraction, 1f)
    val playheadFraction = (currentPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    val latestDuration by rememberUpdatedState(safeDuration)
    val latestStartMs by rememberUpdatedState(trimStartMs)
    val latestEndMs by rememberUpdatedState(trimEndMs)
    val latestOnTrimChanged by rememberUpdatedState(onTrimChanged)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val scrimColor = Color.Black.copy(alpha = 0.56f)
    val density = LocalDensity.current
    val handleHitSlopPx = with(density) { 24.dp.toPx() }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var dragTarget by remember { mutableStateOf(FilmstripDragTarget.NONE) }
    val hapticView = LocalView.current
    var lastTickSecond by remember { mutableIntStateOf(-1) }
    var borderLatched by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(QingShapeTokens.ThumbnailChip)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, outlineColor.copy(alpha = 0.4f), QingShapeTokens.ThumbnailChip)
            .onSizeChanged { size ->
                trackWidthPx = size.width.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    val fraction = (tapOffset.x / trackWidthPx).coerceIn(0f, 1f)
                    latestOnSeekTo((fraction * latestDuration).roundToLong())
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        lastTickSecond = ((startOffset.x / trackWidthPx).coerceIn(0f, 1f) * latestDuration / 1000f).toInt()
                        borderLatched = false
                        val startX = (latestStartMs.toFloat() / latestDuration) * trackWidthPx
                        val endX = (latestEndMs.toFloat() / latestDuration) * trackWidthPx
                        val distStart = abs(startOffset.x - startX)
                        val distEnd = abs(startOffset.x - endX)
                        dragTarget = when {
                            distStart <= handleHitSlopPx && distStart <= distEnd -> FilmstripDragTarget.START_HANDLE
                            distEnd <= handleHitSlopPx -> FilmstripDragTarget.END_HANDLE
                            else -> {
                                val fraction = (startOffset.x / trackWidthPx).coerceIn(0f, 1f)
                                latestOnSeekTo((fraction * latestDuration).roundToLong())
                                FilmstripDragTarget.PLAYHEAD
                            }
                        }
                    },
                    onDragEnd = { dragTarget = FilmstripDragTarget.NONE },
                    onDragCancel = { dragTarget = FilmstripDragTarget.NONE },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val fraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        val targetMs = (fraction * latestDuration).roundToLong()
                        val second = (targetMs / 1000L).toInt()
                        if (second != lastTickSecond) {
                            QingEditorHaptics.tick(hapticView)
                            lastTickSecond = second
                        }
                        val atBorder = when (dragTarget) {
                            FilmstripDragTarget.START_HANDLE ->
                                targetMs <= 0L || latestEndMs - targetMs <= 300L
                            FilmstripDragTarget.END_HANDLE ->
                                targetMs >= latestDuration || targetMs - latestStartMs <= 300L
                            else -> false
                        }
                        if (atBorder && !borderLatched) {
                            QingEditorHaptics.border(hapticView)
                            borderLatched = true
                        } else if (!atBorder) {
                            borderLatched = false
                        }
                        when (dragTarget) {
                            FilmstripDragTarget.START_HANDLE -> {
                                latestOnTrimChanged(targetMs, latestEndMs)
                            }
                            FilmstripDragTarget.END_HANDLE -> {
                                latestOnTrimChanged(latestStartMs, targetMs)
                            }
                            FilmstripDragTarget.PLAYHEAD -> {
                                latestOnSeekTo(targetMs)
                            }
                            FilmstripDragTarget.NONE -> Unit
                        }
                    },
                )
            },
    ) {
        if (thumbnails.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxSize()) {
                thumbnails.forEach { bmp ->
                    val frameImage = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = frameImage,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val leftX = startFraction * size.width
            val rightX = endFraction * size.width
            val playX = playheadFraction * size.width

            if (leftX > 0f) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset.Zero,
                    size = Size(leftX, size.height),
                )
            }
            if (rightX < size.width) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(rightX, 0f),
                    size = Size(size.width - rightX, size.height),
                )
            }

            val borderStroke = 2.5.dp.toPx()
            val selWidth = (rightX - leftX).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(leftX, borderStroke * 0.5f),
                size = Size(selWidth, size.height - borderStroke),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                style = Stroke(width = borderStroke),
            )

            val handleW = 12.dp.toPx()
            val handleRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            val leftHandleX = leftX.coerceIn(0f, size.width - handleW)
            val rightHandleX = (rightX - handleW).coerceIn(0f, size.width - handleW)

            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(leftHandleX, 0f),
                size = Size(handleW, size.height),
                cornerRadius = handleRadius,
            )
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(rightHandleX, 0f),
                size = Size(handleW, size.height),
                cornerRadius = handleRadius,
            )

            val gripW = 2.dp.toPx()
            val gripH = 16.dp.toPx()
            val gripY = (size.height - gripH) * 0.5f
            drawRoundRect(
                color = onPrimaryColor,
                topLeft = Offset(leftHandleX + (handleW - gripW) * 0.5f, gripY),
                size = Size(gripW, gripH),
                cornerRadius = CornerRadius(gripW, gripW),
            )
            drawRoundRect(
                color = onPrimaryColor,
                topLeft = Offset(rightHandleX + (handleW - gripW) * 0.5f, gripY),
                size = Size(gripW, gripH),
                cornerRadius = CornerRadius(gripW, gripW),
            )

            val needleW = 2.5.dp.toPx()
            val clampedPlayX = playX.coerceIn(needleW, size.width - needleW)
            drawLine(
                color = Color.Black.copy(alpha = 0.45f),
                start = Offset(clampedPlayX, 0f),
                end = Offset(clampedPlayX, size.height),
                strokeWidth = needleW + 2.dp.toPx(),
            )
            drawLine(
                color = Color.White,
                start = Offset(clampedPlayX, 0f),
                end = Offset(clampedPlayX, size.height),
                strokeWidth = needleW,
            )
        }
    }
}

private fun formatTimestampMs(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val tenths = (safe % 1000L) / 100L
    return String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
}
