package io.github.wg2038.qinggallery.ui.map

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import io.github.wg2038.qinggallery.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlacesMapViewModelTest {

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

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun geoItem(
        id: Long,
        label: String?,
        lat: Double? = 30.27,
        lon: Double? = 120.15,
        trashed: Boolean = false,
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
        width = 1000,
        height = 1000,
        durationMillis = 0L,
        bucketId = 10L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = trashed,
        latitude = lat,
        longitude = lon,
        locationLabel = label,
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
    fun `aggregates offline city places, navigates to city media, and triggers location scan`() = runTest(testDispatcher) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val repo = FakeMediaRepo(
            listOf(
                geoItem(id = 1L, label = "杭州市 · 西湖区 · 中国"),
                geoItem(id = 2L, label = "杭州市 · 滨江区 · 中国"),
                geoItem(id = 3L, label = "Tokyo · Japan", lat = 35.68, lon = 139.69),
                geoItem(id = 4L, label = null, lat = null, lon = null),
                geoItem(id = 5L, label = "杭州市", trashed = true),
            ),
        )
        val runningFlow = MutableStateFlow(false)
        val vm = PlacesMapViewModel(
            appContext = context,
            mediaRepository = repo,
            fallbackCityLabelRes = R.string.map_unknown_city,
            dispatchers = testDispatchers(),
            locationScanRunning = runningFlow,
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(3, state.totalGeotaggedCount)
        assertEquals(2, state.cityPlaces.size)
        assertEquals("杭州市", state.cityPlaces[0].cityName)
        assertEquals(2, state.cityPlaces[0].items.size)

        val collected = mutableListOf<PlacesMapEffect>()
        val collectJob = launch {
            vm.effects.collect { collected += it }
        }

        vm.onIntent(PlacesMapIntent.OpenCityGroup(state.cityPlaces[0]))
        runCurrent()
        assertEquals(
            PlacesMapEffect.NavigateToCityMedia(
                placeKey = state.cityPlaces[0].id,
                cityTitle = "杭州市",
            ),
            collected.first(),
        )

        vm.onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true))
        runCurrent()
        assertEquals(
            PlacesMapEffect.ScheduleLocationScan(resetMissing = true),
            collected.last(),
        )

        // The scan indicator mirrors the real worker state instead of a fixed delay.
        runningFlow.value = true
        runCurrent()
        assertTrue(vm.uiState.value.isScanning)

        runningFlow.value = false
        runCurrent()
        assertFalse(vm.uiState.value.isScanning)

        collectJob.cancel()
    }

    @Test
    fun `granting media location permission enters scanning synchronously in the same update`() = runTest(testDispatcher) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val repo = FakeMediaRepo(emptyList())
        val runningFlow = MutableStateFlow(false)
        val vm = PlacesMapViewModel(
            appContext = context,
            mediaRepository = repo,
            fallbackCityLabelRes = R.string.map_unknown_city,
            dispatchers = testDispatchers(),
            locationScanRunning = runningFlow,
        )
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasMediaLocationPermission)
        assertFalse(vm.uiState.value.isScanning)

        val collected = mutableListOf<PlacesMapEffect>()
        val collectJob = launch {
            vm.effects.collect { collected += it }
        }

        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        vm.onIntent(PlacesMapIntent.RefreshLocationPermission)

        // No scheduler advance and no WorkManager RUNNING emission yet: the grant frame must
        // already be in scanning state so the empty state cannot flash in between.
        assertTrue(vm.uiState.value.hasMediaLocationPermission)
        assertTrue(vm.uiState.value.isScanning)
        assertTrue(vm.uiState.value.cityPlaces.isEmpty())

        runCurrent()
        assertEquals(
            PlacesMapEffect.ScheduleLocationScan(resetMissing = true),
            collected.last(),
        )

        collectJob.cancel()
    }
}
