package io.github.wg2038.qinggallery.ui.search

import android.net.Uri
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.FaceModelState
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaOcrRecord
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.PersonCluster
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.AiRepository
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observePagedTimelineMedia() = throw UnsupportedOperationException()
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
        override suspend fun updateDHash(id: Long, dHash: Long) {}
        override suspend fun getImagesMissingDHash(limit: Int): List<MediaItem> = emptyList()
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
        override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
    }

    private class FakeAiRepo : AiRepository {
        override val modelState: StateFlow<FaceModelState> = MutableStateFlow(FaceModelState.NotInstalled)
        override fun observeOcrRecord(mediaId: Long): Flow<MediaOcrRecord?> = flowOf(null)
        override fun observeAllOcrTexts(): Flow<List<MediaOcrRecord>> = flowOf(emptyList())
        override fun observeVisiblePeople(): Flow<List<PersonCluster>> = flowOf(emptyList())
        override fun observePersonMedia(clusterId: Long): Flow<List<MediaItem>> = flowOf(emptyList())
        override fun observePersonCluster(clusterId: Long): Flow<PersonCluster?> = flowOf(null)
        override fun observeIndexedOcrCount(): Flow<Int> = flowOf(0)
        override fun observeDetectedFaceMediaCount(): Flow<Int> = flowOf(0)
        override suspend fun searchOcrMediaIds(query: String): List<Long> = listOf(1L, 2L)
        override suspend fun searchPeopleMediaIds(query: String): List<Long> = listOf(2L)
        override suspend fun indexSingleMediaOcr(item: MediaItem): MediaOcrRecord? = null
        override suspend fun runIncrementalOcrBatch(limit: Int): Int = 0
        override suspend fun runIncrementalFaceBatch(limit: Int): Int = 0
        override suspend fun reclusterAllFaces() {}
        override suspend fun renamePerson(clusterId: Long, name: String) {}
        override suspend fun mergePersons(sourceClusterIds: List<Long>, targetClusterId: Long) {}
        override suspend fun setPersonHidden(clusterId: Long, hidden: Boolean) {}
        override suspend fun downloadFaceModel(): Boolean = false
        override fun cancelFaceModelDownload() {}
        override suspend fun importFaceModel(uri: Uri): Boolean = false
        override suspend fun deleteFaceModel() {}
        override suspend fun purgeMediaIds(mediaIds: List<Long>) {}
        override suspend fun resetAllAiIndexes() {}
    }

    private class FakePrefsRepo(initialHidden: Set<Long>) : PreferencesRepository {
        val hiddenFlow = MutableStateFlow(initialHidden)
        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val hiddenBucketIds: Flow<Set<Long>> = hiddenFlow
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override val stackSimilarPhotos: Flow<Boolean> = flowOf(false)
        override val onlineMapTilesEnabled: Flow<Boolean> = flowOf(false)
        override val localAiIndexingEnabled: Flow<Boolean> = flowOf(false)
        override val aiRequireCharging: Flow<Boolean> = flowOf(true)
        override val hasPromptedManageMedia: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {
            hiddenFlow.value = if (hidden) hiddenFlow.value + bucketId else hiddenFlow.value - bucketId
        }
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setVideoDefaultMuted(muted: Boolean) {}
        override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
        override suspend fun setTrashRetentionDays(days: Int) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
        override suspend fun setStackSimilarPhotos(stack: Boolean) {}
        override suspend fun setPendingExpiredTrashCount(count: Int) {}
        override suspend fun setOnlineMapTilesEnabled(enabled: Boolean) {}
        override suspend fun setLocalAiIndexingEnabled(enabled: Boolean) {}
        override suspend fun setAiRequireCharging(requireCharging: Boolean) {}
        override suspend fun setHasPromptedManageMedia(prompted: Boolean) {}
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
            aiRepository = FakeAiRepo(),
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

        // Text query matching both FTS and OCR/People IDs (1 and 2) must filter out hidden item 2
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
}
