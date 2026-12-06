package io.github.wg2038.qinggallery.ui.collections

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
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        private val itemsFlow = MutableStateFlow(initial)
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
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
        val columnsFlow = MutableStateFlow(AlbumGridColumns.TWO)
        var writeGate: CompletableDeferred<Unit>? = null
        val savedColumns = mutableListOf<AlbumGridColumns>()

        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = columnsFlow
        override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override val stackSimilarPhotos: Flow<Boolean> = flowOf(false)
        override val hasPromptedManageMedia: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {
            writeGate?.await()
            savedColumns += columns
            columnsFlow.value = columns
        }
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setVideoDefaultMuted(muted: Boolean) {}
        override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
        override suspend fun setTrashRetentionDays(days: Int) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
        override suspend fun setStackSimilarPhotos(stack: Boolean) {}
        override suspend fun setPendingExpiredTrashCount(count: Int) {}
        override suspend fun setHasPromptedManageMedia(prompted: Boolean) {}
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
    fun `cycle and set album grid columns update optimistically and persist across 2, 3, and 4 columns`() = runTest {
        val mediaRepo = FakeMediaRepo(
            listOf(
                MediaItem(
                    id = 1L,
                    contentUri = "content://media/1",
                    displayName = "IMG_1.jpg",
                    mimeType = "image/jpeg",
                    mediaType = MediaType.IMAGE,
                    dateTakenMillis = 1000L,
                    dateAddedSeconds = 1L,
                    dateModifiedSeconds = 1L,
                    sizeBytes = 100L,
                    width = 100,
                    height = 100,
                    durationMillis = 0L,
                    bucketId = 10L,
                    bucketName = "Camera",
                    relativePath = "DCIM/Camera/",
                    isFavorite = false,
                    isTrashed = false,
                ),
            ),
        )
        val prefsRepo = FakePrefsRepo()
        val vm = CollectionsViewModel(
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = testDispatchers(),
        )

        runCurrent()
        assertEquals(AlbumGridColumns.TWO, vm.uiState.value.albumGridColumns)
        assertEquals(AlbumGridColumns.TWO, AlbumGridColumns.fromColumns(null))
        assertEquals(AlbumGridColumns.TWO, AlbumGridColumns.fromColumns(99))

        val gate = CompletableDeferred<Unit>()
        prefsRepo.writeGate = gate

        vm.onIntent(CollectionsIntent.CycleAlbumGridColumns)
        assertEquals(AlbumGridColumns.THREE, vm.uiState.value.albumGridColumns)

        vm.onIntent(CollectionsIntent.CycleAlbumGridColumns)
        assertEquals(AlbumGridColumns.FOUR, vm.uiState.value.albumGridColumns)

        vm.onIntent(CollectionsIntent.CycleAlbumGridColumns)
        assertEquals(AlbumGridColumns.TWO, vm.uiState.value.albumGridColumns)

        vm.onIntent(CollectionsIntent.AlbumGridColumnsChanged(AlbumGridColumns.FOUR))
        assertEquals(AlbumGridColumns.FOUR, vm.uiState.value.albumGridColumns)

        gate.complete(Unit)
        runCurrent()
        assertEquals(
            listOf(
                AlbumGridColumns.THREE,
                AlbumGridColumns.FOUR,
                AlbumGridColumns.TWO,
                AlbumGridColumns.FOUR,
            ),
            prefsRepo.savedColumns,
        )
        assertEquals(AlbumGridColumns.FOUR, vm.uiState.value.albumGridColumns)
    }
}
