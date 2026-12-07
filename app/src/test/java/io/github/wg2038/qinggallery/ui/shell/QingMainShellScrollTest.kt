package io.github.wg2038.qinggallery.ui.shell

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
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
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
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

@OptIn(ExperimentalCoroutinesApi::class, DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
class QingMainShellScrollTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private class FakeMediaRepo(items: List<MediaItem>) : MediaRepository {
        private val itemsFlow = MutableStateFlow(items)
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState(indexedCount = items.size))
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observePagedTimelineMedia() = throw UnsupportedOperationException()
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = itemsFlow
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

    private class FakePrefsRepo : PreferencesRepository {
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

    private class FakeVaultRepo : LockedVaultRepository {
        override fun observeVaultItems(): Flow<List<VaultMediaItem>> = flowOf(emptyList())
        override suspend fun refreshFromDisk() {}
        override suspend fun stageEncryptMedia(items: List<MediaItem>): List<VaultMediaItem> = emptyList()
        override suspend fun stageEncryptMediaDetailed(items: List<MediaItem>): List<Pair<MediaItem, VaultMediaItem>> = emptyList()
        override suspend fun rollbackStaged(vaultIds: List<String>) {}
        override suspend fun restoreToPublicGallery(items: List<VaultMediaItem>): Int = 0
        override suspend fun deletePermanently(vaultIds: List<String>) {}
        override suspend fun decryptThumbnailBytes(vaultId: String): ByteArray? = null
        override suspend fun decryptMediaBytes(vaultId: String): ByteArray? = null
        override fun getEncryptedBlobFile(vaultId: String): File = File("/dev/null")
    }

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `both Photos and Albums tabs scroll vertically in QingMainShell`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe { ImageLoader.Builder(app).build() }

        val items = (1..60).map { i ->
            val bucketId = (i % 20).toLong() + 1L
            MediaItem(
                id = i.toLong(),
                contentUri = "content://media/$i",
                displayName = "IMG_$i.jpg",
                mimeType = "image/jpeg",
                mediaType = MediaType.IMAGE,
                dateTakenMillis = 1_700_000_000_000L - i * 86_400_000L,
                dateAddedSeconds = 1_700_000_000L,
                dateModifiedSeconds = 1_700_000_000L,
                sizeBytes = 1024L,
                width = 1000,
                height = 1000,
                durationMillis = 0L,
                bucketId = bucketId,
                bucketName = "Album_$bucketId",
                relativePath = "DCIM/Album_$bucketId/",
                isFavorite = false,
                isTrashed = false,
            )
        }
        val mediaRepo = FakeMediaRepo(items)
        val prefsRepo = FakePrefsRepo()
        val dispatchers = testDispatchers()
        val coordinator = VaultMoveCoordinator(
            appContext = app,
            securityStore = SecurityPreferencesStore(app),
            vaultRepository = FakeVaultRepo(),
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
        )
        val photosVm = PhotosViewModel(
            appContext = app,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            vaultMoveCoordinator = coordinator,
            dispatchers = dispatchers,
        )
        val collectionsVm = CollectionsViewModel(
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
            observeLazily = true,
        )

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        lateinit var photosGridState: LazyGridState
        lateinit var albumsGridState: LazyGridState
        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    photosGridState = rememberLazyGridState()
                    albumsGridState = rememberLazyGridState()
                    QingGalleryTheme {
                        QingMainShell(
                            photosViewModel = photosVm,
                            collectionsViewModel = collectionsVm,
                            onOpenMediaViewer = { _, _ -> },
                            onOpenQuickCollection = {},
                            onOpenAlbumBucket = {},
                            onOpenLockedVault = {},
                            onOpenPlacesMap = {},
                            onOpenSearch = {},
                            onOpenSettings = {},
                            modifier = Modifier.fillMaxSize(),
                            photosGridState = photosGridState,
                            albumsGridState = albumsGridState,
                        )
                    }
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1200, 2400)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

            fun verticalSwipe(startY: Float, endY: Float) {
                val baseTime = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(baseTime, baseTime, MotionEvent.ACTION_DOWN, 540f, startY, 0)
                decor.dispatchTouchEvent(down)
                down.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
                for (step in 1..6) {
                    val y = startY + (endY - startY) * (step / 6f)
                    val move = MotionEvent.obtain(baseTime, baseTime + step * 16L, MotionEvent.ACTION_MOVE, 540f, y, 0)
                    decor.dispatchTouchEvent(move)
                    move.recycle()
                    shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
                }
                val up = MotionEvent.obtain(baseTime, baseTime + 7 * 16L, MotionEvent.ACTION_UP, 540f, endY, 0)
                decor.dispatchTouchEvent(up)
                up.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(600))
            }

            // 1. Verify Photos tab scrolls vertically
            verticalSwipe(startY = 1600f, endY = 500f)
            assertTrue(
                "Photos tab should scroll vertically (idx=${photosGridState.firstVisibleItemIndex}, off=${photosGridState.firstVisibleItemScrollOffset})",
                photosGridState.firstVisibleItemIndex > 0 || photosGridState.firstVisibleItemScrollOffset > 0,
            )

            // Swipe up slightly so the floating bottom nav bar becomes visible again
            verticalSwipe(startY = 800f, endY = 1100f)

            // 2. Tap Albums tab near bottom nav bar
            val tapDown = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, 620f, 2240f, 0)
            decor.dispatchTouchEvent(tapDown)
            tapDown.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            val tapUp = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 620f, 2240f, 0)
            decor.dispatchTouchEvent(tapUp)
            tapUp.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

            assertTrue("Expected Albums tab to populate albums", collectionsVm.uiState.value.visibleAlbums.isNotEmpty())
            // 3. Verify Albums tab scrolls vertically
            verticalSwipe(startY = 1600f, endY = 400f)
            assertTrue(
                "Albums tab should scroll vertically (idx=${albumsGridState.firstVisibleItemIndex}, off=${albumsGridState.firstVisibleItemScrollOffset})",
                albumsGridState.firstVisibleItemIndex > 0 || albumsGridState.firstVisibleItemScrollOffset > 0,
            )

            // Swipe up slightly on Albums so the bottom nav bar reappears
            verticalSwipe(startY = 800f, endY = 1100f)

            // 4. Tap back to Photos tab and verify Photos tab STILL scrolls vertically
            val pDown = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, 340f, 2240f, 0)
            decor.dispatchTouchEvent(pDown)
            pDown.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            val pUp = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 340f, 2240f, 0)
            decor.dispatchTouchEvent(pUp)
            pUp.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(800))

            val beforeIdx = photosGridState.firstVisibleItemIndex
            val beforeOff = photosGridState.firstVisibleItemScrollOffset
            verticalSwipe(startY = 1600f, endY = 500f)
            assertTrue(
                "Photos tab should scroll after returning from Albums (before=$beforeIdx/$beforeOff, after=${photosGridState.firstVisibleItemIndex}/${photosGridState.firstVisibleItemScrollOffset})",
                photosGridState.firstVisibleItemIndex != beforeIdx || photosGridState.firstVisibleItemScrollOffset != beforeOff,
            )
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
