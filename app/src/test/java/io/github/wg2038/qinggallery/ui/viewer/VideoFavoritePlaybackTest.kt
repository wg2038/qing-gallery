package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.Lifecycle
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.ui.video.VideoEditorScreen
import io.github.wg2038.qinggallery.ui.video.VideoEditorViewModel
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerVideoPlayer
import io.github.wg2038.qinggallery.ui.viewer.components.newGalleryExoPlayer
import io.github.wg2038.qinggallery.ui.viewer.components.shouldPauseVideoForLifecycleEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    private class RecordingExoPlayer(private val delegate: ExoPlayer) : ExoPlayer by delegate {
        val listeners = mutableListOf<Player.Listener>()
        var prepareCount = 0
        var playCount = 0

        override fun addListener(listener: Player.Listener) {
            listeners += listener
            delegate.addListener(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            listeners -= listener
            delegate.removeListener(listener)
        }

        override fun prepare() {
            prepareCount++
            // Keep the fake content URI from asynchronously erroring during UI-state tests;
            // errors are dispatched explicitly via dispatchPlayerError().
        }

        override fun play() {
            playCount++
        }

        fun dispatchIsPlayingChanged(playing: Boolean) {
            listeners.toList().forEach { it.onIsPlayingChanged(playing) }
        }

        fun dispatchPlayerError() {
            val error = PlaybackException(
                "Simulated decoder error",
                null,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
            )
            listeners.toList().forEach { it.onPlayerError(error) }
        }
    }

    private fun sampleVideoItem(id: Long) = MediaItem(
        id = id,
        bucketId = 1L,
        bucketName = "Camera",
        displayName = "clip_$id.mp4",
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
        contentUri = "content://media/external/video/media/$id",
        isFavorite = false,
        isTrashed = false,
        trashedAtMillis = null,
    )

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `ViewerVideoPlayer handles onPlayerError, releases keepScreenOn, allows retry, and resets on media switch`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val recordingPlayer = RecordingExoPlayer(newGalleryExoPlayer(activity))
        var activeVideo by mutableStateOf(sampleVideoItem(101L))

        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    ViewerVideoPlayer(
                        media = activeVideo,
                        isActivePage = true,
                        isMuted = true,
                        autoPlay = true,
                        showControls = true,
                        onToggleMute = {},
                        sharedExoPlayer = recordingPlayer,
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

            val hostView = composeView.getChildAt(0)
            // Media3 1.11 reports playing state asynchronously from the real player; drive the
            // listener directly so this test does not depend on decoding the fake content URI.
            recordingPlayer.dispatchIsPlayingChanged(true)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(50))
            assertTrue("keepScreenOn should be true while autoPlay starts playing", hostView.keepScreenOn)

            recordingPlayer.dispatchPlayerError()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))

            assertFalse("onPlayerError must release keepScreenOn", hostView.keepScreenOn)
            val semanticsOwner = (hostView as RootForTest).semanticsOwner
            val nodesAfterError = semanticsOwner.getAllSemanticsNodes(false)
            val errorText = activity.getString(R.string.video_playback_error)
            val retryText = activity.getString(R.string.video_playback_retry)
            val playDesc = activity.getString(R.string.viewer_play)
            val pauseDesc = activity.getString(R.string.viewer_pause)

            assertTrue(
                "Error overlay message should be displayed",
                nodesAfterError.any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == errorText } == true
                },
            )
            assertTrue(
                "Controls should switch back to Play icon",
                nodesAfterError.any { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(playDesc) == true
                },
            )
            assertFalse(
                "Controls must not remain stuck on Pause icon",
                nodesAfterError.any { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(pauseDesc) == true
                },
            )

            // Click Retry button -> calls prepare() and play() and clears error overlay.
            val retryNode = nodesAfterError.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == retryText } == true &&
                    node.config.getOrNull(SemanticsActions.OnClick) != null
            } ?: nodesAfterError.first { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == errorText } == true
            }.parent!!
            val preparesBefore = recordingPlayer.prepareCount
            val playsBefore = recordingPlayer.playCount
            retryNode.config.getOrNull(SemanticsActions.OnClick)!!.action!!.let { action ->
                if (action()) return@let
            }
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))

            assertTrue(recordingPlayer.prepareCount > preparesBefore)
            assertTrue(recordingPlayer.playCount > playsBefore)
            val nodesAfterRetry = semanticsOwner.getAllSemanticsNodes(false)
            assertFalse(
                "Error overlay should clear on retry",
                nodesAfterRetry.any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == errorText } == true
                },
            )

            // Trigger error again, then switch media.id -> error overlay must reset.
            recordingPlayer.dispatchPlayerError()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))
            activeVideo = sampleVideoItem(102L)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(200))

            val nodesAfterSwitch = semanticsOwner.getAllSemanticsNodes(false)
            assertFalse(
                "Switching media.id must reset playbackError",
                nodesAfterSwitch.any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == errorText } == true
                },
            )
        } finally {
            controller.destroy()
            recordingPlayer.release()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `VideoEditorScreen onPlayerError pauses ViewModel playback and shows error snackbar`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val videoItem = sampleVideoItem(201L)
        var recordingPlayer: RecordingExoPlayer? = null

        val fakeMediaRepo = object : MediaRepository {
            override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
            override fun observeTimelineMedia(): Flow<List<MediaItem>> = flowOf(listOf(videoItem))
            override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = flowOf(listOf(videoItem))
            override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
            override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
            override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
            override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
            override suspend fun removeDeletedIds(ids: List<Long>) {}
            override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
            override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
            override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
            override suspend fun resetMissingLocationFlags() {}
            override suspend fun markLocationLabelsStale() {}
            override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
            override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> =
                if (videoItem.id in ids) listOf(videoItem) else emptyList()
        }
        val mainDispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = Dispatchers.Main.immediate
            override val io: CoroutineDispatcher = Dispatchers.Main.immediate
            override val default: CoroutineDispatcher = Dispatchers.Main.immediate
        }
        val viewModel = VideoEditorViewModel(
            initialMediaId = videoItem.id,
            appContext = activity,
            mediaRepository = fakeMediaRepo,
            dispatchers = mainDispatchers,
        )

        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    VideoEditorScreen(
                        viewModel = viewModel,
                        onNavigateBack = {},
                        onExportedExit = {},
                        playerFactory = { ctx ->
                            RecordingExoPlayer(newGalleryExoPlayer(ctx)).also { recordingPlayer = it }
                        },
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

            // Simulate active playback first, then trigger player error.
            viewModel.onIntent(io.github.wg2038.qinggallery.ui.video.VideoEditorIntent.UpdatePlaybackPosition(1500L, true))
            assertTrue(viewModel.uiState.value.isPlaying)

            recordingPlayer!!.dispatchPlayerError()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(200))

            assertFalse("ViewModel isPlaying must be paused on player error", viewModel.uiState.value.isPlaying)
            val semanticsOwner = (composeView.getChildAt(0) as RootForTest).semanticsOwner
            val errorText = activity.getString(R.string.video_playback_error)
            val nodes = semanticsOwner.getAllSemanticsNodes(false)
            assertNotNull(
                "Snackbar should display video playback error",
                nodes.firstOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == errorText } == true
                },
            )
        } finally {
            controller.destroy()
            recordingPlayer?.release()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
