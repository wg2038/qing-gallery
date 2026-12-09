@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.view.MotionEvent
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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
    sharedPlayerPending: Boolean = false,
    sharedExoPlayer: ExoPlayer? = null,
    onVideoSizeResolved: (Float, Float) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Playback speed lives here, above the controls overlay: the overlay is
    // disposed whenever AnimatedVisibility hides it, which used to reset the
    // remembered speed index to 1.0x on every hide/show cycle.
    var speedIndex by remember(media.id) { mutableIntStateOf(1) } // 1.0f
    val thumbCacheKey = remember(media.id, media.dateModifiedSeconds) {
        val memoryCache = SingletonImageLoader.get(context).memoryCache
        val key320 = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_320"
        val key360 = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_360"
        val key240 = "ms_thumb_${media.id}_${media.dateModifiedSeconds}_240"
        when {
            memoryCache?.get(MemoryCache.Key(key320)) != null -> key320
            memoryCache?.get(MemoryCache.Key(key360)) != null -> key360
            memoryCache?.get(MemoryCache.Key(key240)) != null -> key240
            else -> key320
        }
    }

    // The shared player is prepared off the composition path; until it exists we render the
    // cached thumbnail instead of synchronously building another ExoPlayer instance.
    val awaitingSharedPlayer = sharedPlayerPending && sharedExoPlayer == null

    if (!isActivePage || awaitingSharedPlayer) {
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
                                targetPx = 320,
                                width = media.width,
                                height = media.height,
                            ),
                        )
                        .memoryCacheKey(thumbCacheKey)
                        .diskCacheKey(thumbCacheKey)
                        .placeholderMemoryCacheKey(thumbCacheKey)
                        .build()
                },
                contentDescription = media.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (!isActivePage) {
                Surface(
                    modifier = Modifier.size(56.dp),
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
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
        }
        return
    }

    var isPlaying by remember(media.id, autoPlay) { mutableStateOf(autoPlay) }
    var isEnded by remember(media.id) { mutableStateOf(false) }
    var hasRenderedFirstFrame by remember(media.id) { mutableStateOf(false) }
    var videoWidth by remember(media.id) {
        mutableFloatStateOf(if (media.width > 0 && media.height > 0) media.width.toFloat() else 16f)
    }
    var videoHeight by remember(media.id) {
        mutableFloatStateOf(if (media.width > 0 && media.height > 0) media.height.toFloat() else 9f)
    }
    var unappliedRotationDegrees by remember(media.id) { mutableIntStateOf(0) }

    val ownsPlayer = sharedExoPlayer == null
    val exoPlayer = remember(media.id, sharedExoPlayer) {
        sharedExoPlayer ?: newGalleryExoPlayer(context)
    }

    // Media preparation must not run inside composition: shared players keep playback state
    // (speed included) across items, so every page switch resets 1.0x before preparing.
    LaunchedEffect(media.id, exoPlayer) {
        exoPlayer.setPlaybackSpeed(1.0f)
        exoPlayer.setMediaItem(Media3Item.fromUri(media.contentUri.toUri()))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay
    }

    // Keep the display awake only while pixels are actually moving.
    val hostView = LocalView.current
    DisposableEffect(isPlaying) {
        hostView.keepScreenOn = isPlaying
        onDispose { hostView.keepScreenOn = false }
    }

    LaunchedEffect(isClosing) {
        if (isClosing) {
            exoPlayer.pause()
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    DisposableEffect(exoPlayer, ownsPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isEnded = playbackState == Player.STATE_ENDED
            }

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
                    onVideoSizeResolved(resolvedW, resolvedH)
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            if (ownsPlayer) {
                exoPlayer.release()
            } else {
                exoPlayer.playWhenReady = false
                exoPlayer.pause()
            }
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

    Box(modifier = modifier.fillMaxSize()) {
        if (!preferThumbnailSurface) {
            ViewerVideoSurface(
                exoPlayer = exoPlayer,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                unappliedRotationDegrees = unappliedRotationDegrees,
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
                                targetPx = 320,
                                width = media.width,
                                height = media.height,
                            ),
                        )
                        .memoryCacheKey(thumbCacheKey)
                        .diskCacheKey(thumbCacheKey)
                        .placeholderMemoryCacheKey(thumbCacheKey)
                        .build()
                },
                contentDescription = media.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        AnimatedVisibility(
            visible = showControls || isEnded,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            modifier = Modifier
                .align(Alignment.Center),
        ) {
            FilledTonalIconButton(
                onClick = {
                    if (exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    } else {
                        // Clips no longer loop, so replaying a finished one needs a rewind:
                        // Player.play() is a no-op once playback reached STATE_ENDED.
                        if (exoPlayer.playbackState == Player.STATE_ENDED) {
                            exoPlayer.seekTo(0L)
                        }
                        exoPlayer.play()
                    }
                },
                modifier = Modifier.size(64.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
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
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 92.dp),
        ) {
            ViewerVideoControlsOverlay(
                mediaId = media.id,
                fallbackDurationMillis = media.durationMillis,
                exoPlayer = exoPlayer,
                isPlaying = isPlaying,
                isMuted = isMuted,
                onToggleMute = onToggleMute,
                speedIndex = speedIndex,
                onSpeedIndexChange = { speedIndex = it },
            )
        }
    }
}

@Composable
private fun ViewerVideoSurface(
    exoPlayer: ExoPlayer,
    videoWidth: Float,
    videoHeight: Float,
    unappliedRotationDegrees: Int,
) {
    val aspect = (videoWidth / videoHeight.coerceAtLeast(1f)).coerceIn(0.1f, 10f)
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                TouchPassthroughTextureView(ctx).apply {
                    unappliedRotation = unappliedRotationDegrees
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    bindPlayer(exoPlayer)
                }
            },
            update = { view ->
                view.unappliedRotation = unappliedRotationDegrees
                view.bindPlayer(exoPlayer)
            },
            onRelease = { view ->
                view.unbindPlayer()
            },
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val maxW = constraints.maxWidth.coerceAtLeast(1).toFloat()
                    val maxH = constraints.maxHeight.coerceAtLeast(1).toFloat()
                    val boxAspect = maxW / maxH
                    val (fitW, fitH) = if (aspect > boxAspect) {
                        maxW.roundToInt() to (maxW / aspect).roundToInt().coerceAtLeast(1)
                    } else {
                        (maxH * aspect).roundToInt().coerceAtLeast(1) to maxH.roundToInt()
                    }
                    val placeable = measurable.measure(Constraints.fixed(fitW, fitH))
                    layout(fitW, fitH) {
                        placeable.place(0, 0)
                    }
                },
        )
    }
}

@Composable
private fun ViewerVideoControlsOverlay(
    mediaId: Long,
    fallbackDurationMillis: Long,
    exoPlayer: ExoPlayer,
    isPlaying: Boolean,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    speedIndex: Int,
    onSpeedIndexChange: (Int) -> Unit,
) {
    var durationMs by remember(mediaId) { mutableLongStateOf(fallbackDurationMillis.coerceAtLeast(1L)) }
    var positionMs by remember(mediaId) { mutableLongStateOf(0L) }
    var isScrubbing by remember(mediaId) { mutableStateOf(false) }
    var scrubPositionMs by remember(mediaId) { mutableLongStateOf(0L) }

    LaunchedEffect(exoPlayer, speedIndex) {
        exoPlayer.setPlaybackSpeed(PLAYBACK_SPEEDS[speedIndex])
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

    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            val displayedPos = if (isScrubbing) scrubPositionMs else positionMs
            val safeDur = durationMs.coerceAtLeast(1L)
            val currentFraction = (displayedPos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
            var scrubFraction by remember(mediaId) { mutableFloatStateOf(0f) }

            Slider(
                value = if (isScrubbing) scrubFraction else currentFraction,
                onValueChange = { fraction ->
                    isScrubbing = true
                    scrubFraction = fraction
                    scrubPositionMs = (fraction * safeDur).toLong()
                },
                onValueChangeFinished = {
                    exoPlayer.seekTo(scrubPositionMs)
                    positionMs = scrubPositionMs
                    isScrubbing = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.onSurface,
                    activeTrackColor = MaterialTheme.colorScheme.onSurface,
                    inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f),
                ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${formatVideoDuration(displayedPos)} / ${formatVideoDuration(safeDur)}",
                    style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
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
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(QingShapeTokens.Pill)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable {
                            onSpeedIndexChange((speedIndex + 1) % PLAYBACK_SPEEDS.size)
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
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
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(QingShapeTokens.Pill)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(onClick = onToggleMute),
                ) {
                    Icon(
                        imageVector = if (isMuted) QingIcons.VolumeOff else QingIcons.VolumeUp,
                        contentDescription = stringResource(
                            if (isMuted) R.string.viewer_unmute else R.string.viewer_mute,
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .size(20.dp),
                    )
                }
            }
        }
    }
}

private class TouchPassthroughTextureView(context: Context) : TextureView(context) {
    private var boundPlayer: ExoPlayer? = null

    var unappliedRotation: Int = 0
        set(value) {
            if (field != value) {
                field = value
                applyRotationTransform()
            }
        }

    init {
        isOpaque = false
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun bindPlayer(player: ExoPlayer) {
        if (boundPlayer !== player) {
            boundPlayer = player
            player.setVideoTextureView(this)
        }
    }

    fun unbindPlayer() {
        boundPlayer?.clearVideoTextureView(this)
        boundPlayer = null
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

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}
