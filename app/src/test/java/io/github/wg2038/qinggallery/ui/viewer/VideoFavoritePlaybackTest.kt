package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerVideoPlayer
import io.github.wg2038.qinggallery.ui.viewer.components.newGalleryExoPlayer
import io.github.wg2038.qinggallery.ui.viewer.components.shouldPauseVideoForLifecycleEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
class VideoFavoritePlaybackTest {

    @Test
    fun `lifecycle pause policy pauses only on ON_STOP and ignores transient ON_PAUSE`() {
        assertFalse(shouldPauseVideoForLifecycleEvent(Lifecycle.Event.ON_CREATE))
        assertFalse(shouldPauseVideoForLifecycleEvent(Lifecycle.Event.ON_START))
        assertFalse(shouldPauseVideoForLifecycleEvent(Lifecycle.Event.ON_RESUME))
        assertFalse(shouldPauseVideoForLifecycleEvent(Lifecycle.Event.ON_PAUSE))
        assertTrue(shouldPauseVideoForLifecycleEvent(Lifecycle.Event.ON_STOP))
        assertFalse(shouldPauseVideoForLifecycleEvent(Lifecycle.Event.ON_DESTROY))
    }

    @Test
    fun `favorite system write fallback resumes only matching previously-playing video`() {
        assertTrue(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.FAVORITE,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "42",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
            ),
        )
        assertTrue(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.UNFAVORITE,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "42",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_BUFFERING,
            ),
        )
        // User had manually paused before clicking favorite -> resumeTargetId is null -> must stay paused.
        assertFalse(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.FAVORITE,
                targetId = 42L,
                resumeTargetId = null,
                currentMediaId = "42",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
            ),
        )
        // Non-favorite actions (trash/delete/restore) must never auto-resume playback.
        assertFalse(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.TRASH,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "42",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
            ),
        )
        // Already playing, ended, closing, covered by editor, or switched to another item -> no-op.
        assertFalse(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.FAVORITE,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "42",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
            ),
        )
        assertFalse(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.FAVORITE,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "42",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_ENDED,
            ),
        )
        assertFalse(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.FAVORITE,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "99",
                isClosing = false,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
            ),
        )
        assertFalse(
            shouldResumeVideoAfterSystemWrite(
                action = ViewerWriteAction.FAVORITE,
                targetId = 42L,
                resumeTargetId = 42L,
                currentMediaId = "42",
                isClosing = true,
                isCoveredByEditor = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
            ),
        )
    }

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `ViewerVideoPlayer keeps playing across transient ON_PAUSE and pauses on ON_STOP`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val exoPlayer = newGalleryExoPlayer(activity)
        val videoItem = MediaItem(
            id = 101L,
            bucketId = 1L,
            bucketName = "Camera",
            displayName = "clip_101.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
            width = 1080,
            height = 1920,
            sizeBytes = 2048L,
            dateTakenMillis = 1_700_000_000_000L,
            dateAddedSeconds = 1_700_000_000L,
            dateModifiedSeconds = 1_700_000_000L,
            durationMillis = 12_000L,
            relativePath = "DCIM/Camera/",
            contentUri = "content://media/external/video/media/101",
            isFavorite = false,
            isTrashed = false,
            trashedAtMillis = null,
        )

        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    ViewerVideoPlayer(
                        media = videoItem,
                        isActivePage = true,
                        isMuted = true,
                        autoPlay = true,
                        showControls = true,
                        onToggleMute = {},
                        sharedExoPlayer = exoPlayer,
                    )
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1080, 2400)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(300))

            assertTrue("Video should start with playWhenReady=true", exoPlayer.playWhenReady)

            // Simulate translucent system Activity (e.g. MediaStore.createFavoriteRequest) pausing & resuming host.
            controller.pause()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))
            assertTrue("Transient ON_PAUSE must not pause video playback", exoPlayer.playWhenReady)

            controller.resume()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))
            assertTrue("Video must stay playing after ON_RESUME", exoPlayer.playWhenReady)

            // Simulate actual backgrounding / screen off (ON_STOP).
            controller.pause()
            controller.stop()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))
            assertFalse("Real backgrounding (ON_STOP) must pause video playback", exoPlayer.playWhenReady)
        } finally {
            controller.destroy()
            exoPlayer.release()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
