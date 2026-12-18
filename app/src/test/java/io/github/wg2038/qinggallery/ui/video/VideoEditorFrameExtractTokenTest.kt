package io.github.wg2038.qinggallery.ui.video

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VideoEditorFrameExtractTokenTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun sampleVideo(id: Long = 10L): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/video/media/$id",
        displayName = "VID_$id.mp4",
        mimeType = "video/mp4",
        mediaType = MediaType.VIDEO,
        dateTakenMillis = 1_000_000L,
        dateAddedSeconds = 1_000L,
        dateModifiedSeconds = 1_000L,
        sizeBytes = 5_000_000L,
        width = 1920,
        height = 1080,
        durationMillis = 0L, // 0L avoids spawning MediaMetadataRetriever thumbnail work in unit tests
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = false,
    )

    private fun fakeMediaRepository(syncCount: AtomicInteger): MediaRepository =
        Proxy.newProxyInstance(
            MediaRepository::class.java.classLoader,
            arrayOf(MediaRepository::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "observeMediaByType" -> flowOf(emptyList<MediaItem>())
                "syncWithMediaStore" -> {
                    syncCount.incrementAndGet()
                    Unit
                }
                else -> throw UnsupportedOperationException(method.name)
            }
        } as MediaRepository

    @Test
    fun `re-selecting the same video invalidates stale frame extraction token`() =
        runTest(testDispatcher) {
            val context: Application = ApplicationProvider.getApplicationContext()
            val syncCount = AtomicInteger(0)
            val viewModel = VideoEditorViewModel(
                initialMediaId = 0L,
                appContext = context,
                mediaRepository = fakeMediaRepository(syncCount),
                dispatchers = testDispatchers(),
            )
            val effects = mutableListOf<VideoEditorEffect>()
            val collector = launch { viewModel.effects.collect { effects += it } }

            val video = sampleVideo(id = 10L)
            viewModel.onIntent(VideoEditorIntent.PickVideo(video))
            runCurrent()

            val firstGate = CompletableDeferred<Uri?>()
            val secondGate = CompletableDeferred<Uri?>()
            var callIndex = 0
            viewModel.frameExtractorOverride = {
                if (callIndex++ == 0) {
                    try {
                        firstGate.await()
                    } finally {
                        // Simulate a slow finally/cleanup even if cancelled
                    }
                } else {
                    secondGate.await()
                }
            }

            // Start first frame extraction.
            viewModel.onIntent(VideoEditorIntent.ExtractCurrentFrame)
            runCurrent()
            assertTrue(viewModel.uiState.value.isExtractingFrame)

            // Re-select the EXACT same video while first extraction is in flight.
            viewModel.onIntent(VideoEditorIntent.PickVideo(video))
            runCurrent()
            assertFalse(viewModel.uiState.value.isExtractingFrame)

            // Start a second frame extraction on the same video.
            viewModel.onIntent(VideoEditorIntent.ExtractCurrentFrame)
            runCurrent()
            assertTrue(viewModel.uiState.value.isExtractingFrame)

            // Complete the stale first gate with null: must NOT reset isExtractingFrame or emit error.
            firstGate.complete(null)
            runCurrent()
            assertTrue(viewModel.uiState.value.isExtractingFrame)
            assertTrue(effects.none { it is VideoEditorEffect.ShowMessage })
            assertEquals(0, syncCount.get())

            // Complete the active second extraction: resets flag and syncs once.
            secondGate.complete(Uri.parse("content://media/external/images/media/99"))
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isExtractingFrame)
            assertEquals(1, syncCount.get())
            assertTrue(effects.none { it is VideoEditorEffect.ShowMessage })

            collector.cancel()
        }
}
