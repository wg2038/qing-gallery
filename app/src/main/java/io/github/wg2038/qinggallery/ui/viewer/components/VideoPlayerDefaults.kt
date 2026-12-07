package io.github.wg2038.qinggallery.ui.viewer.components

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Builds a gallery playback [ExoPlayer] that behaves like a media app rather than a player
 * without any system integration: it requests audio focus (pausing the music the user was
 * listening to), pauses when headphones are unplugged, and plays each clip once instead of
 * looping it forever.
 */
internal fun newGalleryExoPlayer(context: Context): ExoPlayer =
    ExoPlayer.Builder(context.applicationContext).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        setHandleAudioBecomingNoisy(true)
        repeatMode = Player.REPEAT_MODE_OFF
    }
