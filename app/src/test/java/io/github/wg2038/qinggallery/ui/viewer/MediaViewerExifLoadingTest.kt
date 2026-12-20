package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.ImageHistogram
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaViewerExifLoadingTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        val locationWrites = mutableListOf<LocationWrite>()

        data class LocationWrite(
            val id: Long,
            val latitude: Double?,
            val longitude: Double?,
            val locationLabel: String?,
        )

        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = itemsFlow
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
        override suspend fun removeDeletedIds(ids: List<Long>) {}
        override suspend fun updateLocationMetadata(
            id: Long,
            latitude: Double?,
            longitude: Double?,
            locationLabel: String?,
        ) {
            locationWrites += LocationWrite(id, latitude, longitude, locationLabel)
            itemsFlow.value = itemsFlow.value.map {
                if (it.id == id) {
                    it.copy(latitude = latitude, longitude = longitude, locationLabel = locationLabel)
                } else {
                    it
                }
            }
        }
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(
            id: Long,
            latitude: Double?,
            longitude: Double?,
            locationLabel: String?,
            geocodeStatus: Int,
        ) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun markLocationLabelsStale() {}
        override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
        override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
    }

    private object FakePrefsRepo : PreferencesRepository {
        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(false)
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
    }

    private class FakeExifResolver(
        context: Application,
        dispatchers: DispatcherProvider,
        private val resolveHandler: suspend (MediaItem) -> ExifMetadata,
        private val enrichHandler: suspend (MediaItem, LocalExifResolver.ExifBasicResolution) -> ExifMetadata =
            { _, basic -> basic.metadata },
        private val geocodeHandler: suspend (Double, Double) -> String?,
    ) : LocalExifResolver(context, dispatchers) {
        var basicCallCount = 0
        var enrichCallCount = 0
        var geocodeCallCount = 0

        override suspend fun resolveBasic(item: MediaItem): ExifBasicResolution {
            basicCallCount++
            return ExifBasicResolution(
                metadata = resolveHandler(item),
                sourceXmp = null,
                isRaw = item.isRaw,
                isAnimatedOrGif = item.isAnimatedOrGif,
            )
        }

        override suspend fun enrichMetadata(
            item: MediaItem,
            basic: ExifBasicResolution,
        ): ExifMetadata {
            enrichCallCount++
            return enrichHandler(item, basic)
        }

        override suspend fun reverseGeocodeLocation(latitude: Double, longitude: Double): String? {
            geocodeCallCount++
            return geocodeHandler(latitude, longitude)
        }
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun gpsItem(
        id: Long,
        latitude: Double? = 31.2304,
        longitude: Double? = 121.4737,
        locationLabel: String? = null,
    ) = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = 4000,
        height = 3000,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = false,
        latitude = latitude,
        longitude = longitude,
        locationLabel = locationLabel,
    )

    private fun fakeMetadata(item: MediaItem, lat: Double? = 31.2304, lon: Double? = 121.4737) =
        ExifMetadata(
            mediaId = item.id,
            displayName = item.displayName,
            mimeType = item.mimeType,
            dateTimeFormatted = "2023-11-14 22:13",
            resolutionText = "4000 × 3000",
            aspectRatioText = "4:3",
            megapixelsText = "12 MP",
            fileSizeFormatted = "1 KB",
            cameraName = "Camera",
            apertureFormatted = "f/1.8",
            shutterSpeedFormatted = "1/120 s",
            isoFormatted = "ISO 100",
            focalLengthFormatted = "24 mm",
            latitude = lat,
            longitude = lon,
            coordinatesFormatted = if (lat != null && lon != null) "31.2304, 121.4737" else null,
            resolvedLocation = item.locationLabel,
            storagePathText = "DCIM/Camera/${item.displayName}",
            isUltraHdr = false,
            isRaw = false,
            colorSpaceLabel = "sRGB",
        )

    private fun createViewModel(
        repo: FakeMediaRepo,
        resolver: FakeExifResolver,
        initialId: Long = 1L,
    ): MediaViewerViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dispatchers = testDispatchers()
        return MediaViewerViewModel(
            initialMediaId = initialId,
            sourceScope = "timeline",
            appContext = app,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo,
            exifResolver = resolver,
            motionPhotoExtractor = MotionPhotoExtractor(app, dispatchers),
            dispatchers = dispatchers,
        )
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
    fun `opening EXIF sheet renders local metadata immediately while enrichment and reverse geocoding are still pending`() =
        runTest(testDispatcher) {
            val item = gpsItem(1L, latitude = 31.2304, longitude = 121.4737, locationLabel = null)
            val enrichGate = CompletableDeferred<ExifMetadata>()
            val geocodeGate = CompletableDeferred<String?>()
            val repo = FakeMediaRepo(listOf(item))
            val resolver = FakeExifResolver(
                context = ApplicationProvider.getApplicationContext(),
                dispatchers = testDispatchers(),
                resolveHandler = { target -> fakeMetadata(target) },
                enrichHandler = { _, _ -> enrichGate.await() },
                geocodeHandler = { _, _ -> geocodeGate.await() },
            )
            val vm = createViewModel(repo, resolver)
            runCurrent()

            vm.onIntent(MediaViewerIntent.OpenExifSheet)
            runCurrent()

            assertFalse(vm.uiState.value.isLoadingExif)
            assertTrue(vm.uiState.value.isEnrichingExif)
            assertTrue(vm.uiState.value.showExifHistogramPlaceholder)
            val immediate = vm.uiState.value.currentExif
            assertNotNull(immediate)
            assertEquals("31.2304, 121.4737", immediate?.coordinatesFormatted)
            assertNull(immediate?.resolvedLocation)
            assertEquals(1, resolver.enrichCallCount)
            assertEquals(1, resolver.geocodeCallCount)

            geocodeGate.complete("Shanghai")
            runCurrent()

            assertEquals("Shanghai", vm.uiState.value.currentExif?.resolvedLocation)
            assertEquals(
                listOf(FakeMediaRepo.LocationWrite(1L, 31.2304, 121.4737, "Shanghai")),
                repo.locationWrites,
            )

            val histogram = ImageHistogram(
                luma = listOf(0.1f, 0.8f),
                red = listOf(0.2f, 0.7f),
                green = listOf(0.3f, 0.6f),
                blue = listOf(0.4f, 0.5f),
            )
            enrichGate.complete(fakeMetadata(item).copy(histogram = histogram, colorSpaceLabel = "Display P3"))
            runCurrent()

            assertFalse(vm.uiState.value.isEnrichingExif)
            assertFalse(vm.uiState.value.showExifHistogramPlaceholder)
            assertEquals("Display P3", vm.uiState.value.currentExif?.colorSpaceLabel)
            assertEquals(histogram, vm.uiState.value.currentExif?.histogram)
            assertEquals("Shanghai", vm.uiState.value.currentExif?.resolvedLocation)
        }

    @Test
    fun `opening EXIF sheet reuses an in-flight preload instead of cancelling and restarting resolveBasic`() =
        runTest(testDispatcher) {
            val item = gpsItem(1L, latitude = null, longitude = null, locationLabel = null)
            val resolveGate = CompletableDeferred<ExifMetadata>()
            val repo = FakeMediaRepo(listOf(item))
            val resolver = FakeExifResolver(
                context = ApplicationProvider.getApplicationContext(),
                dispatchers = testDispatchers(),
                resolveHandler = { _ -> resolveGate.await() },
                geocodeHandler = { _, _ -> null },
            )
            val vm = createViewModel(repo, resolver)
            runCurrent()

            advanceTimeBy(300L)
            runCurrent()
            assertEquals(1, resolver.basicCallCount)

            vm.onIntent(MediaViewerIntent.OpenExifSheet)
            runCurrent()
            assertEquals(1, resolver.basicCallCount)
            assertTrue(vm.uiState.value.isLoadingExif)

            resolveGate.complete(fakeMetadata(item, lat = null, lon = null))
            runCurrent()
            assertFalse(vm.uiState.value.isLoadingExif)
            assertEquals(1L, vm.uiState.value.currentExif?.mediaId)
            assertEquals(1, resolver.basicCallCount)
        }

    @Test
    fun `failed reverse geocode does not overwrite existing DB location metadata`() =
        runTest(testDispatcher) {
            val item = gpsItem(1L, latitude = 31.2304, longitude = 121.4737, locationLabel = null)
            val repo = FakeMediaRepo(listOf(item))
            val resolver = FakeExifResolver(
                context = ApplicationProvider.getApplicationContext(),
                dispatchers = testDispatchers(),
                resolveHandler = { target -> fakeMetadata(target) },
                geocodeHandler = { _, _ -> null },
            )
            val vm = createViewModel(repo, resolver)
            runCurrent()

            vm.onIntent(MediaViewerIntent.OpenExifSheet)
            runCurrent()

            assertTrue(repo.locationWrites.isEmpty())
            assertNull(vm.uiState.value.currentExif?.resolvedLocation)
        }

    @Test
    fun `repository location update patches open EXIF sheet without waiting for geocoder`() =
        runTest(testDispatcher) {
            val item = gpsItem(1L, latitude = 31.2304, longitude = 121.4737, locationLabel = null)
            val geocodeGate = CompletableDeferred<String?>()
            val repo = FakeMediaRepo(listOf(item))
            val resolver = FakeExifResolver(
                context = ApplicationProvider.getApplicationContext(),
                dispatchers = testDispatchers(),
                resolveHandler = { target -> fakeMetadata(target) },
                geocodeHandler = { _, _ -> geocodeGate.await() },
            )
            val vm = createViewModel(repo, resolver)
            runCurrent()

            vm.onIntent(MediaViewerIntent.OpenExifSheet)
            runCurrent()
            assertNull(vm.uiState.value.currentExif?.resolvedLocation)

            repo.itemsFlow.value = listOf(item.copy(locationLabel = "Hangzhou"))
            runCurrent()

            assertEquals("Hangzhou", vm.uiState.value.currentExif?.resolvedLocation)
        }

    @Test
    fun `late reverse geocode result from previous page does not leak into next page`() =
        runTest(testDispatcher) {
            val first = gpsItem(1L, latitude = 31.2304, longitude = 121.4737, locationLabel = null)
            val second = gpsItem(2L, latitude = 39.9042, longitude = 116.4074, locationLabel = null)
            val firstGeocode = CompletableDeferred<String?>()
            val secondGeocode = CompletableDeferred<String?>()
            val repo = FakeMediaRepo(listOf(first, second))
            val resolver = FakeExifResolver(
                context = ApplicationProvider.getApplicationContext(),
                dispatchers = testDispatchers(),
                resolveHandler = { target ->
                    if (target.id == 1L) fakeMetadata(target, 31.2304, 121.4737)
                    else fakeMetadata(target, 39.9042, 116.4074)
                },
                geocodeHandler = { lat, _ ->
                    if (lat < 35.0) firstGeocode.await() else secondGeocode.await()
                },
            )
            val vm = createViewModel(repo, resolver)
            runCurrent()

            vm.onIntent(MediaViewerIntent.OpenExifSheet)
            runCurrent()
            vm.onIntent(MediaViewerIntent.PageChanged(1))
            runCurrent()

            firstGeocode.complete("Shanghai")
            runCurrent()
            assertEquals(2L, vm.uiState.value.currentExif?.mediaId)
            assertNull(vm.uiState.value.currentExif?.resolvedLocation)

            secondGeocode.complete("Beijing")
            runCurrent()
            assertEquals("Beijing", vm.uiState.value.currentExif?.resolvedLocation)
        }
}
