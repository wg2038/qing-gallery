@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.video

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.view.TextureView
import androidx.annotation.OptIn as AndroidxOptIn
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingEditorHaptics
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveSlider
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveToggleChip
import io.github.wg2038.qinggallery.core.designsystem.component.rememberStageGestureSafePadding
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.CropHandle
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import io.github.wg2038.qinggallery.domain.usecase.OpticalShader
import io.github.wg2038.qinggallery.ui.components.SingleMediaPickerSheet
import io.github.wg2038.qinggallery.ui.editor.EditorCompareButton
import io.github.wg2038.qinggallery.ui.editor.detectNearestCropHandle
import io.github.wg2038.qinggallery.ui.editor.drawCropOverlay
import io.github.wg2038.qinggallery.ui.editor.EditorFilterControls
import io.github.wg2038.qinggallery.ui.editor.EditorFilterIntensityPill
import io.github.wg2038.qinggallery.ui.editor.EditorTopBarActionGroup
import io.github.wg2038.qinggallery.ui.viewer.components.newGalleryExoPlayer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@AndroidxOptIn(UnstableApi::class)
@Composable
fun VideoEditorScreen(
    viewModel: VideoEditorViewModel,
    onNavigateBack: () -> Unit,
    onExportedExit: () -> Unit,
) {
    VideoEditorScreen(
        viewModel = viewModel,
        onNavigateBack = onNavigateBack,
        onExportedExit = onExportedExit,
        playerFactory = ::newGalleryExoPlayer,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@AndroidxOptIn(UnstableApi::class)
@Composable
internal fun VideoEditorScreen(
    viewModel: VideoEditorViewModel,
    onNavigateBack: () -> Unit,
    onExportedExit: () -> Unit,
    playerFactory: (android.content.Context) -> ExoPlayer,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showCancelExportConfirm by remember { mutableStateOf(false) }
    // One exit gate for the toolbar arrow and system back: an in-flight export asks before it is
    // cancelled, unsaved edits ask before they are dropped, a clean session leaves immediately.
    val requestExit: () -> Unit = {
        when {
            state.isExportingVideo -> showCancelExportConfirm = true
            state.hasAnyEdits -> showDiscardConfirm = true
            else -> onNavigateBack()
        }
    }
    // Only intercept when an export is running or edits would be lost so clean sessions let
    // NavHost drive the predictive back transition directly onto the viewer underneath.
    BackHandler(
        enabled = !state.showMediaPicker && (state.isExportingVideo || state.hasAnyEdits),
    ) {
        requestExit()
    }

    val selectedMedia = state.selectedMedia
    var videoWidth by remember {
        mutableFloatStateOf((selectedMedia?.width?.takeIf { it > 0 } ?: 16).toFloat())
    }
    var videoHeight by remember {
        mutableFloatStateOf((selectedMedia?.height?.takeIf { it > 0 } ?: 9).toFloat())
    }
    var unappliedRotationDegrees by remember { mutableIntStateOf(0) }

    val exoPlayer = remember {
        playerFactory(context).apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    // Trim bounds are read through updated-state delegates so dragging a trim
    // handle does not tear down and restart the player listener or polling
    // coroutine on every state change.
    val latestTrimStartMs by rememberUpdatedState(state.trimStartMs)
    val latestTrimEndMs by rememberUpdatedState(state.trimEndMs)
    val latestSelectedMediaId by rememberUpdatedState(state.selectedMedia?.id)

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val correctedW = videoSize.width * videoSize.pixelWidthHeightRatio
                    val rawH = videoSize.height.toFloat()
                    val swapped = (videoSize.unappliedRotationDegrees % 180) != 0
                    val resolvedW = if (swapped) rawH else correctedW
                    val resolvedH = if (swapped) correctedW else rawH
                    videoWidth = resolvedW
                    videoHeight = resolvedH
                    unappliedRotationDegrees = videoSize.unappliedRotationDegrees
                    viewModel.onIntent(
                        VideoEditorIntent.UpdateVideoDimensions(
                            width = resolvedW.roundToInt(),
                            height = resolvedH.roundToInt(),
                        ),
                    )
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && latestTrimStartMs > 0L) {
                    exoPlayer.seekTo(latestTrimStartMs)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                viewModel.onIntent(
                    VideoEditorIntent.UpdatePlaybackPosition(
                        positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                        playing = false,
                    ),
                )
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(resources.getString(R.string.video_playback_error))
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
                viewModel.onIntent(
                    VideoEditorIntent.UpdatePlaybackPosition(
                        exoPlayer.currentPosition.coerceAtLeast(0L),
                        playing = false,
                    ),
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.selectedMedia?.contentUri, state.isExportingVideo) {
        val media = state.selectedMedia ?: return@LaunchedEffect
        if (state.isExportingVideo) {
            // Free the preview MediaCodec decoder and ExoPlayer buffers while Transformer
            // runs so both pipelines never compete for RAM or hardware decoder instances.
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            return@LaunchedEffect
        }
        val isDifferentMedia = exoPlayer.currentMediaItem?.mediaId != media.id.toString()
        val alreadyLoaded = !isDifferentMedia &&
            exoPlayer.playbackState != Player.STATE_IDLE
        if (!alreadyLoaded) {
            if (isDifferentMedia || videoWidth <= 0f || videoHeight <= 0f) {
                videoWidth = (media.width.takeIf { it > 0 } ?: 16).toFloat()
                videoHeight = (media.height.takeIf { it > 0 } ?: 9).toFloat()
                unappliedRotationDegrees = 0
            }
            exoPlayer.setMediaItem(
                Media3Item.Builder()
                    .setMediaId(media.id.toString())
                    .setUri(media.contentUri.toUri())
                    .build(),
            )
            exoPlayer.prepare()
            if (state.currentPositionMs > 0L) {
                exoPlayer.seekTo(state.currentPositionMs)
            }
        }
    }

    LaunchedEffect(state.showMediaPicker) {
        if (state.showMediaPicker) {
            exoPlayer.pause()
            viewModel.onIntent(
                VideoEditorIntent.UpdatePlaybackPosition(
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    playing = false,
                ),
            )
        }
    }

    LaunchedEffect(state.isExtractingFrame) {
        if (state.isExtractingFrame) {
            exoPlayer.pause()
            viewModel.onIntent(
                VideoEditorIntent.UpdatePlaybackPosition(
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    playing = false,
                ),
            )
        }
    }

    LaunchedEffect(state.muteAudio) {
        exoPlayer.volume = if (state.muteAudio) 0f else 1f
    }

    LaunchedEffect(state.playbackSpeed) {
        exoPlayer.setPlaybackSpeed(state.playbackSpeed)
    }

    LaunchedEffect(exoPlayer) {
        var lastPushedPositionMs = -1L
        var lastPushedIsPlaying = false
        while (isActive) {
            // Only the currently selected item, once actually ready, may lock
            // in duration/position: a stale player item left over from the
            // previous media must not overwrite the new media's state.
            val isCurrentItemReady =
                exoPlayer.currentMediaItem?.mediaId == latestSelectedMediaId?.toString() &&
                    exoPlayer.playbackState == Player.STATE_READY
            val dur = exoPlayer.duration
            if (isCurrentItemReady && dur > 0L) {
                viewModel.onIntent(VideoEditorIntent.UpdateDurationIfUnknown(dur))
            }
            val rawPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val playing = exoPlayer.isPlaying
            val trimStartMs = latestTrimStartMs
            val trimEndMs = latestTrimEndMs
            val pos = if (playing && trimEndMs > trimStartMs && (rawPos >= trimEndMs || rawPos < trimStartMs)) {
                exoPlayer.seekTo(trimStartMs)
                trimStartMs
            } else {
                rawPos
            }
            // While paused the position cannot move on its own: skip the
            // redundant 80ms state pushes and poll slower until playback or
            // a seek changes something.
            if (isCurrentItemReady &&
                (playing || pos != lastPushedPositionMs || playing != lastPushedIsPlaying)
            ) {
                viewModel.onIntent(VideoEditorIntent.UpdatePlaybackPosition(pos, playing))
                lastPushedPositionMs = pos
                lastPushedIsPlaying = playing
            }
            delay(if (playing) 80L else 250L)
        }
    }

    val latestOnExportedExit by rememberUpdatedState(onExportedExit)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is VideoEditorEffect.SeekPlayerTo -> exoPlayer.seekTo(effect.positionMs)
                is VideoEditorEffect.SetPlayerPlaying -> {
                    if (effect.play) {
                        if (exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.currentMediaItem != null) {
                            exoPlayer.prepare()
                        }
                        exoPlayer.play()
                    } else {
                        exoPlayer.pause()
                    }
                }
                is VideoEditorEffect.ShowMessage -> {
                    // showSnackbar suspends until dismissed; run it in a child
                    // coroutine so later seek/play effects are not blocked behind it.
                    launch { snackbarHostState.showSnackbar(resources.getString(effect.messageRes)) }
                }
                VideoEditorEffect.VideoExportedExit -> latestOnExportedExit()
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
                        // Hidden while exporting: reset must not mutate state underneath the
                        // running Transformer (its confirm dialog still guards every other tap).
                        visible = state.hasAnyEdits && !state.isExportingVideo,
                        showUndoRedo = false,
                        undoEnabled = false,
                        redoEnabled = false,
                        onUndo = {},
                        onRedo = {},
                        onReset = { viewModel.onIntent(VideoEditorIntent.ResetAllEdits) },
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = requestExit,
                        enabled = !state.isExportingVideo,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    Button(
                        enabled = state.selectedMedia != null &&
                            state.durationMs > 0L &&
                            !state.isExportingVideo &&
                            state.hasAnyEdits,
                        onClick = { viewModel.onIntent(VideoEditorIntent.ExportTrimmedVideo) },
                        shape = QingShapeTokens.Pill,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .padding(end = 8.dp),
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
            if (state.isLoading) {
                // Initial media row still resolving: leave the stage empty so the paused viewer
                // frame underneath shows through the entry fade instead of flashing the
                // pick-a-video prompt for a few frames.
                Box(modifier = Modifier.fillMaxSize())
            } else if (state.selectedMedia == null) {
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
                val stagePadding = rememberStageGestureSafePadding()
                RotatedVideoStagePreview(
                    exoPlayer = exoPlayer,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    unappliedRotationDegrees = unappliedRotationDegrees,
                    rotationQuarterTurns = state.rotationQuarterTurns,
                    flipHorizontal = state.flipHorizontal,
                    cropRect = state.cropRect,
                    activeTab = state.activeTab,
                    onCropDrag = { handle, dxFraction, dyFraction ->
                        viewModel.onIntent(
                            VideoEditorIntent.UpdateCropDrag(handle, dxFraction, dyFraction),
                        )
                    },
                    previewColorMatrix4x5 = state.previewColorMatrix4x5,
                    previewOpticalSpec = state.previewOpticalSpec,
                    comparePillVisible = state.hasVisualEdits && !state.isExportingVideo,
                    isComparingOriginal = state.isComparingOriginal,
                    onCompareChanged = { active ->
                        viewModel.onIntent(VideoEditorIntent.SetComparingOriginal(active))
                    },
                    onTogglePlayPause = { viewModel.onIntent(VideoEditorIntent.TogglePlayPause) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(stagePadding),
                )
            }

            EditorFilterIntensityPill(
                visible = state.selectedMedia != null &&
                    state.activeTab == VideoEditorTab.FILTER &&
                    state.filterPreset != EditorFilterPreset.ORIGINAL &&
                    !state.isComparingOriginal &&
                    !state.isExportingVideo,
                filterIntensity = state.filterIntensity,
                onIntensityChange = { intensity ->
                    viewModel.onIntent(VideoEditorIntent.SetFilterIntensity(intensity))
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }
    }

    // Full-screen export lock, stacked above the whole Scaffold (top bar and bottom panel
    // included): the scrim swallows every touch except the compact progress card's cancel action,
    // so nothing underneath can be tapped or dragged while the Transformer is running.
    AnimatedVisibility(
        visible = state.isExportingVideo,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 2 },
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 2 },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                    .exportInputBlocker(),
            )
            Surface(
                shape = QingShapeTokens.AlbumCard,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shadowElevation = 2.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
                    .widthIn(max = 320.dp)
                    .fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.video_exporting_progress,
                                state.exportProgressPercent,
                            ),
                            style = MaterialTheme.typography.titleSmall.emphasized().tabularNumbers(),
                            maxLines = 1,
                        )
                        TextButton(
                            onClick = { viewModel.onIntent(VideoEditorIntent.CancelExport) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                    LinearWavyProgressIndicator(
                        progress = { state.exportProgressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.editor_exit_title)) },
            text = { Text(stringResource(R.string.editor_exit_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        onNavigateBack()
                    },
                ) {
                    Text(stringResource(R.string.editor_exit_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCancelExportConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelExportConfirm = false },
            title = { Text(stringResource(R.string.video_cancel_export_title)) },
            text = { Text(stringResource(R.string.video_cancel_export_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCancelExportConfirm = false
                        viewModel.onIntent(VideoEditorIntent.CancelExport)
                    },
                ) {
                    Text(stringResource(R.string.video_cancel_export_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelExportConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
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
    unappliedRotationDegrees: Int,
    rotationQuarterTurns: Int,
    flipHorizontal: Boolean,
    cropRect: NormalizedCropRect,
    activeTab: VideoEditorTab,
    onCropDrag: (CropHandle, Float, Float) -> Unit,
    previewColorMatrix4x5: FloatArray?,
    previewOpticalSpec: EditorFilterSpec?,
    comparePillVisible: Boolean,
    isComparingOriginal: Boolean,
    onCompareChanged: (Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    // Track the live TextureView created by AndroidView(factory = ...) and clear
    // it in onRelease so a released view is never reused across recompositions.
    var textureView by remember { mutableStateOf<EditorRotatedTextureView?>(null) }
    // The state derives a fresh FloatArray per read; key on its content so a
    // playback-position recomposition does not re-apply the same effect.
    val stableMatrix = remember(previewColorMatrix4x5?.contentHashCode()) {
        previewColorMatrix4x5
    }
    // Holding compare must show the untouched original: not just the cleared colour matrix, but
    // also the original orientation and mirroring, so the frame geometry matches too.
    val effectiveRotationQuarterTurns = if (isComparingOriginal) 0 else rotationQuarterTurns
    val effectiveFlipHorizontal = !isComparingOriginal && flipHorizontal
    val animatedRotation by animateFloatAsState(
        targetValue = effectiveRotationQuarterTurns * 90f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "video_editor_rotation",
    )

    BoxWithConstraints(
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onTogglePlayPause,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val maxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val maxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val isRotated = (effectiveRotationQuarterTurns % 2) != 0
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
        // Crop preview: outside the CROP tab the stage viewport itself shrinks to the crop
        // rect and the full frame is translated so that rect fills it at fitted scale.
        // Inside the CROP tab (or while comparing) the full frame stays put and the tab shows
        // the interactive overlay instead.
        val previewCrop = if (isComparingOriginal || activeTab == VideoEditorTab.CROP) {
            null
        } else {
            cropRect.takeUnless { it.isFullFrame }
        }
        val viewportW = fitW * (previewCrop?.width ?: 1f)
        val viewportH = fitH * (previewCrop?.height ?: 1f)

        // When cropped, apply the optical/vignette RenderEffect on the clipped viewport container
        // (sized viewportW x viewportH) so the vignette stays centered on the cropped output,
        // matching Transformer export and frame extraction. When uncropped, keep it directly on
        // the TextureView.
        val croppedComposeEffect = remember(previewCrop, stableMatrix, previewOpticalSpec, viewportW, viewportH) {
            val matrix = stableMatrix
            if (previewCrop == null || matrix == null) {
                null
            } else {
                when {
                    previewOpticalSpec != null -> OpticalShader.createPreviewRenderEffect(
                        matrix,
                        previewOpticalSpec,
                        viewportW,
                        viewportH,
                    ).asComposeRenderEffect()
                    ImageEditorMath.isIdentityColorMatrix4x5(matrix) -> null
                    else -> RenderEffect.createColorFilterEffect(
                        ColorMatrixColorFilter(AndroidColorMatrix(matrix)),
                    ).asComposeRenderEffect()
                }
            }
        }

        LaunchedEffect(textureView, previewCrop, stableMatrix, previewOpticalSpec, texW, texH) {
            val tv = textureView ?: return@LaunchedEffect
            val matrix = stableMatrix
            tv.setRenderEffect(
                when {
                    previewCrop != null || matrix == null -> null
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
            modifier = Modifier.size(
                width = with(density) { viewportW.toDp() },
                height = with(density) { viewportH.toDp() },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clipToBounds()
                    .background(Color.Black)
                    .graphicsLayer {
                        renderEffect = croppedComposeEffect
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .requiredSize(
                            width = with(density) { fitW.toDp() },
                            height = with(density) { fitH.toDp() },
                        )
                        .then(
                            if (previewCrop != null) {
                                Modifier.graphicsLayer {
                                    translationX =
                                        fitW * (1f - previewCrop.width) / 2f - fitW * previewCrop.left
                                    translationY =
                                        fitH * (1f - previewCrop.height) / 2f - fitH * previewCrop.top
                                }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { viewContext ->
                            EditorRotatedTextureView(viewContext).also { tv ->
                                tv.unappliedRotation = unappliedRotationDegrees
                                exoPlayer.setVideoTextureView(tv)
                                textureView = tv
                            }
                        },
                        update = { tv ->
                            tv.unappliedRotation = unappliedRotationDegrees
                        },
                        onRelease = { tv ->
                            tv.setRenderEffect(null)
                            exoPlayer.clearVideoTextureView(tv)
                            if (textureView === tv) {
                                textureView = null
                            }
                        },
                        modifier = Modifier
                            .requiredSize(
                                width = with(density) { texW.toDp() },
                                height = with(density) { texH.toDp() },
                            )
                            .graphicsLayer {
                                rotationZ = animatedRotation
                                scaleX = if (effectiveFlipHorizontal) -1f else 1f
                            },
                    )
                }
            }

            AnimatedVisibility(
                visible = !isComparingOriginal && activeTab == VideoEditorTab.CROP,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                modifier = Modifier.matchParentSize(),
            ) {
                VideoCropOverlayCanvas(
                    cropRect = cropRect,
                    fitWidthPx = fitW,
                    fitHeightPx = fitH,
                    onCropDrag = onCropDrag,
                )
            }
        }

        // Shared icon-only compare button anchored to the fixed stage viewport (see
        // EditorCompareButton): rotation/filter changes resize the fitted frame, and the button
        // must not move with it while held.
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

/**
 * Interactive crop overlay for the CROP tab, reusing the image editor's handle detection and
 * drawing so corners, edges and move behave identically across both editors.
 */
@Composable
private fun VideoCropOverlayCanvas(
    cropRect: NormalizedCropRect,
    fitWidthPx: Float,
    fitHeightPx: Float,
    onCropDrag: (CropHandle, Float, Float) -> Unit,
) {
    var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
    val latestCropRect by rememberUpdatedState(cropRect)
    val latestOnCropDrag by rememberUpdatedState(onCropDrag)
    val primaryColor = MaterialTheme.colorScheme.primary
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(fitWidthPx, fitHeightPx) {
                detectDragGestures(
                    onDragStart = { start ->
                        activeHandle = detectNearestCropHandle(
                            point = start,
                            width = fitWidthPx,
                            height = fitHeightPx,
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
                            dragAmount.x / fitWidthPx,
                            dragAmount.y / fitHeightPx,
                        )
                    },
                )
            },
    ) {
        drawCropOverlay(cropRect, primaryColor)
    }
}

/**
 * [TextureView] that applies the stream's unapplied rotation itself (mirrors
 * TouchPassthroughTextureView in ViewerVideoPlayer), so portrait phone clips
 * are not shown sideways in the editor.
 */
private class EditorRotatedTextureView(context: android.content.Context) : TextureView(context) {
    var unappliedRotation: Int = 0
        set(value) {
            if (field != value) {
                field = value
                applyRotationTransform()
            }
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyRotationTransform()
    }

    private fun applyRotationTransform() {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        val matrix = Matrix()
        if (viewWidth > 0f && viewHeight > 0f && unappliedRotation != 0) {
            val pivotX = viewWidth / 2f
            val pivotY = viewHeight / 2f
            matrix.postRotate(unappliedRotation.toFloat(), pivotX, pivotY)
            val originalRect = RectF(0f, 0f, viewWidth, viewHeight)
            val rotatedRect = RectF()
            matrix.mapRect(rotatedRect, originalRect)
            if (rotatedRect.width() > 0f && rotatedRect.height() > 0f) {
                matrix.postScale(
                    viewWidth / rotatedRect.width(),
                    viewHeight / rotatedRect.height(),
                    pivotX,
                    pivotY,
                )
            }
        }
        setTransform(matrix)
    }
}

/** Swallows every touch that lands on the export scrim so the locked editor underneath stays inert. */
private fun Modifier.exportInputBlocker(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

private val VIDEO_EDITOR_DECK_HEIGHT = 156.dp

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
            // Fixed deck height prevents innerPadding changes and video stage jumps across tabs.
            // Bottom-aligned so every tab's primary chip strip rests right above the navigation bar
            // instead of floating mid-deck with dead space underneath.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(VIDEO_EDITOR_DECK_HEIGHT)
                    .padding(bottom = 4.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                AnimatedContent(
                    targetState = state.activeTab,
                    // Fade-through handoff: outgoing panel clears before the incoming one fades in.
                    transitionSpec = {
                        fadeIn(QingMotionTokens.panelFadeIn())
                            .togetherWith(fadeOut(QingMotionTokens.panelFadeOut()))
                    },
                    label = "video_tab_panel",
                ) { tab ->
                    when (tab) {
                        VideoEditorTab.TRIM -> VideoTrimTabContent(state, onIntent)
                        VideoEditorTab.CROP -> VideoCropTabContent(state, onIntent)
                        VideoEditorTab.FILTER -> Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            VideoPlaybackScrubRow(
                                state = state,
                                onIntent = onIntent,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            EditorFilterControls(
                                thumbBitmap = state.timelineThumbnails.getOrNull(
                                    state.timelineThumbnails.lastIndex.coerceAtLeast(0) / 2,
                                ),
                                selectedPreset = state.filterPreset,
                                onSelectPreset = { onIntent(VideoEditorIntent.SelectFilterPreset(it)) },
                            )
                        }
                        VideoEditorTab.ADJUST -> VideoAdjustTabContent(state, onIntent)
                    }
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
                        VideoEditorTab.CROP -> R.string.editor_tab_crop to QingIcons.Crop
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

/**
 * Crop tab: playback scrub row (matching Filter/Adjust so users can check moving subjects against
 * the crop frame), geometry chips (rotate/mirror), and the aspect preset strip.
 */
@Composable
private fun VideoCropTabContent(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
) {
    val view = LocalView.current
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        VideoPlaybackScrubRow(state = state, onIntent = onIntent)

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            val rotated = state.rotationDegrees != 0
            QingExpressiveToggleChip(
                selected = rotated,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.Rotate90Clockwise)
                },
                leadingIcon = QingIcons.RotateRight,
                label = if (rotated) "${state.rotationDegrees}°" else stringResource(R.string.video_rotate_chip),
            )
            QingExpressiveToggleChip(
                selected = state.flipHorizontal,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.ToggleFlipHorizontal)
                },
                leadingIcon = QingIcons.Flip,
                label = stringResource(R.string.video_flip_short),
            )
        }

        val activePreset = state.cropAspect
        val displayPresets = listOf(
            CropAspectPreset.FREE,
            CropAspectPreset.ORIGINAL,
            CropAspectPreset.SQUARE_1_1,
            if (activePreset == CropAspectPreset.RATIO_3_4) CropAspectPreset.RATIO_3_4 else CropAspectPreset.RATIO_4_3,
            if (activePreset == CropAspectPreset.RATIO_2_3) CropAspectPreset.RATIO_2_3 else CropAspectPreset.RATIO_3_2,
            if (activePreset == CropAspectPreset.RATIO_9_16) CropAspectPreset.RATIO_9_16 else CropAspectPreset.RATIO_16_9,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
            ) {
                displayPresets.forEach { preset ->
                    val labelRes = when (preset) {
                        CropAspectPreset.FREE -> R.string.editor_aspect_free
                        CropAspectPreset.ORIGINAL -> R.string.editor_aspect_original
                        CropAspectPreset.SQUARE_1_1 -> R.string.editor_aspect_1_1
                        CropAspectPreset.RATIO_4_3 -> R.string.editor_aspect_4_3
                        CropAspectPreset.RATIO_3_4 -> R.string.editor_aspect_3_4
                        CropAspectPreset.RATIO_3_2 -> R.string.editor_aspect_3_2
                        CropAspectPreset.RATIO_2_3 -> R.string.editor_aspect_2_3
                        CropAspectPreset.RATIO_16_9 -> R.string.editor_aspect_16_9
                        CropAspectPreset.RATIO_9_16 -> R.string.editor_aspect_9_16
                    }
                    val presetRequester = remember(preset) { BringIntoViewRequester() }
                    val isPresetSelected = activePreset == preset
                    LaunchedEffect(isPresetSelected) {
                        if (isPresetSelected) presetRequester.bringIntoView()
                    }
                    QingExpressiveToggleChip(
                        selected = isPresetSelected,
                        onClick = {
                            QingEditorHaptics.tick(view)
                            onIntent(VideoEditorIntent.SelectCropPreset(preset))
                        },
                        label = stringResource(labelRes),
                        modifier = Modifier.bringIntoViewRequester(presetRequester),
                    )
                }
            }
            AnimatedVisibility(visible = activePreset.ratio != null) {
                val resolvedRatio = activePreset.resolveRatio(state.displayAspect) ?: 1f
                FilledTonalIconButton(
                    onClick = { onIntent(VideoEditorIntent.SwapCropAspect) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (resolvedRatio >= 1f) QingIcons.CropPortrait else QingIcons.CropLandscape,
                        contentDescription = stringResource(R.string.editor_swap_aspect),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Compact play/pause + position scrub for the filter/adjust tabs, where the filmstrip timeline
 * is not mounted: lets the user park on different frames to judge colour changes while paused.
 * The scrub position is held locally while dragging so the 80-250ms position poller cannot make
 * the thumb snap back between seek acknowledgements.
 */
@Composable
private fun VideoPlaybackScrubRow(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scrubPositionMs by remember { mutableStateOf<Long?>(null) }
    val displayedPositionMs = scrubPositionMs ?: state.currentPositionMs
    LaunchedEffect(state.currentPositionMs, state.isPlaying) {
        val scrub = scrubPositionMs ?: return@LaunchedEffect
        if (state.isPlaying || abs(state.currentPositionMs - scrub) <= 500L) {
            scrubPositionMs = null
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth(),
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
        QingExpressiveSlider(
            value = displayedPositionMs.toFloat(),
            onValueChange = { rawMs ->
                val targetMs = rawMs.roundToLong().coerceIn(0L, state.durationMs.coerceAtLeast(0L))
                scrubPositionMs = targetMs
                onIntent(VideoEditorIntent.SeekTo(targetMs))
            },
            valueRange = 0f..state.durationMs.coerceAtLeast(1L).toFloat(),
            enabled = state.durationMs > 0L,
            hapticsEnabled = false,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${formatTimestampMs(displayedPositionMs)} / ${formatTimestampMs(state.durationMs)}",
            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun VideoTrimTabContent(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
) {
    val view = LocalView.current
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
            QingExpressiveToggleChip(
                selected = speedModified,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.CyclePlaybackSpeed)
                },
                leadingIcon = QingIcons.Speed,
                label = formatVideoSpeedLabel(state.playbackSpeed),
            )

            val rotated = state.rotationDegrees != 0
            QingExpressiveToggleChip(
                selected = rotated,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.Rotate90Clockwise)
                },
                leadingIcon = QingIcons.RotateRight,
                label = if (rotated) "${state.rotationDegrees}°" else stringResource(R.string.video_rotate_chip),
            )

            QingExpressiveToggleChip(
                selected = state.muteAudio,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.SetMuteAudio(!state.muteAudio))
                },
                leadingIcon = if (state.muteAudio) QingIcons.VolumeOff else QingIcons.VolumeUp,
                label = stringResource(R.string.video_mute_short),
            )

            QingExpressiveToggleChip(
                selected = state.flipHorizontal,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.ToggleFlipHorizontal)
                },
                leadingIcon = QingIcons.Flip,
                label = stringResource(R.string.video_flip_short),
            )

            // Single cycling chip keeps the trim row to one thumb-reachable
            // control instead of three separate resolution chips.
            QingExpressiveToggleChip(
                selected = state.exportResolution != VideoExportResolution.ORIGINAL,
                onClick = {
                    QingEditorHaptics.tick(view)
                    val next = VideoExportResolution.entries[
                        (state.exportResolution.ordinal + 1) % VideoExportResolution.entries.size
                    ]
                    onIntent(VideoEditorIntent.SelectExportResolution(next))
                },
                label = stringResource(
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

            QingExpressiveToggleChip(
                selected = false,
                enabled = !state.isExtractingFrame && !state.isExportingVideo,
                onClick = {
                    QingEditorHaptics.confirm(view)
                    onIntent(VideoEditorIntent.ExtractCurrentFrame)
                },
                leadingIcon = QingIcons.CaptureFrame,
                label = stringResource(R.string.video_extract_frame),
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
        VideoPlaybackScrubRow(state = state, onIntent = onIntent)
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
                modifier = Modifier.width(44.dp),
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
                val itemRequester = remember(itemKind) { BringIntoViewRequester() }
                val isItemSelected = itemKind == kind
                LaunchedEffect(isItemSelected) {
                    if (isItemSelected) itemRequester.bringIntoView()
                }
                QingExpressiveToggleChip(
                    selected = isItemSelected,
                    onClick = {
                        QingEditorHaptics.tick(view)
                        onIntent(VideoEditorIntent.SelectAdjustKind(itemKind))
                    },
                    label = stringResource(videoAdjustLabelRes(itemKind)),
                    showModifiedDot = abs(
                        videoAdjustmentValue(state.adjustments, itemKind) -
                            videoAdjustmentValue(EditorAdjustments(), itemKind),
                    ) > 0.001f,
                    modifier = Modifier.bringIntoViewRequester(itemRequester),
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

// Mirrors FILMSTRIP_FRAME_COUNT in VideoEditorViewModel: the strip always lays out this many
// equal slots, and extracted frames fill them left-to-right as they arrive.
private const val VIDEO_FILMSTRIP_FRAME_COUNT = 8

private enum class FilmstripDragTarget {
    NONE,
    START_HANDLE,
    END_HANDLE,
    PLAYHEAD,
}

@Composable
private fun VideoFilmstripTimeline(
    thumbnails: List<Bitmap>,
    expectedFrameCount: Int = VIDEO_FILMSTRIP_FRAME_COUNT,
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
            .systemGestureExclusion()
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
        // Fixed-slot row: frames publish incrementally, so each arrived frame takes its own
        // 1/N slot from the left instead of stretching across the whole strip and re-splitting
        // on every append. Remaining slots stay as the container background until filled.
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
            repeat((expectedFrameCount - thumbnails.size).coerceAtLeast(0)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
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
