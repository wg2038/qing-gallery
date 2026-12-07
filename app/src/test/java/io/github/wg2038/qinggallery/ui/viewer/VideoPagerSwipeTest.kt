package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.viewer.components.HeroViewerTransitionState
import io.github.wg2038.qinggallery.ui.viewer.components.ZoomableMediaPage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
class VideoPagerSwipeTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
        override val main: CoroutineDispatcher = testDispatcher
    }

    private fun findTextureView(root: View): TextureView? {
        if (root is TextureView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextureView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun testMedia(id: Long, type: MediaType) = MediaItem(
        id = id,
        bucketId = 1L,
        bucketName = "Camera",
        displayName = if (type == MediaType.VIDEO) "vid_$id.mp4" else "img_$id.jpg",
        mimeType = if (type == MediaType.VIDEO) "video/mp4" else "image/jpeg",
        mediaType = type,
        width = 1080,
        height = 1920,
        sizeBytes = 1024L,
        dateTakenMillis = 1_700_000_000_000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        durationMillis = if (type == MediaType.VIDEO) 10_000L else 0L,
        relativePath = "DCIM/Camera/",
        contentUri = "content://media/external/file/$id",
        isFavorite = false,
        isTrashed = false,
        trashedAtMillis = null,
    )

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `horizontal swipe advances pager from active video page`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()

        try {
            var capturedPagerState: PagerState? = null
            val heroState = HeroViewerTransitionState().apply {
                enterReady = true
                isEnterAnimating = false
            }
            val items = listOf(
                testMedia(1L, MediaType.VIDEO),
                testMedia(2L, MediaType.IMAGE),
            )

            val composeView = ComposeView(activity).apply {
                setContent {
                    val pagerState = rememberPagerState(initialPage = 0, pageCount = { items.size })
                    capturedPagerState = pagerState
                    Box(modifier = Modifier.fillMaxSize()) {
                        HorizontalPager(
                            state = pagerState,
                            beyondViewportPageCount = 1,
                            userScrollEnabled = !heroState.isClosing,
                            key = { page -> items[page].id },
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            val item = items[page]
                            ZoomableMediaPage(
                                media = item,
                                isActivePage = page == pagerState.currentPage,
                                isMuted = true,
                                autoPlayVideo = false,
                                showChrome = false,
                                onToggleChrome = {},
                                onToggleMute = {},
                                onDragDismissProgress = {},
                                onDismiss = {},
                                onOpenExifSheet = {},
                                heroTransition = heroState,
                            )
                        }
                    }
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
            decor.measure(widthSpec, heightSpec)
            decor.layout(0, 0, 1080, 2400)

            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

            val textureView = findTextureView(decor)
            assertNotNull("TextureView should be attached for active video page", textureView)
            assertTrue(
                "TextureView should have fitted non-zero bounds, was ${textureView!!.width}x${textureView.height}",
                textureView.width >= 1000 && textureView.height >= 1000,
            )

            val loc = IntArray(2)
            textureView.getLocationInWindow(loc)
            val startX = loc[0] + textureView.width * 0.8f
            val endX = loc[0] + textureView.width * 0.15f
            val centerY = loc[1] + textureView.height * 0.5f

            val downTime = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float, y: Float, timeOffset: Long) {
                val ev = MotionEvent.obtain(downTime, downTime + timeOffset, action, x, y, 0)
                decor.dispatchTouchEvent(ev)
                ev.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            }

            send(MotionEvent.ACTION_DOWN, startX, centerY, 0L)
            send(MotionEvent.ACTION_MOVE, startX - 90f, centerY, 16L)
            send(MotionEvent.ACTION_MOVE, startX - 240f, centerY, 32L)
            send(MotionEvent.ACTION_MOVE, startX - 450f, centerY, 48L)
            send(MotionEvent.ACTION_MOVE, endX, centerY, 64L)
            send(MotionEvent.ACTION_UP, endX, centerY, 80L)

            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

            assertEquals(1, capturedPagerState?.currentPage)
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `horizontal swipe in full MediaViewerScreen advances from active video page`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val items = listOf(
            testMedia(1L, MediaType.VIDEO),
            testMedia(2L, MediaType.IMAGE),
        )
        val mediaRepo = object : MediaRepository {
            override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
            override fun observeTimelineMedia(): Flow<List<MediaItem>> = flowOf(items)
            override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = flowOf(items)
            override fun observePagedTimelineMedia() = throw UnsupportedOperationException()
            override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
            override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
            override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
            override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
            override suspend fun removeDeletedIds(ids: List<Long>) {}
            override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
            override suspend fun updateDHash(id: Long, dHash: Long) {}
            override suspend fun getImagesMissingDHash(limit: Int): List<MediaItem> = emptyList()
            override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
            override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
            override suspend fun resetMissingLocationFlags() {}
            override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
            override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
        }
        val prefsRepo = object : PreferencesRepository {
            override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
            override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
            override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
            override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
            override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
            override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
            override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
            override val videoAutoPlay: Flow<Boolean> = flowOf(true)
            override val trashRetentionDays: Flow<Int> = flowOf(30)
            override val stripExifOnShare: Flow<Boolean> = flowOf(false)
            override suspend fun setThemeConfig(config: QingThemeConfig) {}
            override suspend fun setGridDensityMode(mode: GridDensityMode) {}
            override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
            override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
            override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
            override suspend fun setVideoDefaultMuted(muted: Boolean) {}
            override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
            override suspend fun setTrashRetentionDays(days: Int) {}
            override suspend fun setStripExifOnShare(strip: Boolean) {}
            override suspend fun setPendingExpiredTrashCount(count: Int) {}
        }
        val vaultRepo = object : LockedVaultRepository {
            override fun observeVaultItems(): Flow<List<VaultMediaItem>> = flowOf(emptyList())
            override suspend fun refreshFromDisk() {}
            override suspend fun stageEncryptMedia(items: List<MediaItem>): List<VaultMediaItem> = emptyList()
            override suspend fun stageEncryptMediaDetailed(items: List<MediaItem>): List<Pair<MediaItem, VaultMediaItem>> = emptyList()
            override suspend fun rollbackStaged(vaultIds: List<String>) {}
            override suspend fun restoreToPublicGallery(items: List<VaultMediaItem>): Int = 0
            override suspend fun deletePermanently(vaultIds: List<String>) {}
            override suspend fun decryptThumbnailBytes(vaultId: String): ByteArray? = null
            override suspend fun decryptMediaBytes(vaultId: String): ByteArray? = null
            override fun getEncryptedBlobFile(vaultId: String): File = File(app.filesDir, vaultId)
        }
        val vm = MediaViewerViewModel(
            initialMediaId = 1L,
            sourceScope = "timeline",
            appContext = app,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            exifResolver = LocalExifResolver(app, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(app, testDispatchers()),
            vaultMoveCoordinator = VaultMoveCoordinator(
                appContext = app,
                securityStore = SecurityPreferencesStore(app),
                vaultRepository = vaultRepo,
                mediaRepository = mediaRepo,
                dispatchers = testDispatchers(),
            ),
            dispatchers = testDispatchers(),
        )

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity).apply {
            setContent {
                QingGalleryTheme {
                    MediaViewerScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onEditMedia = { _, _ -> },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        activity.setContentView(composeView)
        val decor = activity.window.decorView
        val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        decor.measure(widthSpec, heightSpec)
        decor.layout(0, 0, 1080, 2400)

        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

        fun swipe(startX: Float, endX: Float, y: Float) {
            val baseTime = SystemClock.uptimeMillis()
            val steps = 5
            val down = MotionEvent.obtain(baseTime, baseTime, MotionEvent.ACTION_DOWN, startX, y, 0)
            decor.dispatchTouchEvent(down)
            down.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))

            for (i in 1..steps) {
                val x = startX + (endX - startX) * (i.toFloat() / steps)
                val ev = MotionEvent.obtain(baseTime, baseTime + i * 16L, MotionEvent.ACTION_MOVE, x, y, 0)
                decor.dispatchTouchEvent(ev)
                ev.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            }

            val up = MotionEvent.obtain(baseTime, baseTime + (steps + 1) * 16L, MotionEvent.ACTION_UP, endX, y, 0)
            decor.dispatchTouchEvent(up)
            up.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1200))
        }

        try {
            // Swipe off video page -> image page
            swipe(startX = 900f, endX = 150f, y = 1200f)
            assertEquals(1, vm.uiState.value.currentIndex)

            // Swipe back onto video page -> active video player attaches TextureView
            swipe(startX = 150f, endX = 900f, y = 1200f)
            assertEquals(0, vm.uiState.value.currentIndex)
            assertNotNull(findTextureView(decor))

            // Swipe off video page again -> confirms active video surface never traps horizontal swipe
            swipe(startX = 900f, endX = 150f, y = 1200f)
            assertEquals(1, vm.uiState.value.currentIndex)
        } finally {
            vm.viewModelScope.cancel()
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
