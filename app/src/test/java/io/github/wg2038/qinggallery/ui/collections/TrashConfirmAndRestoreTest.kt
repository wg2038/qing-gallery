package io.github.wg2038.qinggallery.ui.collections

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.ui.photos.PhotosEffect
import io.github.wg2038.qinggallery.ui.photos.PhotosIntent
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.util.Locale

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
        override fun observeTimelineMedia(): Flow<List<MediaItem>> =
            itemsFlow.map { list -> list.filter { !it.isTrashed } }
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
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
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun markLocationLabelsStale() {}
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
    fun `photos, album detail, and viewer execute trash immediately without in-app confirmation`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(
            listOf(
                item(1L, trashed = false),
                item(2L, trashed = false),
                item(3L, trashed = false),
            ),
        )
        val prefsRepo = FakePrefsRepo()

        shadowOf(context).grantPermissions(Manifest.permission.MANAGE_MEDIA)
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val manageMediaOp = AppOpsManager.permissionToOp(Manifest.permission.MANAGE_MEDIA) ?: "android:manage_media"
        shadowOf(appOps).setMode(
            manageMediaOp,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
        val updatedUris = mutableListOf<Uri>()
        val fakeMediaProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int {
                updatedUris += uri
                return 1
            }
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 1
        }
        fakeMediaProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = "media"
                packageName = context.packageName
                name = "FakeMediaStoreProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal("media", fakeMediaProvider)

        val photosVm = PhotosViewModel(
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
        )
        val photosEffects = mutableListOf<PhotosEffect>()
        val photosEffectsJob = launch { photosVm.effects.collect { photosEffects += it } }
        runCurrent()

        photosVm.onIntent(PhotosIntent.ToggleSelection(1L))
        photosVm.onIntent(PhotosIntent.TrashSelectedClicked)
        runCurrent()
        assertTrue(mediaRepo.itemsFlow.value.first { it.id == 1L }.isTrashed)
        assertTrue(photosVm.uiState.value.selectedIds.isEmpty())
        assertTrue(photosEffects.any { it is PhotosEffect.ShowTrashUndoSnackbar })
        photosEffectsJob.cancel()

        val detailVm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
        )
        val detailEffects = mutableListOf<AlbumDetailEffect>()
        val detailEffectsJob = launch { detailVm.effects.collect { detailEffects += it } }
        runCurrent()

        detailVm.onIntent(AlbumDetailIntent.ToggleSelection(2L))
        detailVm.onIntent(AlbumDetailIntent.TrashSelectedClicked)
        runCurrent()
        assertTrue(mediaRepo.itemsFlow.value.first { it.id == 2L }.isTrashed)
        assertTrue(detailVm.uiState.value.selectedIds.isEmpty())
        assertTrue(detailEffects.any { it is AlbumDetailEffect.ShowTrashUndoSnackbar })
        detailEffectsJob.cancel()

        val viewerVm = MediaViewerViewModel(
            initialMediaId = 3L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            exifResolver = LocalExifResolver(context, dispatchers),
            motionPhotoExtractor = MotionPhotoExtractor(context, dispatchers),
            dispatchers = dispatchers,
        )
        val viewerEffects = mutableListOf<MediaViewerEffect>()
        val viewerEffectsJob = launch { viewerVm.effects.collect { viewerEffects += it } }
        runCurrent()

        viewerVm.onIntent(MediaViewerIntent.TrashCurrentClicked)
        runCurrent()
        assertTrue(mediaRepo.itemsFlow.value.first { it.id == 3L }.isTrashed)
        assertTrue(viewerEffects.none { it is MediaViewerEffect.ShowMessage })
        assertEquals(3, updatedUris.size)
        viewerEffectsJob.cancel()
    }

    @Test
    fun `viewer undo trash jumps back to the restored item`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(
            listOf(item(1L, trashed = false), item(2L, trashed = false), item(3L, trashed = false)),
        )
        val prefsRepo = FakePrefsRepo()

        shadowOf(context).grantPermissions(Manifest.permission.MANAGE_MEDIA)
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val manageMediaOp = AppOpsManager.permissionToOp(Manifest.permission.MANAGE_MEDIA) ?: "android:manage_media"
        shadowOf(appOps).setMode(
            manageMediaOp,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
        val fakeMediaProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = 1
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 1
        }
        fakeMediaProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = "media"
                packageName = context.packageName
                name = "FakeMediaStoreProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal("media", fakeMediaProvider)

        val viewerVm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            exifResolver = LocalExifResolver(context, dispatchers),
            motionPhotoExtractor = MotionPhotoExtractor(context, dispatchers),
            dispatchers = dispatchers,
        )
        val viewerEffects = mutableListOf<MediaViewerEffect>()
        val viewerEffectsJob = launch { viewerVm.effects.collect { viewerEffects += it } }
        runCurrent()
        assertEquals(2L, viewerVm.uiState.value.currentMedia?.id)

        viewerVm.onIntent(MediaViewerIntent.TrashCurrentClicked)
        runCurrent()
        assertTrue(mediaRepo.itemsFlow.value.first { it.id == 2L }.isTrashed)
        // The pager slid to the next item while item 2 was trashed.
        assertEquals(3L, viewerVm.uiState.value.currentMedia?.id)

        val trashedItem = mediaRepo.itemsFlow.value.first { it.id == 2L }
        viewerVm.onIntent(MediaViewerIntent.UndoTrashClicked(listOf(trashedItem)))
        runCurrent()
        runCurrent()

        assertTrue(!mediaRepo.itemsFlow.value.first { it.id == 2L }.isTrashed)
        // Undoing the trash must jump back to the restored item, not stay on 3.
        assertEquals(2L, viewerVm.uiState.value.currentMedia?.id)
        assertEquals(1, viewerVm.uiState.value.currentIndex)
        // The pager itself is told to scroll to the restored page.
        assertTrue(viewerEffects.any { it is MediaViewerEffect.ScrollToPage && it.pageIndex == 1 })
        viewerEffectsJob.cancel()
    }

    @Test
    fun `trash detail supports explicit select button and viewer trash mode supports restore and permanent delete`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(listOf(item(10L, trashed = true), item(11L, trashed = true)))
        val prefsRepo = FakePrefsRepo()

        val trashDetailVm = AlbumDetailViewModel(
            target = CollectionTarget.QUICK_TRASH,
            bucketId = -1L,
            initialTitle = "Trash",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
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
            dispatchers = dispatchers,
        )
        val effects = mutableListOf<MediaViewerEffect>()
        val collectJob = launch { viewerVm.effects.collect { effects += it } }
        runCurrent()

        assertTrue(viewerVm.uiState.value.isTrashViewer)
        // Without MANAGE_MEDIA (explicitly denied in AppOps since Robolectric defaults ops to
        // MODE_ALLOWED), permanent delete skips the redundant in-app dialog and relies on OS prompt.
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val manageMediaOp = AppOpsManager.permissionToOp(Manifest.permission.MANAGE_MEDIA) ?: "android:manage_media"
        shadowOf(appOps).setMode(
            manageMediaOp,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ERRORED,
        )
        viewerVm.onIntent(MediaViewerIntent.DeleteForeverCurrentClicked)
        assertNull(viewerVm.uiState.value.pendingPermanentDeleteItem)
        trashDetailVm.onIntent(AlbumDetailIntent.EmptyTrashClicked)
        assertTrue(trashDetailVm.uiState.value.pendingPermanentDeleteItems.isEmpty())
        runCurrent()

        // With MANAGE_MEDIA granted, no OS confirmation dialog appears, so the in-app dialog guards
        // irreversible deletion until confirmed or dismissed.
        shadowOf(context).grantPermissions(Manifest.permission.MANAGE_MEDIA)
        shadowOf(appOps).setMode(
            manageMediaOp,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
        viewerVm.onIntent(MediaViewerIntent.DeleteForeverCurrentClicked)
        assertNotNull(viewerVm.uiState.value.pendingPermanentDeleteItem)
        viewerVm.onIntent(MediaViewerIntent.DismissPermanentDeleteDialog)
        assertNull(viewerVm.uiState.value.pendingPermanentDeleteItem)

        trashDetailVm.onIntent(AlbumDetailIntent.EmptyTrashClicked)
        assertEquals(listOf(10L, 11L), trashDetailVm.uiState.value.pendingPermanentDeleteItems.map { it.id })
        trashDetailVm.onIntent(AlbumDetailIntent.DismissPermanentDeleteDialog)
        assertTrue(trashDetailVm.uiState.value.pendingPermanentDeleteItems.isEmpty())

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
        assertTrue(effects.none { it is MediaViewerEffect.ShowMessage })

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

    @Test
    fun `album detail rebuilds fast scroll date labels when the locale formatter is refreshed`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(
            listOf(item(1L, trashed = false), item(2L, trashed = false), item(3L, trashed = false)),
        )
        val prefsRepo = FakePrefsRepo()
        val detailVm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
        )
        runCurrent()

        val englishLabels = detailVm.uiState.value.fastScrollSections.map { it.label }
        assertTrue(englishLabels.isNotEmpty())

        detailVm.onIntent(
            AlbumDetailIntent.RefreshDateFormatter(
                todayLabel = "\u4eca\u5929",
                yesterdayLabel = "\u6628\u5929",
                locale = Locale.SIMPLIFIED_CHINESE,
            ),
        )
        runCurrent()

        val localizedLabels = detailVm.uiState.value.fastScrollSections.map { it.label }
        assertEquals(englishLabels.size, localizedLabels.size)
        assertNotEquals(englishLabels, localizedLabels)
        assertTrue(localizedLabels.all { it.contains("\u6708") })
    }

    @Test
    fun `album detail transitions hasLoaded from false to true only after first repository emission`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(listOf(item(1L, trashed = false)))
        val prefsRepo = FakePrefsRepo()

        val populatedVm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
        )
        assertFalse(populatedVm.uiState.value.hasLoaded)
        assertTrue(populatedVm.uiState.value.items.isEmpty())

        runCurrent()
        assertTrue(populatedVm.uiState.value.hasLoaded)
        assertEquals(listOf(1L), populatedVm.uiState.value.items.map { it.id })

        val emptyRepo = FakeMediaRepo(emptyList())
        val emptyVm = AlbumDetailViewModel(
            target = CollectionTarget.QUICK_FAVORITES,
            bucketId = -1L,
            initialTitle = "Favorites",
            appContext = context,
            mediaRepository = emptyRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
        )
        assertFalse(emptyVm.uiState.value.hasLoaded)

        runCurrent()
        assertTrue(emptyVm.uiState.value.hasLoaded)
        assertTrue(emptyVm.uiState.value.items.isEmpty())
    }

    @Test
    fun `bucket detail emits fast head preview before full bucket stream finishes`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val headItems = (1L..90L).map { item(it, trashed = false) }
        val fullItems = (1L..150L).map { item(it, trashed = false) }
        val fullFlow = kotlinx.coroutines.flow.MutableSharedFlow<List<MediaItem>>()
        val mediaRepo = object : MediaRepository by FakeMediaRepo(emptyList()) {
            override suspend fun getMediaByBucketHead(bucketId: Long, limit: Int): List<MediaItem> =
                headItems.take(limit)

            override fun observeMediaByBucket(bucketId: Long): Flow<List<MediaItem>> = fullFlow
        }
        val vm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = FakePrefsRepo(),
            dispatchers = dispatchers,
        )

        runCurrent()
        assertTrue(vm.uiState.value.hasLoaded)
        assertTrue(vm.uiState.value.isPartialPreview)
        assertEquals(90, vm.uiState.value.items.size)

        fullFlow.emit(fullItems)
        runCurrent()
        assertFalse(vm.uiState.value.isPartialPreview)
        assertEquals(150, vm.uiState.value.items.size)
    }
}
