package io.github.wg2038.qinggallery.ui.map

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.R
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
    fun `aggregates offline city places and navigates to city media`() = runTest(testDispatcher) {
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
        val vm = PlacesMapViewModel(
            appContext = context,
            mediaRepository = repo,
            fallbackCityLabelRes = R.string.map_unknown_city,
            dispatchers = testDispatchers(),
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

        collectJob.cancel()
    }

    @Test
    fun `excludes geotagged items belonging to hidden buckets`() = runTest(testDispatcher) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val repo = FakeMediaRepo(
            listOf(
                geoItem(id = 1L, label = "杭州市 · 西湖区 · 中国").copy(bucketId = 10L),
                geoItem(id = 2L, label = "Tokyo · Japan", lat = 35.68, lon = 139.69).copy(bucketId = 99L),
            ),
        )
        val hiddenFlow = MutableStateFlow(setOf(99L))
        val vm = PlacesMapViewModel(
            appContext = context,
            mediaRepository = repo,
            fallbackCityLabelRes = R.string.map_unknown_city,
            dispatchers = testDispatchers(),
            hiddenBucketIds = hiddenFlow,
        )
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.totalGeotaggedCount)
        assertEquals(listOf("杭州市"), vm.uiState.value.cityPlaces.map { it.cityName })

        hiddenFlow.value = setOf(10L, 99L)
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.totalGeotaggedCount)
        assertEquals(0, vm.uiState.value.cityPlaces.size)
    }
}
