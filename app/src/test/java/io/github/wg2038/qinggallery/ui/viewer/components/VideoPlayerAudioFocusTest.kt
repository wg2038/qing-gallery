package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlayerAudioFocusTest {

    @Test
    fun `muted gallery playback does not request audio focus`() {
        assertFalse(shouldHandleGalleryAudioFocus(isMuted = true))
        assertTrue(shouldHandleGalleryAudioFocus(isMuted = false))
    }

    @Test
    fun `gallery movie audio attributes target media movie usage`() {
        assertEquals(C.USAGE_MEDIA, GalleryMovieAudioAttributes.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_MOVIE, GalleryMovieAudioAttributes.contentType)
    }
}
