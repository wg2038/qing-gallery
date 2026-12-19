package io.github.wg2038.qinggallery.ui.viewer.components

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer

/**
 * Local-gallery LoadControl: Media3's default buffers up to 50 seconds of video in RAM,
 * which wastes 50–150 MB per active player for local disk files and contributes to OOM
 * when the video editor Transformer runs concurrently. Local storage seeks in milliseconds,
 * so a compact 1.5s–5s / 8 MB buffer ceiling keeps playback smooth while slashing heap usage.
 */
@OptIn(UnstableApi::class)
private fun newLocalGalleryLoadControl(): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 1_500,
            /* maxBufferMs = */ 5_000,
            /* bufferForPlaybackMs = */ 500,
            /* bufferForPlaybackAfterRebufferMs = */ 1_000,
        )
        .setTargetBufferBytes(8 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

/**
 * Builds a gallery playback [ExoPlayer] that behaves like a media app rather than a player
 * without any system integration: it requests audio focus (pausing the music the user was
 * listening to), pauses when headphones are unplugged, and plays each clip once instead of
 * looping it forever.
 */
internal val GalleryMovieAudioAttributes: AudioAttributes =
    AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

internal fun shouldHandleGalleryAudioFocus(isMuted: Boolean): Boolean = !isMuted

internal fun ExoPlayer.applyGalleryMuteState(isMuted: Boolean) {
    volume = if (isMuted) 0f else 1f
    setAudioAttributes(
        GalleryMovieAudioAttributes,
        /* handleAudioFocus = */ shouldHandleGalleryAudioFocus(isMuted),
    )
}

@OptIn(UnstableApi::class)
internal fun newGalleryExoPlayer(context: Context): ExoPlayer =
    newGalleryExoPlayer(context = context, handleAudioFocus = true)

@OptIn(UnstableApi::class)
internal fun newGalleryExoPlayer(
    context: Context,
    handleAudioFocus: Boolean,
): ExoPlayer =
    ExoPlayer.Builder(context.applicationContext)
        .setLoadControl(newLocalGalleryLoadControl())
        .build()
        .apply {
            setAudioAttributes(
                GalleryMovieAudioAttributes,
                /* handleAudioFocus = */ handleAudioFocus,
            )
            setHandleAudioBecomingNoisy(true)
            repeatMode = Player.REPEAT_MODE_OFF
        }
