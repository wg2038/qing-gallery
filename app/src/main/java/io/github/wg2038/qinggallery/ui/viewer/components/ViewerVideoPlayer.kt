package io.github.wg2038.qinggallery.ui.viewer.components

import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.MediaThumbnailModel
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.ui.photos.components.formatVideoDuration
import kotlinx.coroutines.delay

private val PLAYBACK_SPEEDS = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * Embedded Media3 ExoPlayer surface for video items inside the fullscreen viewer.
 * Automatically pauses when swiped off-screen or backgrounded, with mute, speed, and fine scrubber controls.
 */
@OptIn(UnstableApi::class)
@Composable
fun ViewerVideoPlayer(
    media: MediaItem,
    isActivePage: Boolean,
    isMuted: Boolean,
    autoPlay: Boolean,
    showControls: Boolean,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier,
    isClosing: Boolean = false,
    preferThumbnailSurface: Boolean = false,
    onVideoSizeResolved: (Float, Float) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val thumbCacheKey = remember(media.id, media.dateModifiedSeconds) {
        val memoryCache = SingletonImageLoader.get(context).memoryCache
        val key360 = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_360"
        val key240 = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_240"
        when {
            memoryCache?.get(MemoryCache.Key(key360)) != null -> key360
            memoryCache?.get(MemoryCache.Key(key240)) != null -> key240
            else -> key360
        }
    }

    if (!isActivePage) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = remember(media.id, media.dateModifiedSeconds, thumbCacheKey) {
                    ImageRequest.Builder(context)
                        .data(
                            MediaThumbnailModel(
                                mediaId = media.id,
                                contentUri = media.contentUri,
                                mediaType = media.mediaType,
                                dateModifiedSeconds = media.dateModifiedSeconds,
                                targetPx = 360,
                            ),
                        )
                        .memoryCacheKey(thumbCacheKey)
                        .placeholderMemoryCacheKey(thumbCacheKey)
                        .build()
                },
                contentDescription = media.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Surface(
                modifier = Modifier.size(56.dp),
                shape = QingShapeTokens.Pill,
                color = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = QingIcons.Play,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }
        return
    }

    var isPlaying by remember(media.id, autoPlay) { mutableStateOf(autoPlay) }
    var hasRenderedFirstFrame by remember(media.id) { mutableStateOf(false) }
    var durationMs by remember(media.id) { mutableLongStateOf(media.durationMillis.coerceAtLeast(1L)) }
    var positionMs by remember(media.id) { mutableLongStateOf(0L) }
    var isScrubbing by remember(media.id) { mutableStateOf(false) }
    var scrubPositionMs by remember(media.id) { mutableLongStateOf(0L) }
    var speedIndex by remember(media.id) { mutableIntStateOf(1) } // 1.0f

    val exoPlayer = remember(media.id) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(Media3Item.fromUri(media.contentUri.toUri()))
            prepare()
            playWhenReady = autoPlay
        }
    }

    LaunchedEffect(isClosing) {
        if (isClosing) {
            exoPlayer.pause()
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(speedIndex) {
        exoPlayer.setPlaybackSpeed(PLAYBACK_SPEEDS[speedIndex])
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    onVideoSizeResolved(
                        videoSize.width * videoSize.pixelWidthHeightRatio,
                        videoSize.height.toFloat(),
                    )
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val playerDur = exoPlayer.duration
                if (playerDur > 0L) {
                    durationMs = playerDur
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(exoPlayer, isPlaying, isScrubbing) {
        while (true) {
            if (!isScrubbing) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
            }
            delay(if (isPlaying) 120L else 300L)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (!preferThumbnailSurface) {
            AndroidView(
                factory = { ctx ->
                    TouchPassthroughPlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        isClickable = false
                        isFocusable = false
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (!hasRenderedFirstFrame || preferThumbnailSurface) {
            AsyncImage(
                model = remember(media.id, media.dateModifiedSeconds, thumbCacheKey) {
                    ImageRequest.Builder(context)
                        .data(
                            MediaThumbnailModel(
                                mediaId = media.id,
                                contentUri = media.contentUri,
                                mediaType = media.mediaType,
                                dateModifiedSeconds = media.dateModifiedSeconds,
                                targetPx = 360,
                            ),
                        )
                        .memoryCacheKey(thumbCacheKey)
                        .placeholderMemoryCacheKey(thumbCacheKey)
                        .build()
                },
                contentDescription = media.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
            modifier = Modifier.align(Alignment.Center),
        ) {
            FilledTonalIconButton(
                onClick = {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                },
                modifier = Modifier.size(64.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.56f),
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = if (isPlaying) QingIcons.Pause else QingIcons.Play,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.viewer_pause else R.string.viewer_play,
                    ),
                    modifier = Modifier.size(34.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 92.dp),
        ) {
            Surface(
                shape = QingShapeTokens.AlbumCard,
                color = Color.Black.copy(alpha = 0.58f),
                contentColor = Color.White,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    val displayedPos = if (isScrubbing) scrubPositionMs else positionMs
                    val safeDur = durationMs.coerceAtLeast(1L)
                    var sliderFraction by remember(displayedPos, safeDur) {
                        mutableFloatStateOf((displayedPos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f))
                    }

                    Slider(
                        value = sliderFraction,
                        onValueChange = { fraction ->
                            isScrubbing = true
                            sliderFraction = fraction
                            scrubPositionMs = (fraction * safeDur).toLong()
                        },
                        onValueChangeFinished = {
                            exoPlayer.seekTo(scrubPositionMs)
                            positionMs = scrubPositionMs
                            isScrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${formatVideoDuration(displayedPos)} / ${formatVideoDuration(safeDur)}",
                            style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                            color = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.weight(1f),
                        )

                        val currentSpeed = PLAYBACK_SPEEDS[speedIndex]
                        val speedText = if (currentSpeed % 1f == 0f) {
                            "${currentSpeed.toInt()}"
                        } else {
                            currentSpeed.toString()
                        }
                        Surface(
                            shape = QingShapeTokens.Pill,
                            color = Color.White.copy(alpha = 0.16f),
                            contentColor = Color.White,
                            modifier = Modifier
                                .clip(QingShapeTokens.Pill)
                                .clickable {
                                    speedIndex = (speedIndex + 1) % PLAYBACK_SPEEDS.size
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = QingIcons.Speed,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.viewer_speed_label, speedText),
                                    style = MaterialTheme.typography.labelSmall.emphasized().tabularNumbers(),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Surface(
                            shape = QingShapeTokens.Pill,
                            color = Color.White.copy(alpha = 0.16f),
                            contentColor = Color.White,
                            modifier = Modifier
                                .clip(QingShapeTokens.Pill)
                                .clickable(onClick = onToggleMute),
                        ) {
                            Icon(
                                imageVector = if (isMuted) QingIcons.VolumeOff else QingIcons.VolumeUp,
                                contentDescription = stringResource(
                                    if (isMuted) R.string.viewer_unmute else R.string.viewer_mute,
                                ),
                                modifier = Modifier
                                    .padding(7.dp)
                                    .size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private class TouchPassthroughPlayerView(context: Context) : PlayerView(context) {
    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}
