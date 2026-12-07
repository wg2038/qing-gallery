package io.github.wg2038.qinggallery.ui.video

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoEditorContractTest {

    @Test
    fun `speed cycling loops across 0_5x, 1x, 1_5x, and 2x`() {
        assertEquals(1f, nextVideoPlaybackSpeed(0.5f), 0.001f)
        assertEquals(1.5f, nextVideoPlaybackSpeed(1f), 0.001f)
        assertEquals(2f, nextVideoPlaybackSpeed(1.5f), 0.001f)
        assertEquals(0.5f, nextVideoPlaybackSpeed(2f), 0.001f)

        assertEquals("0.5x", formatVideoSpeedLabel(0.5f))
        assertEquals("1x", formatVideoSpeedLabel(1f))
        assertEquals("1.5x", formatVideoSpeedLabel(1.5f))
        assertEquals("2x", formatVideoSpeedLabel(2f))
    }

    @Test
    fun `effectiveDurationMs scales trimmed range by playback speed and rotation wraps cleanly`() {
        val state = VideoEditorUiState(
            durationMs = 12_000L,
            trimStartMs = 2_000L,
            trimEndMs = 10_000L,
            playbackSpeed = 2f,
            rotationQuarterTurns = 5,
        )
        assertEquals(8_000L, state.trimmedDurationMs)
        assertEquals(4_000L, state.effectiveDurationMs)
        assertEquals(90, state.rotationDegrees)

        val slowState = state.copy(playbackSpeed = 0.5f, rotationQuarterTurns = 4)
        assertEquals(16_000L, slowState.effectiveDurationMs)
        assertEquals(0, slowState.rotationDegrees)
    }
}
