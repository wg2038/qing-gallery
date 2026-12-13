package io.github.wg2038.qinggallery.ui.photos

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PhotosViewModelTimelineProjectionTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = itemsFlow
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

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun sampleItem(id: Long) = MediaItem(
        id = id,
        contentUri = "content://media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = 1080,
        height = 1920,
        durationMillis = 0L,
        bucketId = 10L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = false,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `hasSameTimelineProjection ignores geocoding metadata and detects display-affecting changes`() {
        val base = listOf(sampleItem(1L), sampleItem(2L))
        val geoUpdated = listOf(
            base[0].copy(
                latitude = 31.23,
                longitude = 121.47,
                locationLabel = "Shanghai",
                locationLocale = "zh-Hans",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            ),
            base[1].copy(geocodeStatus = MediaItem.GEOCODE_NO_GPS),
        )
        assertTrue(hasSameTimelineProjection(base, geoUpdated))

        assertFalse(hasSameTimelineProjection(base, listOf(base[0].copy(isFavorite = true), base[1])))
        assertFalse(hasSameTimelineProjection(base, listOf(base[0].copy(dateModifiedSeconds = 1_700_000_999L), base[1])))
        assertFalse(hasSameTimelineProjection(base, listOf(base[0])))
        assertFalse(hasSameTimelineProjection(base, base + sampleItem(3L)))
    }

    @Test
    fun `geocode metadata updates do not rebuild timeline whereas favorite, mtime, and list changes do`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val initial = listOf(sampleItem(1L), sampleItem(2L))
        val repo = FakeMediaRepo(initial)
        val vm = PhotosViewModel(
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            dispatchers = testDispatchers(),
        )

        runCurrent()
        assertEquals(1, vm.timelineBuildCount)
        val initialFeed = vm.uiState.value.timelineFeed

        // Background ReverseGeocodeWorker batch updates only geo fields -> zero timeline rebuilds.
        repo.itemsFlow.value = listOf(
            initial[0].copy(
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "Shanghai",
                locationLocale = "en",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            ),
            initial[1].copy(
                geocodeStatus = MediaItem.GEOCODE_NO_GPS,
            ),
        )
        runCurrent()
        assertEquals(1, vm.timelineBuildCount)
        assertSame(initialFeed, vm.uiState.value.timelineFeed)

        // Favorite toggle -> must rebuild timeline.
        repo.itemsFlow.value = repo.itemsFlow.value.mapIndexed { idx, item ->
            if (idx == 0) item.copy(isFavorite = true) else item
        }
        runCurrent()
        assertEquals(2, vm.timelineBuildCount)

        // Modified timestamp change -> must rebuild timeline.
        repo.itemsFlow.value = repo.itemsFlow.value.mapIndexed { idx, item ->
            if (idx == 1) item.copy(dateModifiedSeconds = item.dateModifiedSeconds + 10L) else item
        }
        runCurrent()
        assertEquals(3, vm.timelineBuildCount)

        // Adding / removing items -> must rebuild timeline.
        repo.itemsFlow.value = repo.itemsFlow.value + sampleItem(3L)
        runCurrent()
        assertEquals(4, vm.timelineBuildCount)

        repo.itemsFlow.value = repo.itemsFlow.value.dropLast(1)
        runCurrent()
        assertEquals(5, vm.timelineBuildCount)
    }
}
