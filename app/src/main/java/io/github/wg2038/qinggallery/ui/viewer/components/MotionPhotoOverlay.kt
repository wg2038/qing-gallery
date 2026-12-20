package io.github.wg2038.qinggallery.ui.viewer.components

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import io.github.wg2038.qinggallery.ui.components.RotatedVideoTextureView
import io.github.wg2038.qinggallery.ui.components.fitVideoAspect
import java.io.File

/**
 * Lightweight ExoPlayer overlay for playing Motion Photo embedded MP4 clips inline.
 *
 * Renders through a plain [TextureView] instead of media3-ui's PlayerView;
 * the fit-to-aspect letterboxing PlayerView used to do is reproduced by the
 * measure policy below (same approach as ViewerVideoSurface).
 */
@OptIn(UnstableApi::class)
@Composable
fun MotionPhotoVideoOverlay(
    videoFile: File,
    isMuted: Boolean,
    loopWhilePlaying: Boolean,
    onPlaybackEnded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val exoPlayer = remember(videoFile.absolutePath) {
        newGalleryExoPlayer(context, handleAudioFocus = shouldHandleGalleryAudioFocus(isMuted))
    }
    val attachedTextureView = remember { arrayOfNulls<RotatedVideoTextureView>(1) }

    LaunchedEffect(exoPlayer, videoFile.absolutePath) {
        exoPlayer.setMediaItem(Media3Item.fromUri(videoFile.toUri()))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(exoPlayer, loopWhilePlaying) {
        exoPlayer.repeatMode = if (loopWhilePlaying) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    // Volume was only applied at player creation; toggling mute during
    // playback now updates the live player.
    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer.applyGalleryMuteState(isMuted)
    }

    // Stream dimensions drive the fit measurement below; defaults assume the
    // common landscape frame until onVideoSizeChanged reports the real size.
    var videoWidth by remember(videoFile.absolutePath) { mutableFloatStateOf(16f) }
    var videoHeight by remember(videoFile.absolutePath) { mutableFloatStateOf(9f) }
    var unappliedRotationDegrees by remember(videoFile.absolutePath) { mutableIntStateOf(0) }

    // The listener outlives single compositions; always invoke the latest callback and loop state.
    val latestOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)
    val latestLoopWhilePlaying by rememberUpdatedState(loopWhilePlaying)

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // A corrupt embedded MP4 must not leave a black overlay stuck
                // on screen: unwind to the still image like a normal end.
                latestOnPlaybackEnded()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !latestLoopWhilePlaying) {
                    latestOnPlaybackEnded()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val correctedW = videoSize.width * videoSize.pixelWidthHeightRatio
                    val rawH = videoSize.height.toFloat()
                    val swapped = (videoSize.unappliedRotationDegrees % 180) != 0
                    videoWidth = if (swapped) rawH else correctedW
                    videoHeight = if (swapped) correctedW else rawH
                    unappliedRotationDegrees = videoSize.unappliedRotationDegrees
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            attachedTextureView[0]?.unbindPlayer()
            exoPlayer.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
                latestOnPlaybackEnded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val aspect = (videoWidth / videoHeight.coerceAtLeast(1f)).coerceIn(0.1f, 10f)
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                RotatedVideoTextureView(
                    ctx,
                    passThroughTouch = false,
                    transparentBackground = true,
                ).apply {
                    unappliedRotation = unappliedRotationDegrees
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    bindPlayer(exoPlayer)
                    attachedTextureView[0] = this
                }
            },
            update = { view ->
                view.unappliedRotation = unappliedRotationDegrees
                attachedTextureView[0] = view
                view.bindPlayer(exoPlayer)
            },
            onRelease = { view ->
                view.unbindPlayer()
                if (attachedTextureView[0] === view) {
                    attachedTextureView[0] = null
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .fitVideoAspect(aspect),
        )
    }
}
