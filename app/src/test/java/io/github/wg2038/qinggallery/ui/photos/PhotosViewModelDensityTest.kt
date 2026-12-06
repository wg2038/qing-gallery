package io.github.wg2038.qinggallery.ui.photos

import android.app.Application
import androidx.test.core.app.ApplicationProvider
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
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PhotosViewModelDensityTest {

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

    private class SuspendedPrefsRepo : PreferencesRepository {
        val densityFlow = MutableStateFlow(GridDensityMode.STANDARD_3)
        var writeGate: CompletableDeferred<Unit>? = null
        val persistedModes = mutableListOf<GridDensityMode>()

        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = densityFlow
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override val stackSimilarPhotos: Flow<Boolean> = flowOf(false)
        override val hasPromptedManageMedia: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {
            writeGate?.await()
            persistedModes += mode
            densityFlow.value = mode
        }
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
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

    private fun sampleItem(id: Long, dayOffset: Long) = MediaItem(
        id = id,
        contentUri = "content://media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + dayOffset * 86_400_000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = 1000,
        height = 1000,
        durationMillis = 0L,
        bucketId = 10L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera",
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
    fun `density change updates optimistically before persistence and skips regrouping across 3 and 4 columns`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(
            listOf(
                sampleItem(1L, 0L),
                sampleItem(2L, 1L),
            ),
        )
        val prefsRepo = SuspendedPrefsRepo()
        val coordinator = VaultMoveCoordinator(
            appContext = context,
            securityStore = SecurityPreferencesStore(context),
            vaultRepository = FakeVaultRepo(),
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
        )
        val vm = PhotosViewModel(
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            vaultMoveCoordinator = coordinator,
            dispatchers = dispatchers,
        )

        runCurrent()
        val initialFeed = vm.uiState.value.timelineFeed
        assertFalse(initialFeed.isMonthlyGrouped)
        assertEquals(GridDensityMode.STANDARD_3, vm.uiState.value.densityMode)

        // Block persistence to verify optimistic immediate update and no stale rollback
        val gate = CompletableDeferred<Unit>()
        prefsRepo.writeGate = gate

        vm.onIntent(PhotosIntent.DensityModeChanged(GridDensityMode.COMPACT_4))
        assertEquals(GridDensityMode.COMPACT_4, vm.uiState.value.densityMode)
        runCurrent()
        // Same day-grouping granularity: TimelineFeed object instance must not be recomputed
        assertSame(initialFeed, vm.uiState.value.timelineFeed)
        assertTrue(prefsRepo.persistedModes.isEmpty())

        // Switch to 5-col monthly while writeGate is still open -> monthly regrouping triggers immediately
        vm.onIntent(PhotosIntent.DensityModeChanged(GridDensityMode.MONTHLY_5))
        assertEquals(GridDensityMode.MONTHLY_5, vm.uiState.value.densityMode)
        runCurrent()
        assertNotSame(initialFeed, vm.uiState.value.timelineFeed)
        assertTrue(vm.uiState.value.timelineFeed.isMonthlyGrouped)

        gate.complete(Unit)
        runCurrent()
        assertEquals(GridDensityMode.MONTHLY_5, vm.uiState.value.densityMode)
        assertEquals(listOf(GridDensityMode.COMPACT_4, GridDensityMode.MONTHLY_5), prefsRepo.persistedModes)
    }
}
