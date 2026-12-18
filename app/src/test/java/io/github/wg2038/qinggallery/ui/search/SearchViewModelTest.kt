package io.github.wg2038.qinggallery.ui.search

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
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> =
            MutableStateFlow(
                itemsFlow.value.filter {
                    !it.isTrashed && it.displayName.contains(rawQuery, ignoreCase = true)
                },
            )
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

    private class FakePrefsRepo(initialHidden: Set<Long>) : PreferencesRepository {
        val hiddenFlow = MutableStateFlow(initialHidden)
        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = hiddenFlow
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {
            hiddenFlow.value = if (hidden) hiddenFlow.value + bucketId else hiddenFlow.value - bucketId
        }
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setVideoDefaultMuted(muted: Boolean) {}
        override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
        override suspend fun setTrashRetentionDays(days: Int) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
    }

    private fun testItem(
        id: Long,
        bucketId: Long,
        bucketName: String,
        displayName: String,
        mediaType: MediaType = MediaType.IMAGE,
        locationLabel: String? = null,
        isFavorite: Boolean = false,
        isTrashed: Boolean = false,
    ) = MediaItem(
        id = id,
        contentUri = "content://media/$id",
        displayName = displayName,
        mimeType = if (mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg",
        mediaType = mediaType,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1000L,
        width = 100,
        height = 100,
        durationMillis = 0L,
        bucketId = bucketId,
        bucketName = bucketName,
        relativePath = "DCIM/$bucketName",
        isFavorite = isFavorite,
        isTrashed = isTrashed,
        locationLabel = locationLabel,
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
    fun `discovery metadata and live search results exclude hidden buckets and react to hidden changes`() = runTest(testDispatcher) {
        val visiblePhoto = testItem(
            id = 1L,
            bucketId = 10L,
            bucketName = "Camera",
            displayName = "receipt_visible.jpg",
            locationLabel = "Hangzhou",
            isFavorite = true,
        )
        val hiddenPhoto = testItem(
            id = 2L,
            bucketId = 99L,
            bucketName = "SecretFolder",
            displayName = "receipt_hidden.jpg",
            mediaType = MediaType.VIDEO,
            locationLabel = "HiddenCity",
            isFavorite = true,
        )
        val mediaRepo = FakeMediaRepo(listOf(visiblePhoto, hiddenPhoto))
        val prefsRepo = FakePrefsRepo(initialHidden = setOf(99L))
        var defaultDispatcherCalls = 0
        val delegate = testDispatcher
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = testDispatcher
            override val main: CoroutineDispatcher = testDispatcher
            @OptIn(InternalCoroutinesApi::class)
            override val default: CoroutineDispatcher = object : CoroutineDispatcher(), Delay {
                override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                    defaultDispatcherCalls++
                    delegate.dispatch(context, block)
                }

                override fun scheduleResumeAfterDelay(
                    timeMillis: Long,
                    continuation: CancellableContinuation<Unit>,
                ) {
                    (delegate as Delay).scheduleResumeAfterDelay(timeMillis, continuation)
                }

                override fun invokeOnTimeout(
                    timeMillis: Long,
                    block: Runnable,
                    context: kotlin.coroutines.CoroutineContext,
                ): DisposableHandle = (delegate as Delay).invokeOnTimeout(timeMillis, block, context)
            }
        }

        val vm = SearchViewModel(
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
        )
        advanceUntilIdle()

        // Discovery metadata ran upstream on default dispatcher and excluded bucket 99
        assertTrue(defaultDispatcherCalls > 0)
        val discoveryState = vm.uiState.value
        assertEquals(listOf("Hangzhou"), discoveryState.locations.map { it.label })
        assertEquals(listOf("Camera"), discoveryState.folderChips.map { it.bucketName })
        assertFalse(discoveryState.suggestions.any { it.contains("HiddenCity") || it.contains("SecretFolder") })

        // Text query matching FTS must filter out hidden item 2
        vm.onIntent(SearchIntent.QueryChanged("receipt"))
        advanceTimeBy(150L)
        advanceUntilIdle()
        assertEquals(listOf(1L), vm.uiState.value.results.map { it.id })

        // Structured metadata-only query ("视频") must also filter out hidden video item 2
        vm.onIntent(SearchIntent.QueryChanged("视频"))
        advanceTimeBy(150L)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.results.isEmpty())

        // Unhiding bucket 99 dynamically reveals hidden video and metadata
        prefsRepo.setBucketHidden(99L, false)
        advanceUntilIdle()
        assertEquals(listOf(2L), vm.uiState.value.results.map { it.id })
        assertTrue(vm.uiState.value.folderChips.any { it.bucketName == "SecretFolder" })
    }

    @Test
    fun `suggestions and date chips follow the injected app locale instead of hardcoded chinese`() = runTest(testDispatcher) {
        val item = testItem(
            id = 1L,
            bucketId = 10L,
            bucketName = "Camera",
            displayName = "receipt.jpg",
        )
        val mediaRepo = FakeMediaRepo(listOf(item))
        val prefsRepo = FakePrefsRepo(initialHidden = emptySet())

        val vm = SearchViewModel(
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = object : DispatcherProvider {
                override val io: CoroutineDispatcher = testDispatcher
                override val main: CoroutineDispatcher = testDispatcher
                override val default: CoroutineDispatcher = testDispatcher
            },
            appLocaleProvider = { Locale.US },
            quickSuggestionsProvider = { listOf("screenshots", "videos", "favorites") },
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.suggestions.contains("videos"))
        assertFalse(state.suggestions.any { it == "视频" || it == "截图" || it == "收藏" })
        assertTrue(state.quickDateChips.isNotEmpty())
        assertTrue(state.quickDateChips.all { it.matches(Regex("""\d{4}-\d{2}""")) })
    }

    @Test
    fun `selecting a folder chip named after a search keyword filters strictly by bucketId until query is edited`() = runTest(testDispatcher) {
        val photoInVideosFolder = testItem(
            id = 1L,
            bucketId = 42L,
            bucketName = "Videos",
            displayName = "cover.jpg",
            mediaType = MediaType.IMAGE,
        )
        val videoInCameraFolder = testItem(
            id = 2L,
            bucketId = 10L,
            bucketName = "Camera",
            displayName = "clip.mp4",
            mediaType = MediaType.VIDEO,
        )
        val mediaRepo = FakeMediaRepo(listOf(photoInVideosFolder, videoInCameraFolder))
        val prefsRepo = FakePrefsRepo(initialHidden = emptySet())

        val vm = SearchViewModel(
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = object : DispatcherProvider {
                override val io: CoroutineDispatcher = testDispatcher
                override val main: CoroutineDispatcher = testDispatcher
                override val default: CoroutineDispatcher = testDispatcher
            },
        )
        advanceUntilIdle()

        // Selecting the "Videos" folder chip must match only bucket 42, not global MediaType.VIDEO
        vm.onIntent(SearchIntent.SelectBucketFilter(bucketId = 42L, bucketName = "Videos"))
        advanceTimeBy(150L)
        advanceUntilIdle()
        assertEquals(42L, vm.uiState.value.selectedBucketId)
        assertEquals(listOf(1L), vm.uiState.value.results.map { it.id })

        // Editing the query clears the bucket filter and falls back to normal keyword parsing
        vm.onIntent(SearchIntent.QueryChanged("Videos"))
        advanceTimeBy(150L)
        advanceUntilIdle()
        assertNull(vm.uiState.value.selectedBucketId)
        assertEquals(listOf(2L), vm.uiState.value.results.map { it.id })
    }

    @Test
    fun `falls back to active-media substring matching when FTS returns empty`() = runTest(testDispatcher) {
        val visiblePhoto = testItem(
            id = 1L,
            bucketId = 10L,
            bucketName = "Camera",
            displayName = "IMG_vacation_001.jpg",
        )
        val hiddenPhoto = testItem(
            id = 2L,
            bucketId = 99L,
            bucketName = "Secret",
            displayName = "IMG_vacation_002.jpg",
        )
        val mediaRepo = object : MediaRepository by FakeMediaRepo(listOf(visiblePhoto, hiddenPhoto)) {
            private val items = MutableStateFlow(listOf(visiblePhoto, hiddenPhoto))
            override fun observeActiveMedia(): Flow<List<MediaItem>> = items
            // Simulate FTS prefix index missing a mid-word substring.
            override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
        }
        val prefsRepo = FakePrefsRepo(initialHidden = setOf(99L))
        val vm = SearchViewModel(
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = object : DispatcherProvider {
                override val io: CoroutineDispatcher = testDispatcher
                override val main: CoroutineDispatcher = testDispatcher
                override val default: CoroutineDispatcher = testDispatcher
            },
        )
        advanceUntilIdle()

        vm.onIntent(SearchIntent.QueryChanged("cation"))
        advanceTimeBy(150L)
        advanceUntilIdle()

        assertEquals(listOf(1L), vm.uiState.value.results.map { it.id })
    }

}
