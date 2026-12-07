package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class, DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
class PhotoPagerSwipeTest {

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

    private fun testPhoto(id: Long) = MediaItem(
        id = id,
        bucketId = 1L,
        bucketName = "Camera",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        width = 1080,
        height = 1920,
        sizeBytes = 1024L,
        dateTakenMillis = 1_700_000_000_000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        durationMillis = 0L,
        relativePath = "DCIM/Camera/",
        contentUri = "content://media/external/file/$id",
        isFavorite = false,
        isTrashed = false,
        trashedAtMillis = null,
    )

    private fun createViewModel(
        app: Application,
        items: List<MediaItem>,
        timelineFlow: Flow<List<MediaItem>> = flowOf(items),
    ): MediaViewerViewModel {
        val mediaRepo = object : MediaRepository {
            override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
            override fun observeTimelineMedia(): Flow<List<MediaItem>> = timelineFlow
            override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = timelineFlow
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
        return MediaViewerViewModel(
            initialMediaId = items.first().id,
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
    }

    private fun performHorizontalSwipe(
        decor: View,
        activity: ComponentActivity,
        startX: Float,
        endX: Float,
        y: Float,
        preDragHoldMs: Long = 0L,
    ) {
        val baseTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(baseTime, baseTime, MotionEvent.ACTION_DOWN, startX, y, 0)
        decor.dispatchTouchEvent(down)
        down.recycle()
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16L + preDragHoldMs))

        val steps = 5
        val moveStartOffset = 16L + preDragHoldMs
        for (i in 1..steps) {
            val x = startX + (endX - startX) * (i.toFloat() / steps)
            val ev = MotionEvent.obtain(
                baseTime,
                baseTime + moveStartOffset + i * 16L,
                MotionEvent.ACTION_MOVE,
                x,
                y,
                0,
            )
            decor.dispatchTouchEvent(ev)
            ev.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
        }

        val up = MotionEvent.obtain(
            baseTime,
            baseTime + moveStartOffset + (steps + 1) * 16L,
            MotionEvent.ACTION_UP,
            endX,
            y,
            0,
        )
        decor.dispatchTouchEvent(up)
        up.recycle()
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1200))
    }

    @Test
    fun `photo opens with hero bounds and swipes horizontally both during enter and after brief finger hold`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val items = listOf(testPhoto(1L), testPhoto(2L), testPhoto(3L))
        val vm = createViewModel(app, items)
        val boundsRegistry = ViewerSharedBoundsRegistry().apply {
            register(1L, Rect(40f, 300f, 360f, 620f))
            register(2L, Rect(380f, 300f, 700f, 620f))
            register(3L, Rect(720f, 300f, 1040f, 620f))
            isViewerActive = true
        }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity).apply {
            setContent {
                QingGalleryTheme {
                    CompositionLocalProvider(LocalViewerBoundsRegistry provides boundsRegistry) {
                        MediaViewerScreen(
                            viewModel = vm,
                            onNavigateBack = {},
                            onEditMedia = { _, _ -> },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        activity.setContentView(composeView)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 1080, 2400)

        try {
            // Swipe immediately (~50ms after open, while hero shared-bounds enter is active)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(48))
            performHorizontalSwipe(decor, activity, startX = 900f, endX = 150f, y = 1200f)
            assertEquals(1, vm.uiState.value.currentIndex)

            // Pause >= 480ms (> longPressTimeoutMillis) on a regular photo before swiping
            performHorizontalSwipe(
                decor = decor,
                activity = activity,
                startX = 900f,
                endX = 150f,
                y = 1200f,
                preDragHoldMs = 480L,
            )
            assertEquals(2, vm.uiState.value.currentIndex)

            // Swipe back
            performHorizontalSwipe(decor, activity, startX = 150f, endX = 900f, y = 1200f)
            assertEquals(1, vm.uiState.value.currentIndex)
        } finally {
            vm.viewModelScope.cancel()
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `active pager scroll prevents ZoomableMediaPage from hijacking gesture into vertical dismiss`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var capturedPagerState: PagerState? = null
        var maxDismissProgress = 0f
        val heroState = HeroViewerTransitionState().apply {
            enterReady = true
            isEnterAnimating = false
        }
        val items = listOf(testPhoto(10L), testPhoto(20L))

        val composeView = ComposeView(activity).apply {
            setContent {
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { items.size })
                capturedPagerState = pagerState
                Box(modifier = Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        key = { page -> items[page].id },
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        ZoomableMediaPage(
                            media = items[page],
                            isActivePage = page == pagerState.currentPage,
                            isMuted = true,
                            autoPlayVideo = false,
                            showChrome = false,
                            onToggleChrome = {},
                            onToggleMute = {},
                            onDragDismissProgress = { progress ->
                                if (progress > maxDismissProgress) maxDismissProgress = progress
                            },
                            onDismiss = {},
                            onOpenExifSheet = {},
                            heroTransition = heroState,
                            isPagerScrolling = { pagerState.isScrollInProgress },
                        )
                    }
                }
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

        try {
            val baseTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(baseTime, baseTime, MotionEvent.ACTION_DOWN, 900f, 1200f, 0)
            decor.dispatchTouchEvent(down)
            down.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))

            // Start horizontal scroll, then drift downward slightly
            val moves = listOf(
                820f to 1200f,
                740f to 1200f,
                640f to 1280f,
                500f to 1320f,
                300f to 1340f,
            )
            moves.forEachIndexed { idx, (x, y) ->
                val ev = MotionEvent.obtain(baseTime, baseTime + (idx + 1) * 16L, MotionEvent.ACTION_MOVE, x, y, 0)
                decor.dispatchTouchEvent(ev)
                ev.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            }
            val up = MotionEvent.obtain(baseTime, baseTime + 112L, MotionEvent.ACTION_UP, 300f, 1340f, 0)
            decor.dispatchTouchEvent(up)
            up.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

            assertEquals(1, capturedPagerState?.currentPage)
            assertEquals(0f, maxDismissProgress, 0.001f)
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `first swipe after the hero enter has settled pages the grid`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val items = listOf(testPhoto(1L), testPhoto(2L), testPhoto(3L))
        val vm = createViewModel(app, items)
        val boundsRegistry = ViewerSharedBoundsRegistry().apply {
            register(1L, Rect(40f, 300f, 360f, 620f))
            isViewerActive = true
        }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity).apply {
            setContent {
                QingGalleryTheme {
                    CompositionLocalProvider(LocalViewerBoundsRegistry provides boundsRegistry) {
                        MediaViewerScreen(
                            viewModel = vm,
                            onNavigateBack = {},
                            onEditMedia = { _, _ -> },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        activity.setContentView(composeView)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 1080, 2400)

        try {
            // Let the hero enter animation and the motion photo probe fully settle first.
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(3000))
            performHorizontalSwipe(decor, activity, startX = 900f, endX = 150f, y = 1200f)
            assertEquals(1, vm.uiState.value.currentIndex)
        } finally {
            vm.viewModelScope.cancel()
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `finger held past the long press timeout still swipes the pager`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val items = listOf(testPhoto(1L), testPhoto(2L), testPhoto(3L))
        val vm = createViewModel(app, items)
        val boundsRegistry = ViewerSharedBoundsRegistry().apply {
            register(1L, Rect(40f, 300f, 360f, 620f))
            isViewerActive = true
        }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity).apply {
            setContent {
                QingGalleryTheme {
                    CompositionLocalProvider(LocalViewerBoundsRegistry provides boundsRegistry) {
                        MediaViewerScreen(
                            viewModel = vm,
                            onNavigateBack = {},
                            onEditMedia = { _, _ -> },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        activity.setContentView(composeView)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 1080, 2400)

        try {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(600))
            // Rest the finger well past longPressTimeoutMillis before dragging, which is how the
            // first swipe after opening a photo usually starts.
            performHorizontalSwipe(
                decor = decor,
                activity = activity,
                startX = 900f,
                endX = 150f,
                y = 1200f,
                preDragHoldMs = 700L,
            )
            assertEquals(1, vm.uiState.value.currentIndex)
        } finally {
            vm.viewModelScope.cancel()
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `a library emission in the middle of the drag does not cancel the swipe`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val items = listOf(testPhoto(1L), testPhoto(2L), testPhoto(3L))
        val timeline = MutableStateFlow(items)
        val vm = createViewModel(app, items, timelineFlow = timeline)
        val boundsRegistry = ViewerSharedBoundsRegistry().apply {
            register(1L, Rect(40f, 300f, 360f, 620f))
            isViewerActive = true
        }

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity).apply {
            setContent {
                QingGalleryTheme {
                    CompositionLocalProvider(LocalViewerBoundsRegistry provides boundsRegistry) {
                        MediaViewerScreen(
                            viewModel = vm,
                            onNavigateBack = {},
                            onEditMedia = { _, _ -> },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        activity.setContentView(composeView)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 1080, 2400)

        try {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(600))

            val baseTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(baseTime, baseTime, MotionEvent.ACTION_DOWN, 900f, 1200f, 0)
            decor.dispatchTouchEvent(down)
            down.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))

            val firstMove = MotionEvent.obtain(baseTime, baseTime + 16L, MotionEvent.ACTION_MOVE, 700f, 1200f, 0)
            decor.dispatchTouchEvent(firstMove)
            firstMove.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))

            // Room invalidation (geocode batch, content observer) re-emits the library mid-drag.
            timeline.value = items.map { it.copy() }
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))

            listOf(500f, 300f, 150f).forEachIndexed { idx, x ->
                val ev = MotionEvent.obtain(
                    baseTime,
                    baseTime + (idx + 2) * 16L,
                    MotionEvent.ACTION_MOVE,
                    x,
                    1200f,
                    0,
                )
                decor.dispatchTouchEvent(ev)
                ev.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            }
            val up = MotionEvent.obtain(baseTime, baseTime + 96L, MotionEvent.ACTION_UP, 150f, 1200f, 0)
            decor.dispatchTouchEvent(up)
            up.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1200))

            assertEquals(1, vm.uiState.value.currentIndex)
        } finally {
            vm.viewModelScope.cancel()
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
