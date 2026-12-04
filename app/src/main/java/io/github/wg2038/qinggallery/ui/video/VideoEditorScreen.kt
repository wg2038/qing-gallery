package io.github.wg2038.qinggallery.ui.video

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn as AndroidxOptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.ui.components.SingleMediaPickerSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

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

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(state.selectedMedia?.contentUri) {
        val uriStr = state.selectedMedia?.contentUri ?: return@LaunchedEffect
        exoPlayer.setMediaItem(Media3Item.fromUri(Uri.parse(uriStr)))
        exoPlayer.prepare()
    }

    LaunchedEffect(state.muteAudio) {
        exoPlayer.volume = if (state.muteAudio) 0f else 1f
    }

    LaunchedEffect(exoPlayer, state.trimStartMs, state.trimEndMs) {
        while (isActive) {
            val dur = exoPlayer.duration
            if (dur > 0L) viewModel.onIntent(VideoEditorIntent.UpdateDurationIfUnknown(dur))
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (exoPlayer.isPlaying && state.trimEndMs > state.trimStartMs && pos >= state.trimEndMs) {
                exoPlayer.seekTo(state.trimStartMs)
            }
            viewModel.onIntent(VideoEditorIntent.UpdatePlaybackPosition(pos, exoPlayer.isPlaying))
            delay(80L)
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
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.video_editor_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    FilledTonalButton(
                        enabled = state.selectedMedia != null && !state.isExtractingFrame && !state.isExportingVideo,
                        onClick = { viewModel.onIntent(VideoEditorIntent.ExtractCurrentFrame) },
                    ) {
                        if (state.isExtractingFrame) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(QingIcons.CaptureFrame, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.video_extract_frame))
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        enabled = state.selectedMedia != null && state.durationMs > 0L && !state.isExportingVideo,
                        onClick = { viewModel.onIntent(VideoEditorIntent.ExportTrimmedVideo) },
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
                VideoTrimControlsPanel(
                    state = state,
                    onIntent = viewModel::onIntent,
                    modifier = Modifier.navigationBarsPadding(),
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
                    FilledTonalButton(onClick = { viewModel.onIntent(VideoEditorIntent.OpenMediaPicker) }) {
                        Icon(QingIcons.VideoCam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.toolbox_choose_video))
                    }
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp)
                        .clip(QingShapeTokens.HeroMemoryCard),
                )

                if (state.isExportingVideo) {
                    Surface(
                        shape = QingShapeTokens.AlbumCard,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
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
                            LinearProgressIndicator(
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
private fun VideoTrimControlsPanel(
    state: VideoEditorUiState,
    onIntent: (VideoEditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = state.durationMs.coerceAtLeast(1000L).toFloat()
    Surface(
        shape = QingShapeTokens.SheetTop,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledIconButton(onClick = { onIntent(VideoEditorIntent.TogglePlayPause) }) {
                    Icon(
                        imageVector = if (state.isPlaying) QingIcons.Pause else QingIcons.Play,
                        contentDescription = null,
                    )
                }
                Text(
                    text = formatTimestampMs(state.currentPositionMs),
                    style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                )
                Slider(
                    value = state.currentPositionMs.toFloat().coerceIn(0f, total),
                    onValueChange = { onIntent(VideoEditorIntent.SeekTo(it.toLong())) },
                    valueRange = 0f..total,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatTimestampMs(state.durationMs),
                    style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            R.string.video_trim_range_label,
                            formatTimestampMs(state.trimStartMs),
                            formatTimestampMs(state.trimEndMs),
                        ),
                        style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = formatTimestampMs(state.trimmedDurationMs),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RangeSlider(
                    value = state.trimStartMs.toFloat().coerceIn(0f, total)..state.trimEndMs.toFloat().coerceIn(0f, total),
                    onValueChange = { range ->
                        onIntent(VideoEditorIntent.UpdateTrimRange(range.start.toLong(), range.endInclusive.toLong()))
                    },
                    valueRange = 0f..total,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (state.muteAudio) QingIcons.VolumeOff else QingIcons.VolumeUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.video_mute_export),
                        style = MaterialTheme.typography.titleSmall.emphasized(),
                    )
                }
                Switch(
                    checked = state.muteAudio,
                    onCheckedChange = { onIntent(VideoEditorIntent.SetMuteAudio(it)) },
                )
            }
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
