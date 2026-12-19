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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingDarkOverlayTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.GRID_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.MediaThumbnailModel
import io.github.wg2038.qinggallery.data.media.findCachedThumbnailKey
import io.github.wg2038.qinggallery.data.media.mediaThumbnailCacheKey
import io.github.wg2038.qinggallery.data.media.mediaThumbnailDiskCacheKey
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.ui.photos.components.formatVideoDuration
import kotlinx.coroutines.delay

/**
 * On API 33+, pause video playback only when the host activity actually stops (`ON_STOP`),
 * not on transient `ON_PAUSE` transitions triggered by translucent system overlays such as
 * `MediaStore.createFavoriteRequest` or multi-window focus shifts.
 */
internal fun shouldPauseVideoForLifecycleEvent(event: Lifecycle.Event): Boolean =
    event == Lifecycle.Event.ON_STOP

/**
 * Embedded Media3 ExoPlayer surface for video items inside the fullscreen viewer.
 * Automatically pauses when swiped off-screen or backgrounded, with mute, speed, and fine scrubber controls.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun ViewerVideoPlayer(
    media: MediaItem,
    isActivePage: Boolean,
    isMuted: Boolean,
    autoPlay: Boolean,
    showControls: Boolean,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier,
    videoContentModifier: Modifier = Modifier,
    isClosing: Boolean = false,
    preferThumbnailSurface: Boolean = false,
    sharedPlayerPending: Boolean = false,
    sharedExoPlayer: ExoPlayer? = null,
    isAutoPlayReady: Boolean = true,
    resumePositionMs: Long? = null,
    resumePlayWhenReady: Boolean? = null,
    onResumeStateConsumed: () -> Unit = {},
    onVideoSizeResolved: (Float, Float) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val thumbCacheKey = remember(media.id, media.dateModifiedSeconds) {
        val memoryCache = SingletonImageLoader.get(context).memoryCache
        findCachedThumbnailKey(
            memoryCache = memoryCache,
            mediaId = media.id,
            dateModifiedSeconds = media.dateModifiedSeconds,
            mediaType = media.mediaType,
        ) ?: mediaThumbnailCacheKey(
            mediaId = media.id,
            dateModifiedSeconds = media.dateModifiedSeconds,
            targetPx = GRID_THUMBNAIL_TARGET_PX,
            mediaType = media.mediaType,
        )
    }

    // The shared player is prepared off the composition path; until it exists we render the
    // cached thumbnail instead of synchronously building another ExoPlayer instance.
    val awaitingSharedPlayer = sharedPlayerPending && sharedExoPlayer == null

    // First-frame guard state hoisted above the player branch: the shared
    // player may still be finishing the previous item when this page binds to
    // it, and that stale frame's onRenderedFirstFrame must not retire this
    // page's cover before this item renders its own first frame.
    var hasRenderedFirstFrame by remember(media.id) { mutableStateOf(false) }
    val targetUri = remember(media.id) { media.contentUri.toUri() }
    // Closing keeps the frozen texture mounted underneath while the cached grid thumbnail is
    // already in place beneath it; fading the texture out cross-dissolves to the exact image the
    // grid tile will reveal, so the hero return never swaps to a different video frame at landing.
    val hideVideoSurface = isClosing || preferThumbnailSurface
    val showThumbnail = !isActivePage || awaitingSharedPlayer || !hasRenderedFirstFrame || hideVideoSurface
    // Short fade instead of a hard swap: the first decoded frame and the
    // thumbnail still differ slightly in resolution/color range.
    val thumbnailAlphaAnimated by animateFloatAsState(
        targetValue = if (showThumbnail) 1f else 0f,
        animationSpec = tween(100),
        label = "videoThumbnailFade",
    )
    val thumbnailAlpha = if (hideVideoSurface) 1f else thumbnailAlphaAnimated
    val videoSurfaceAlpha by animateFloatAsState(
        targetValue = if (hideVideoSurface) 0f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "videoSurfaceCloseFade",
    )

    // Playback flags hoisted out of the player branch so the always-mounted
    // controls capsule below can read them (and animate its exit) even after
    // the branch — and with it the surface — has left the composition.
    var isPlaying by remember(media.id, autoPlay) { mutableStateOf(autoPlay) }
    var isEnded by remember(media.id) { mutableStateOf(false) }
    var playbackError by remember(media.id) { mutableStateOf(false) }
    var boundExoPlayer by remember(media.id) { mutableStateOf<ExoPlayer?>(null) }
    val controlsVisible = isActivePage && !awaitingSharedPlayer && !isClosing && (showControls || isEnded || playbackError)
    val retryPlayback: () -> Unit = {
        val player = boundExoPlayer
        if (player != null) {
            playbackError = false
            isEnded = false
            isPlaying = false
            player.prepare()
            player.play()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(modifier = videoContentModifier.fillMaxSize()) {
        // The cover stays in this slot for the page's whole composition life;
        // the player surface mounting below it must never recreate it (that
        // recreation was the one-frame flash on every page switch). It only
        // stops being drawn (alpha 0) once this item's real first frame lands.
        AsyncImage(
            model = remember(media.id, media.dateModifiedSeconds, thumbCacheKey) {
                ImageRequest.Builder(context)
                    .data(
                        MediaThumbnailModel(
                            mediaId = media.id,
                            contentUri = media.contentUri,
                            mediaType = media.mediaType,
                            dateModifiedSeconds = media.dateModifiedSeconds,
                            targetPx = GRID_THUMBNAIL_TARGET_PX,
                            width = media.width,
                            height = media.height,
                        ),
                    )
                    .size(GRID_THUMBNAIL_TARGET_PX, GRID_THUMBNAIL_TARGET_PX)
                    .precision(Precision.INEXACT)
                    .memoryCacheKey(thumbCacheKey)
                    .diskCacheKey(
                        mediaThumbnailDiskCacheKey(
                            mediaId = media.id,
                            dateModifiedSeconds = media.dateModifiedSeconds,
                            mediaType = media.mediaType,
                        ),
                    )
                    .placeholderMemoryCacheKey(thumbCacheKey)
                    .build()
            },
            contentDescription = media.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = thumbnailAlpha },
        )

        if (isActivePage && !awaitingSharedPlayer) {
            var videoWidth by remember(media.id) {
                mutableFloatStateOf(if (media.width > 0 && media.height > 0) media.width.toFloat() else 16f)
            }
            var videoHeight by remember(media.id) {
                mutableFloatStateOf(if (media.width > 0 && media.height > 0) media.height.toFloat() else 9f)
            }
            var unappliedRotationDegrees by remember(media.id) { mutableIntStateOf(0) }

            val ownsPlayer = sharedExoPlayer == null
            val exoPlayer = remember(media.id, sharedExoPlayer) {
                sharedExoPlayer ?: newGalleryExoPlayer(context, handleAudioFocus = shouldHandleGalleryAudioFocus(isMuted))
            }
            SideEffect { boundExoPlayer = exoPlayer }
            // True only after this item is staged on this player instance.
            // The surface below mounts exclusively in this state, so a fresh
            // TextureView can never bind to the previous item's last frame.
            var isMediaBoundToPlayer by remember(media.id, exoPlayer) { mutableStateOf(false) }
            var hasAppliedInitialAutoPlay by remember(media.id, exoPlayer) { mutableStateOf(false) }

            // Media preparation must not run inside composition: shared players
            // keep playback state across items, so restage this page's item
            // before any frame of it can render.
            LaunchedEffect(media.id, exoPlayer, isActivePage) {
                if (!isActivePage || awaitingSharedPlayer) return@LaunchedEffect
                isMediaBoundToPlayer = false
                if (exoPlayer.currentMediaItem?.mediaId != media.id.toString()) {
                    playbackError = false
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    exoPlayer.setPlaybackSpeed(1.0f)
                    exoPlayer.setMediaItem(
                        Media3Item.Builder()
                            .setMediaId(media.id.toString())
                            .setUri(targetUri)
                            .build(),
                    )
                    exoPlayer.prepare()
                    if (resumePositionMs != null && resumePositionMs > 0L) {
                        exoPlayer.seekTo(resumePositionMs)
                    }
                }
                if (resumePlayWhenReady != null) {
                    exoPlayer.playWhenReady = resumePlayWhenReady
                    hasAppliedInitialAutoPlay = true
                    onResumeStateConsumed()
                } else if (isAutoPlayReady) {
                    exoPlayer.playWhenReady = autoPlay
                    hasAppliedInitialAutoPlay = true
                } else {
                    exoPlayer.playWhenReady = false
                }
                isMediaBoundToPlayer = true
            }

            LaunchedEffect(media.id, exoPlayer, isActivePage, isAutoPlayReady, autoPlay) {
                if (!isActivePage || awaitingSharedPlayer || !isMediaBoundToPlayer) return@LaunchedEffect
                if (!hasAppliedInitialAutoPlay && isAutoPlayReady) {
                    hasAppliedInitialAutoPlay = true
                    exoPlayer.playWhenReady = autoPlay
                }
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

            LaunchedEffect(exoPlayer, isMuted) {
                exoPlayer.applyGalleryMuteState(isMuted)
            }

            DisposableEffect(exoPlayer, ownsPlayer) {
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                        if (playing) {
                            playbackError = false
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        isPlaying = false
                        isEnded = false
                        if (exoPlayer.currentMediaItem?.mediaId == media.id.toString()) {
                            playbackError = true
                        }
                    }

                    override fun onRenderedFirstFrame() {
                        if (isMediaBoundToPlayer &&
                            exoPlayer.currentMediaItem?.mediaId == media.id.toString()
                        ) {
                            hasRenderedFirstFrame = true
                        }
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
                    hasRenderedFirstFrame = false
                    isMediaBoundToPlayer = false
                    if (ownsPlayer) {
                        boundExoPlayer = null
                        exoPlayer.release()
                    } else {
                        exoPlayer.playWhenReady = false
                        exoPlayer.pause()
                    }
                }
            }

            // Pause on ON_STOP (not ON_PAUSE): on API 33+ translucent system activities such as
            // MediaStore.createFavoriteRequest only pause the host activity while the video stays
            // visible, whereas real backgrounding / screen-off transitions through ON_STOP.
            DisposableEffect(lifecycleOwner, exoPlayer) {
                val observer = LifecycleEventObserver { _, event ->
                    if (shouldPauseVideoForLifecycleEvent(event)) {
                        exoPlayer.pause()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            if (isActivePage && !awaitingSharedPlayer && isMediaBoundToPlayer) {
                ViewerVideoSurface(
                    exoPlayer = exoPlayer,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    unappliedRotationDegrees = unappliedRotationDegrees,
                    surfaceAlpha = videoSurfaceAlpha,
                )
            }

        }
        }

        if (isActivePage && !awaitingSharedPlayer && !isClosing && playbackError && boundExoPlayer != null) {
            QingDarkOverlayTheme {
                Surface(
                    onClick = retryPlayback,
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    ) {
                        Icon(
                            imageVector = QingIcons.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = stringResource(R.string.video_playback_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FilledTonalButton(
                            onClick = retryPlayback,
                            shape = QingShapeTokens.Pill,
                        ) {
                            Icon(
                                imageVector = QingIcons.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.video_playback_retry))
                        }
                    }
                }
            }
        }

        // Always mounted at the root: entering the player branch must not be
        // the moment the capsule first appears (a first-composition visible
        // AnimatedVisibility skips its enter transition and pops in hard).
        // Visibility flips false -> true as this page activates and settles,
        // so the capsule rises/fades/scales in with the shared bottom-bar
        // motion, and it animates out when the page is left or chrome hides.
        AnimatedVisibility(
            visible = controlsVisible,
            enter = viewerBottomOverlayEnter(),
            exit = viewerBottomOverlayExit(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
        ) {
            // During the exit animation the player branch may already be
            // unmounted; boundExoPlayer keeps the last instance reachable so
            // the capsule fades out with its final position/duration frozen
            // (the overlay polling skips updates once the player is IDLE).
            val player = boundExoPlayer
            if (player != null) {
                QingDarkOverlayTheme {
                    ViewerVideoControlsOverlay(
                        mediaId = media.id,
                        fallbackDurationMillis = media.durationMillis,
                        exoPlayer = player,
                        isPlaying = isPlaying,
                        isMuted = isMuted,
                        playbackError = playbackError,
                        controlsVisible = controlsVisible,
                        onToggleMute = onToggleMute,
                        onRetryPlayback = retryPlayback,
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewerVideoSurface(
    exoPlayer: ExoPlayer,
    videoWidth: Float,
    videoHeight: Float,
    unappliedRotationDegrees: Int,
    surfaceAlpha: Float,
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
                    alpha = surfaceAlpha
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    bindPlayer(exoPlayer)
                }
            },
            update = { view ->
                view.unappliedRotation = unappliedRotationDegrees
                view.alpha = surfaceAlpha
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
    playbackError: Boolean,
    controlsVisible: Boolean,
    onToggleMute: () -> Unit,
    onRetryPlayback: () -> Unit,
) {
    val mediaIdKey = mediaId.toString()
    fun isOwningPlayer(): Boolean =
        controlsVisible && exoPlayer.currentMediaItem?.mediaId == mediaIdKey

    var durationMs by remember(mediaId) { mutableLongStateOf(fallbackDurationMillis.coerceAtLeast(1L)) }
    var positionMs by remember(mediaId) { mutableLongStateOf(0L) }
    var isScrubbing by remember(mediaId) { mutableStateOf(false) }
    var scrubPositionMs by remember(mediaId) { mutableLongStateOf(0L) }

    LaunchedEffect(exoPlayer, isPlaying, isScrubbing, controlsVisible, mediaIdKey) {
        if (!controlsVisible) return@LaunchedEffect
        while (true) {
            // Once the shared player has been handed to the next page it is
            // IDLE or bound to another mediaId: freeze the last position/duration
            // instead of snapping the thumb to zero or reading another item's
            // timeline during the exit animation.
            if (!isScrubbing &&
                exoPlayer.playbackState != Player.STATE_IDLE &&
                exoPlayer.currentMediaItem?.mediaId == mediaIdKey
            ) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
            }
            delay(if (isPlaying) 120L else 300L)
        }
    }

    Surface(
        shape = QingShapeTokens.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier,
    ) {
        val displayedPos = if (isScrubbing) scrubPositionMs else positionMs
        val safeDur = durationMs.coerceAtLeast(1L)
        val currentFraction = (displayedPos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
        var scrubFraction by remember(mediaId) { mutableFloatStateOf(0f) }

        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = {
                    if (!isOwningPlayer()) return@FilledTonalIconButton
                    if (exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    } else if (playbackError || exoPlayer.playerError != null || exoPlayer.playbackState == Player.STATE_IDLE) {
                        onRetryPlayback()
                    } else {
                        // Clips no longer loop, so replaying a finished one needs a rewind:
                        // Player.play() is a no-op once playback reached STATE_ENDED.
                        if (exoPlayer.playbackState == Player.STATE_ENDED) {
                            exoPlayer.seekTo(0L)
                        }
                        exoPlayer.play()
                    }
                },
                modifier = Modifier.size(44.dp),
                shape = QingShapeTokens.Pill,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(
                    imageVector = if (isPlaying) QingIcons.Pause else QingIcons.Play,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.viewer_pause else R.string.viewer_play,
                    ),
                    modifier = Modifier.size(22.dp),
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = formatVideoDuration(displayedPos),
                style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )

            Spacer(modifier = Modifier.width(8.dp))

            Slider(
                value = if (isScrubbing) scrubFraction else currentFraction,
                onValueChange = { fraction ->
                    if (!isOwningPlayer()) return@Slider
                    isScrubbing = true
                    scrubFraction = fraction
                    scrubPositionMs = (fraction * safeDur).toLong()
                },
                onValueChangeFinished = {
                    if (isScrubbing && isOwningPlayer()) {
                        exoPlayer.seekTo(scrubPositionMs)
                        positionMs = scrubPositionMs
                    }
                    isScrubbing = false
                },
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
                ),
            )

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = formatVideoDuration(safeDur),
                style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )

            Spacer(modifier = Modifier.width(8.dp))

            FilledTonalIconButton(
                onClick = {
                    if (!isOwningPlayer()) return@FilledTonalIconButton
                    onToggleMute()
                },
                modifier = Modifier.size(44.dp),
                shape = QingShapeTokens.Pill,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(
                    imageVector = if (isMuted) QingIcons.VolumeOff else QingIcons.VolumeUp,
                    contentDescription = stringResource(
                        if (isMuted) R.string.viewer_unmute else R.string.viewer_mute,
                    ),
                    modifier = Modifier.size(20.dp),
                )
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
