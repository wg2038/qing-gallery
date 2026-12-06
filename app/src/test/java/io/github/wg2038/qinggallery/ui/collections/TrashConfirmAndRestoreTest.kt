package io.github.wg2038.qinggallery.ui.collections

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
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
import io.github.wg2038.qinggallery.ui.photos.PhotosIntent
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerEffect
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerIntent
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerViewModel
import io.github.wg2038.qinggallery.ui.viewer.ViewerWriteAction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrashConfirmAndRestoreTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        val restoredIds = mutableListOf<Long>()
        val deletedIds = mutableListOf<Long>()
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = flowOf(itemsFlow.value.filter { !it.isTrashed })
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun observePagedTimelineMedia() = throw UnsupportedOperationException()
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = itemsFlow
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {
            if (!isTrashed) restoredIds += ids
            itemsFlow.value = itemsFlow.value.map { item ->
                if (item.id in ids) item.copy(isTrashed = isTrashed) else item
            }
        }
        override suspend fun removeDeletedIds(ids: List<Long>) {
            deletedIds += ids
            itemsFlow.value = itemsFlow.value.filterNot { it.id in ids }
        }
        override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
        override suspend fun updateDHash(id: Long, dHash: Long) {}
        override suspend fun getImagesMissingDHash(limit: Int): List<MediaItem> = emptyList()
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun getTrashedMedia(): List<MediaItem> = itemsFlow.value.filter { it.isTrashed }
        override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = itemsFlow.value.filter { it.id in ids }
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

    private fun item(id: Long, trashed: Boolean) = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = 1080,
        height = 1080,
        durationMillis = 0L,
        bucketId = 10L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = trashed,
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
    fun `photos and album detail require in-app trash confirmation before trashing`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(listOf(item(1L, trashed = false), item(2L, trashed = false)))
        val prefsRepo = FakePrefsRepo()
        val coordinator = VaultMoveCoordinator(
            appContext = context,
            securityStore = SecurityPreferencesStore(context),
            vaultRepository = FakeVaultRepo(),
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
        )

        val photosVm = PhotosViewModel(
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            vaultMoveCoordinator = coordinator,
            dispatchers = dispatchers,
        )
        runCurrent()
        photosVm.onIntent(PhotosIntent.ToggleSelection(1L))
        photosVm.onIntent(PhotosIntent.TrashSelectedClicked)
        assertEquals(listOf(1L), photosVm.uiState.value.pendingTrashItems.map { it.id })
        photosVm.onIntent(PhotosIntent.DismissTrashConfirmDialog)
        assertTrue(photosVm.uiState.value.pendingTrashItems.isEmpty())

        val detailVm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            vaultMoveCoordinator = coordinator,
            dispatchers = dispatchers,
        )
        runCurrent()
        detailVm.onIntent(AlbumDetailIntent.ToggleSelection(2L))
        detailVm.onIntent(AlbumDetailIntent.TrashSelectedClicked)
        assertEquals(listOf(2L), detailVm.uiState.value.pendingTrashItems.map { it.id })
        detailVm.onIntent(AlbumDetailIntent.DismissTrashConfirmDialog)
        assertTrue(detailVm.uiState.value.pendingTrashItems.isEmpty())
    }

    @Test
    fun `trash detail supports explicit select button and viewer trash mode supports restore and permanent delete`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(listOf(item(10L, trashed = true), item(11L, trashed = true)))
        val prefsRepo = FakePrefsRepo()
        val coordinator = VaultMoveCoordinator(
            appContext = context,
            securityStore = SecurityPreferencesStore(context),
            vaultRepository = FakeVaultRepo(),
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
        )

        val trashDetailVm = AlbumDetailViewModel(
            target = CollectionTarget.QUICK_TRASH,
            bucketId = -1L,
            initialTitle = "Trash",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            vaultMoveCoordinator = coordinator,
            dispatchers = dispatchers,
        )
        runCurrent()
        assertFalse(trashDetailVm.uiState.value.isSelectionMode)
        trashDetailVm.onIntent(AlbumDetailIntent.EnterSelectionModeClicked)
        assertTrue(trashDetailVm.uiState.value.isSelectionMode)
        assertTrue(trashDetailVm.uiState.value.selectedIds.isEmpty())
        trashDetailVm.onIntent(AlbumDetailIntent.ClearSelectionClicked)
        assertFalse(trashDetailVm.uiState.value.isSelectionMode)

        val viewerVm = MediaViewerViewModel(
            initialMediaId = 10L,
            sourceScope = "QUICK_TRASH",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            exifResolver = LocalExifResolver(context, dispatchers),
            motionPhotoExtractor = MotionPhotoExtractor(context, dispatchers),
            vaultMoveCoordinator = coordinator,
            dispatchers = dispatchers,
        )
        val effects = mutableListOf<MediaViewerEffect>()
        val collectJob = launch { viewerVm.effects.collect { effects += it } }
        runCurrent()

        assertTrue(viewerVm.uiState.value.isTrashViewer)
        viewerVm.onIntent(MediaViewerIntent.DeleteForeverCurrentClicked)
        assertNotNull(viewerVm.uiState.value.pendingPermanentDeleteItem)
        viewerVm.onIntent(MediaViewerIntent.DismissPermanentDeleteDialog)
        assertNull(viewerVm.uiState.value.pendingPermanentDeleteItem)

        // Simulate approved OS restore write for item 10 -> advances to item 11 and emits message
        viewerVm.onIntent(
            MediaViewerIntent.SystemWriteCompleted(
                action = ViewerWriteAction.RESTORE,
                targetId = 10L,
                approved = true,
            ),
        )
        runCurrent()
        assertEquals(listOf(10L), mediaRepo.restoredIds)
        assertEquals(listOf(11L), viewerVm.uiState.value.items.map { it.id })
        assertTrue(
            effects.any {
                it is MediaViewerEffect.ShowMessage && it.messageRes == R.string.msg_restored_confirmed
            },
        )

        // Simulate approved OS restore for last item 11 -> closes viewer cleanly
        viewerVm.onIntent(
            MediaViewerIntent.SystemWriteCompleted(
                action = ViewerWriteAction.RESTORE,
                targetId = 11L,
                approved = true,
            ),
        )
        runCurrent()
        assertTrue(effects.any { it is MediaViewerEffect.CloseViewer })
        collectJob.cancel()
    }
}
