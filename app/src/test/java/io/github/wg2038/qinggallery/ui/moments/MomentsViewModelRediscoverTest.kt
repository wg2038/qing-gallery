package io.github.wg2038.qinggallery.ui.moments

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.R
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
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MomentsViewModelRediscoverTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(
        initial: List<MediaItem>,
        private val onMediaVisibilityChanged: () -> Unit = {},
    ) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observeActiveMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {
            val idSet = ids.toSet()
            itemsFlow.value = itemsFlow.value.map { item ->
                if (item.id in idSet) item.copy(isTrashed = isTrashed) else item
            }
            onMediaVisibilityChanged()
        }
        override suspend fun removeDeletedIds(ids: List<Long>) {
            val idSet = ids.toSet()
            itemsFlow.value = itemsFlow.value.filterNot { it.id in idSet }
            onMediaVisibilityChanged()
        }
        override suspend fun updateLocationMetadata(
            id: Long,
            latitude: Double?,
            longitude: Double?,
            locationLabel: String?,
        ) {}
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

    private class FakePrefsRepo(
        private val exposeAsColdFlow: Boolean = false,
        private val onHiddenBucketsChanged: (Set<Long>) -> Unit = {},
    ) : PreferencesRepository {
        val hiddenFlow = MutableStateFlow<Set<Long>>(emptySet())
        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = if (exposeAsColdFlow) {
            flow { hiddenFlow.collect { emit(it) } }
        } else {
            hiddenFlow
        }
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {
            val updated = if (hidden) hiddenFlow.value + bucketId else hiddenFlow.value - bucketId
            hiddenFlow.value = updated
            onHiddenBucketsChanged(updated)
        }
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
    }

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun media(id: Long): MediaItem {
        val date = LocalDate.of(2026, 1, 1).plusDays(id)
        val millis = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        return MediaItem(
            id = id,
            contentUri = "content://media/$id",
            displayName = "IMG_$id.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = millis,
            dateAddedSeconds = millis / 1000L,
            dateModifiedSeconds = millis / 1000L,
            sizeBytes = 1_000L,
            width = 4000,
            height = 3000,
            durationMillis = 0L,
            bucketId = 10L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
            hasCameraExif = true,
        )
    }

    private fun viewModel(
        app: Application,
        repo: FakeMediaRepo,
        session: MomentsRediscoverSession,
        prefs: FakePrefsRepo = FakePrefsRepo(),
    ) = MomentsViewModel(
        appContext = app,
        mediaRepository = repo,
        preferencesRepository = prefs,
        dispatchers = testDispatchers(),
        fallbackCityLabelRes = R.string.map_unknown_city,
        rediscoverSession = session,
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
    fun `reopening the page with a new view model advances to a new batch while the same instance stays stable`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = FakeMediaRepo((1L..18L).map(::media))
        val session = MomentsRediscoverSession()

        val firstVm = viewModel(app, repo, session)
        firstVm.activate()
        advanceUntilIdle()

        val firstBatch = firstVm.uiState.value.rediscover.map { it.id }.toSet()
        assertEquals(6, firstBatch.size)

        // Same ViewModel: onPageEntered / same-day resume and viewer return must not jump.
        firstVm.onPageEntered()
        firstVm.onScreenResumed()
        advanceUntilIdle()
        assertEquals(firstBatch, firstVm.uiState.value.rediscover.map { it.id }.toSet())

        // Reopening creates a fresh ViewModel sharing the container session.
        val secondVm = viewModel(app, repo, session)
        secondVm.activate()
        advanceUntilIdle()

        val secondBatch = secondVm.uiState.value.rediscover.map { it.id }.toSet()
        assertEquals(6, secondBatch.size)
        assertTrue("consecutive page visits must not repeat photos", firstBatch.intersect(secondBatch).isEmpty())
    }

    @Test
    fun `deleted item in the batch is replaced to keep six rediscover items`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..18L).map(::media)
        val repo = FakeMediaRepo(items)
        val session = MomentsRediscoverSession()

        val vm = viewModel(app, repo, session)
        vm.activate()
        advanceUntilIdle()

        val batch = vm.uiState.value.rediscover.map { it.id }
        val removedId = batch.first()
        repo.itemsFlow.value = items.filterNot { it.id == removedId }
        advanceUntilIdle()

        val updated = vm.uiState.value.rediscover.map { it.id }
        assertEquals(6, updated.size)
        assertEquals(6, updated.toSet().size)
        assertFalse(removedId in updated)
        assertTrue(batch.drop(1).all { it in updated.toSet() })
    }

    @Test
    fun `hidden bucket item in the batch is replaced to keep six rediscover items`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..18L).map { id -> media(id).copy(bucketId = id) }
        val repo = FakeMediaRepo(items)
        val prefs = FakePrefsRepo()
        val session = MomentsRediscoverSession()

        val vm = viewModel(app, repo, session, prefs)
        vm.activate()
        advanceUntilIdle()

        val batch = vm.uiState.value.rediscover
        val hiddenBucket = batch.first().bucketId
        prefs.hiddenFlow.value = setOf(hiddenBucket)
        advanceUntilIdle()

        val updated = vm.uiState.value.rediscover
        assertEquals(6, updated.size)
        assertEquals(6, updated.map { it.id }.toSet().size)
        assertTrue(updated.none { it.bucketId == hiddenBucket })
        val remainingExisting = batch.drop(1).map { it.id }.toSet()
        assertTrue(updated.map { it.id }.toSet().containsAll(remainingExisting))
    }

    @Test
    fun `exhausted deck falls back to background rebuild instead of constructor shuffle`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = FakeMediaRepo((1L..12L).map(::media))
        val session = MomentsRediscoverSession()

        val firstVm = viewModel(app, repo, session)
        firstVm.activate()
        runCurrent()
        val firstBatch = firstVm.uiState.value.rediscover.map { it.id }.toSet()
        assertEquals(6, firstBatch.size)

        val secondVm = viewModel(app, repo, session)
        assertFalse(secondVm.uiState.value.isLoading)
        val secondBatch = secondVm.uiState.value.rediscover.map { it.id }.toSet()
        assertEquals(6, secondBatch.size)
        assertTrue(firstBatch.intersect(secondBatch).isEmpty())
        secondVm.activate()
        runCurrent()

        val thirdVm = viewModel(app, repo, session)
        assertTrue(thirdVm.uiState.value.isLoading)
        thirdVm.activate()
        advanceUntilIdle()
        val thirdBatch = thirdVm.uiState.value.rediscover.map { it.id }.toSet()
        assertEquals(6, thirdBatch.size)
        assertTrue(secondBatch.intersect(thirdBatch).isEmpty())
    }
    @Test
    fun `first frame emits immediately without waiting for geocode debounce`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = FakeMediaRepo((1L..6L).map(::media))
        val session = MomentsRediscoverSession()
        val vm = viewModel(app, repo, session)

        assertTrue(vm.uiState.value.isLoading)
        vm.activate()
        runCurrent()

        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.stories.isNotEmpty())
        assertTrue(vm.uiState.value.yearCapsules.isNotEmpty())
        assertEquals(6, vm.uiState.value.rediscover.size)
    }

    @Test
    fun `persisted snapshot paints first frame on cold start and keeps the visible batch`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..18L).map(::media)
        val repo = FakeMediaRepo(items)
        val file = java.io.File(app.cacheDir, "moments_cold_${System.nanoTime()}.json")

        val warmSession = MomentsRediscoverSession()
        val warmVm = viewModel(app, repo, warmSession)
        warmVm.activate()
        runCurrent()
        val warmState = warmVm.uiState.value
        assertFalse(warmState.isLoading)
        val persisted = MomentsPersistedSnapshot.fromUiState(
            state = warmState,
            today = LocalDate.now(),
            hiddenBucketIds = emptySet(),
        )
        assertTrue(persisted != null)
        val store = MomentsSnapshotStore(file)
        store.save(persisted!!)

        val coldSession = MomentsRediscoverSession(snapshotStore = store)
        coldSession.restoreFromDisk()
        coldSession.syncHiddenBucketIds(emptySet())
        val coldVm = viewModel(app, repo, coldSession)
        assertFalse(coldVm.uiState.value.isLoading)
        val coldBatch = coldVm.uiState.value.rediscover.map { it.id }
        assertEquals(warmState.rediscover.map { it.id }, coldBatch)

        coldVm.activate()
        runCurrent()
        assertEquals(coldBatch, coldVm.uiState.value.rediscover.map { it.id })

        // The deck was seeded behind the persisted batch, so the next page instance advances
        // immediately instead of falling back to loading.
        val reopenedVm = viewModel(app, repo, coldSession)
        assertFalse(reopenedVm.uiState.value.isLoading)
        val nextBatch = reopenedVm.uiState.value.rediscover.map { it.id }
        assertEquals(6, nextBatch.size)
        assertTrue(coldBatch.intersect(nextBatch).isEmpty())
        file.delete()
    }

    @Test
    fun `cached curation renders initial state immediately on reopen`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = FakeMediaRepo((1L..18L).map(::media))
        val session = MomentsRediscoverSession()

        val firstVm = viewModel(app, repo, session)
        firstVm.activate()
        runCurrent()
        val firstState = firstVm.uiState.value
        val firstBatch = firstState.rediscover.map { it.id }.toSet()
        assertFalse(firstState.isLoading)
        assertEquals(6, firstBatch.size)

        val reopenedVm = viewModel(app, repo, session)
        val cachedState = reopenedVm.uiState.value
        assertFalse(cachedState.isLoading)
        assertEquals(firstState.stories, cachedState.stories)
        assertEquals(firstState.yearCapsules, cachedState.yearCapsules)
        val reopenedBatch = cachedState.rediscover.map { it.id }.toSet()
        assertEquals(6, reopenedBatch.size)
        assertTrue(firstBatch.intersect(reopenedBatch).isEmpty())

        reopenedVm.activate()
        runCurrent()
        assertFalse(reopenedVm.uiState.value.isLoading)
        assertEquals(reopenedBatch, reopenedVm.uiState.value.rediscover.map { it.id }.toSet())
    }

    @Test
    fun `subsequent library updates are debounced by 160ms`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..6L).map(::media)
        val repo = FakeMediaRepo(items)
        val session = MomentsRediscoverSession()
        val vm = viewModel(app, repo, session)
        vm.activate()
        runCurrent()
        val initial = vm.uiState.value
        val removedId = initial.rediscover.first().id

        repo.itemsFlow.value = items.filterNot { it.id == removedId }
        runCurrent()
        assertEquals(initial, vm.uiState.value)

        advanceTimeBy(159L)
        runCurrent()
        assertEquals(initial, vm.uiState.value)

        advanceTimeBy(1L)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(5, vm.uiState.value.rediscover.size)
        assertTrue(vm.uiState.value.rediscover.none { it.id == removedId })
    }

    @Test
    fun `hiding an album and reopening MomentsViewModel does not expose hidden items in initial state`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..18L).map { id -> media(id).copy(bucketId = id) }
        val session = MomentsRediscoverSession()
        val repo = FakeMediaRepo(items)
        val prefs = FakePrefsRepo(onHiddenBucketsChanged = session::syncHiddenBucketIds)

        val firstVm = viewModel(app, repo, session, prefs)
        firstVm.activate()
        runCurrent()
        val hiddenBucket = firstVm.uiState.value.rediscover.first().bucketId

        // Direct StateFlow change (even before session invalidation) must block stale cache reads.
        prefs.hiddenFlow.value = setOf(hiddenBucket)
        val reopenedBeforeSync = viewModel(app, repo, session, prefs)
        assertTrue(reopenedBeforeSync.uiState.value.isLoading)
        assertTrue(reopenedBeforeSync.uiState.value.rediscover.isEmpty())
        assertTrue(reopenedBeforeSync.uiState.value.stories.isEmpty())
        assertTrue(reopenedBeforeSync.uiState.value.yearCapsules.isEmpty())

        // Production-style setBucketHidden invalidates the session cache synchronously.
        prefs.hiddenFlow.value = emptySet()
        prefs.setBucketHidden(hiddenBucket, hidden = true)
        val reopenedAfterHide = viewModel(app, repo, session, prefs)
        assertTrue(reopenedAfterHide.uiState.value.isLoading)
        assertTrue(reopenedAfterHide.uiState.value.rediscover.isEmpty())
        assertTrue(reopenedAfterHide.uiState.value.stories.isEmpty())
        assertTrue(reopenedAfterHide.uiState.value.yearCapsules.isEmpty())

        reopenedAfterHide.activate()
        advanceUntilIdle()
        val refreshed = reopenedAfterHide.uiState.value
        assertFalse(refreshed.isLoading)
        assertTrue(refreshed.rediscover.none { it.bucketId == hiddenBucket })
        assertTrue(refreshed.stories.all { story ->
            story.cover.bucketId != hiddenBucket && story.items.none { it.bucketId == hiddenBucket }
        })
        assertTrue(refreshed.yearCapsules.all { capsule ->
            capsule.cover.bucketId != hiddenBucket && capsule.items.none { it.bucketId == hiddenBucket }
        })
    }

    @Test
    fun `deleting or trashing photos and reopening MomentsViewModel does not expose removed items in initial state`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..18L).map(::media)
        val session = MomentsRediscoverSession()
        val repo = FakeMediaRepo(items, onMediaVisibilityChanged = session::invalidate)
        val prefs = FakePrefsRepo(onHiddenBucketsChanged = session::syncHiddenBucketIds)

        val firstVm = viewModel(app, repo, session, prefs)
        firstVm.activate()
        runCurrent()
        val deletedId = firstVm.uiState.value.rediscover.first().id

        repo.removeDeletedIds(listOf(deletedId))
        val afterDeleteVm = viewModel(app, repo, session, prefs)
        assertTrue(afterDeleteVm.uiState.value.isLoading)
        assertTrue(afterDeleteVm.uiState.value.rediscover.isEmpty())
        assertTrue(afterDeleteVm.uiState.value.stories.isEmpty())
        assertTrue(afterDeleteVm.uiState.value.yearCapsules.isEmpty())

        afterDeleteVm.activate()
        advanceUntilIdle()
        val afterDeleteState = afterDeleteVm.uiState.value
        assertFalse(afterDeleteState.isLoading)
        assertTrue(afterDeleteState.rediscover.none { it.id == deletedId })
        assertTrue(afterDeleteState.stories.all { story ->
            story.cover.id != deletedId && story.items.none { it.id == deletedId }
        })
        assertTrue(afterDeleteState.yearCapsules.all { capsule ->
            capsule.cover.id != deletedId && capsule.items.none { it.id == deletedId }
        })

        // Trashing an item must likewise invalidate the cached initial snapshot.
        val trashedId = afterDeleteState.rediscover.first().id
        repo.applyTrashedState(listOf(trashedId), isTrashed = true)
        val afterTrashVm = viewModel(app, repo, session, prefs)
        assertTrue(afterTrashVm.uiState.value.isLoading)
        assertTrue(afterTrashVm.uiState.value.rediscover.isEmpty())
        assertTrue(afterTrashVm.uiState.value.stories.isEmpty())
        assertTrue(afterTrashVm.uiState.value.yearCapsules.isEmpty())
    }

    @Test
    fun `reopening MomentsViewModel with cold hiddenBucketIds flow fails closed until synced`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = (1L..12L).map(::media)
        val session = MomentsRediscoverSession()
        val repo = FakeMediaRepo(items)
        val coldPrefs = FakePrefsRepo(exposeAsColdFlow = true)

        val firstVm = viewModel(app, repo, session, coldPrefs)
        firstVm.activate()
        runCurrent()
        assertFalse(firstVm.uiState.value.isLoading)

        // Without knownHiddenBucketIds synced onto the session, initial state must stay loading.
        val reopenedUnknown = viewModel(app, repo, session, coldPrefs)
        assertTrue(reopenedUnknown.uiState.value.isLoading)
        assertTrue(reopenedUnknown.uiState.value.rediscover.isEmpty())

        // Once synced with matching hiddenBucketIds, instant reopen succeeds again.
        session.syncHiddenBucketIds(emptySet())
        val reopenedSynced = viewModel(app, repo, session, coldPrefs)
        assertFalse(reopenedSynced.uiState.value.isLoading)
        assertEquals(6, reopenedSynced.uiState.value.rediscover.size)
    }

}
