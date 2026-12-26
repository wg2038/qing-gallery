package io.github.wg2038.qinggallery.ui.viewer

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaViewerDeleteAnchorAndCrosstalkTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        var onApplyWriteTransform: ((List<MediaItem>) -> List<MediaItem>)? = null
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> =
            itemsFlow.map { list -> list.filter { !it.isTrashed } }
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = itemsFlow
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {
            itemsFlow.value = itemsFlow.value.map {
                if (it.id in ids) it.copy(isFavorite = isFavorite) else it
            }
        }
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {
            val updated = itemsFlow.value.map {
                if (it.id in ids) it.copy(isTrashed = isTrashed) else it
            }
            itemsFlow.value = onApplyWriteTransform?.invoke(updated) ?: updated
        }
        override suspend fun removeDeletedIds(ids: List<Long>) {
            val updated = itemsFlow.value.filterNot { it.id in ids }
            itemsFlow.value = onApplyWriteTransform?.invoke(updated) ?: updated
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
        override val stripExifOnShare: Flow<Boolean> = flowOf(false)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
    }

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun item(id: Long, uri: String = "content://test.qing.viewer/items/$id") = MediaItem(
        id = id,
        contentUri = uri,
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        width = 64,
        height = 64,
        durationMillis = 0L,
        bucketId = 10L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = false,
    )

    private fun grantManageMedia(context: Application) {
        shadowOf(context).grantPermissions(Manifest.permission.MANAGE_MEDIA)
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val manageMediaOp = AppOpsManager.permissionToOp(Manifest.permission.MANAGE_MEDIA) ?: "android:manage_media"
        shadowOf(appOps).setMode(
            manageMediaOp,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
    }

    private fun registerMediaProvider(
        context: Application,
        authority: String,
        filesBySegment: Map<String, File> = emptyMap(),
    ) {
        val provider = object : ContentProvider() {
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
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 1
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 1
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                val target = filesBySegment[uri.lastPathSegment]
                    ?: throw FileNotFoundException("Missing $uri")
                return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        provider.attachInfo(
            context,
            ProviderInfo().apply {
                this.authority = authority
                packageName = context.packageName
                name = "ViewerTestProvider_$authority"
            },
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)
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
    fun `restored viewer resolves shifted list by media id instead of page index`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val repo = FakeMediaRepo(
            listOf(
                item(9L),
                item(2L),
                item(3L),
            ),
        )
        val vm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            exifResolver = LocalExifResolver(context, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
            dispatchers = testDispatchers(),
        )
        runCurrent()
        assertEquals(1, vm.uiState.value.currentIndex)
        assertEquals(2L, vm.uiState.value.currentMedia?.id)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `viewer with empty initial scope closes instead of staying blank`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val repo = FakeMediaRepo(emptyList())
        val vm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            exifResolver = LocalExifResolver(context, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
            dispatchers = testDispatchers(),
        )
        val effects = mutableListOf<MediaViewerEffect>()
        val collectJob = launch { vm.effects.collect { effects += it } }
        runCurrent()
        assertTrue(vm.uiState.value.items.isEmpty())
        assertTrue(vm.uiState.value.hasLoadedLibrary)
        assertTrue(effects.any { it is MediaViewerEffect.CloseViewer })
        collectJob.cancel()
        vm.viewModelScope.cancel()
    }

    @Test
    fun `restored viewer closes instead of showing fallback photo when initial media is gone`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val repo = FakeMediaRepo(listOf(item(1L), item(3L)))
        val vm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            exifResolver = LocalExifResolver(context, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
            dispatchers = testDispatchers(),
        )
        val effects = mutableListOf<MediaViewerEffect>()
        val collectJob = launch { vm.effects.collect { effects += it } }
        runCurrent()
        assertTrue(vm.uiState.value.items.isEmpty())
        assertTrue(effects.any { it is MediaViewerEffect.CloseViewer })
        collectJob.cancel()
        vm.viewModelScope.cancel()
    }

    @Test
    fun `deleting current item resolves neighbor anchor accurately even when items change earlier in the list`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        grantManageMedia(context)
        val authority = "test.qing.viewer.anchor"
        registerMediaProvider(context, authority)

        val repo = FakeMediaRepo(
            listOf(
                item(1L, "content://$authority/1"),
                item(2L, "content://$authority/2"),
                item(3L, "content://$authority/3"),
            ),
        )
        val vm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            exifResolver = LocalExifResolver(context, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
            dispatchers = testDispatchers(),
        )
        val effects = mutableListOf<MediaViewerEffect>()
        val collectJob = launch { vm.effects.collect { effects += it } }
        runCurrent()
        assertEquals(2L, vm.uiState.value.currentMedia?.id)
        assertEquals(1, vm.uiState.value.currentIndex)

        // Delete item 2 while simultaneously inserting item 0 at the front of the list:
        // previously targetId resolved to currentMedia (2L) -> missed -> fell back to index 1 (= item 1L).
        // With pendingAnchorId, it must land on neighbor 3L at index 2 and scroll there.
        repo.onApplyWriteTransform = { updated ->
            listOf(item(0L, "content://$authority/0")) + updated
        }
        vm.onIntent(MediaViewerIntent.TrashCurrentClicked)
        runCurrent()
        repo.onApplyWriteTransform = null

        assertEquals(3L, vm.uiState.value.currentMedia?.id)
        assertEquals(2, vm.uiState.value.currentIndex)
        assertTrue(effects.any { it is MediaViewerEffect.ScrollToPage && it.pageIndex == 2 })

        // Same behavior via SystemWriteCompleted (e.g. non-MANAGE_MEDIA confirmation):
        // Viewing 3L at index 2 in [0, 1, 3, 4], delete 3L while 0L is removed -> anchor 4L lands at index 1.
        repo.itemsFlow.value = listOf(
            item(0L, "content://$authority/0"),
            item(1L, "content://$authority/1"),
            item(3L, "content://$authority/3"),
            item(4L, "content://$authority/4"),
        )
        runCurrent()
        assertEquals(3L, vm.uiState.value.currentMedia?.id)
        repo.onApplyWriteTransform = { updated ->
            updated.filterNot { it.id == 0L }
        }
        vm.onIntent(
            MediaViewerIntent.SystemWriteCompleted(
                action = ViewerWriteAction.DELETE_FOREVER,
                targetId = 3L,
                approved = true,
            ),
        )
        runCurrent()
        repo.onApplyWriteTransform = null
        assertEquals(4L, vm.uiState.value.currentMedia?.id)
        assertEquals(1, vm.uiState.value.currentIndex)
        collectJob.cancel()
    }

    @Test
    fun `deleting playing motion photo with loaded EXIF clears motion and EXIF state for same-index replacement`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        grantManageMedia(context)
        val authority = "test.qing.viewer.crosstalk"

        val motionFile = File.createTempFile("viewer_motion_", ".jpg", context.cacheDir)
        val staticFile = File.createTempFile("viewer_static_", ".jpg", context.cacheDir)
        try {
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            FileOutputStream(motionFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            FileOutputStream(staticFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()

            val motionExif = ExifInterface(motionFile.absolutePath)
            motionExif.setAttribute(ExifInterface.TAG_MAKE, "MotionCamera")
            motionExif.saveAttributes()
            val fakeMp4 = byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray(Charsets.US_ASCII) + ByteArray(32)
            motionFile.appendBytes(fakeMp4)

            val staticExif = ExifInterface(staticFile.absolutePath)
            staticExif.setAttribute(ExifInterface.TAG_MAKE, "StaticCamera")
            staticExif.saveAttributes()

            registerMediaProvider(
                context,
                authority,
                mapOf(
                    "1" to staticFile,
                    "2" to motionFile,
                    "3" to staticFile,
                ),
            )

            val repo = FakeMediaRepo(
                listOf(
                    item(1L, "content://$authority/1"),
                    item(2L, "content://$authority/2"),
                    item(3L, "content://$authority/3"),
                ),
            )
            val vm = MediaViewerViewModel(
                initialMediaId = 2L,
                sourceScope = "timeline",
                appContext = context,
                mediaRepository = repo,
                preferencesRepository = FakePrefsRepo(),
                exifResolver = LocalExifResolver(context, testDispatchers()),
                motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
                dispatchers = testDispatchers(),
            )
            runCurrent()

            // Let motion probe (380ms) and EXIF preload (600ms) settle for item 2.
            advanceTimeBy(700L)
            runCurrent()
            assertTrue(vm.uiState.value.isCurrentMotionPhoto)
            assertEquals(2L, vm.uiState.value.currentMotionMediaId)
            assertNotNull(vm.uiState.value.currentMotionInfo)
            assertEquals(2L, vm.uiState.value.currentExif?.mediaId)

            // Start looping motion playback on item 2.
            vm.onIntent(MediaViewerIntent.StartMotionHoldPlayback)
            runCurrent()
            assertTrue(vm.uiState.value.isMotionPlaying)
            assertTrue(vm.uiState.value.isMotionLoop)
            assertNotNull(vm.uiState.value.motionPreviewFile)

            // Verify updating the SAME item preserves motion & EXIF state.
            vm.onIntent(MediaViewerIntent.ToggleFavoriteCurrentClicked)
            runCurrent()
            assertEquals(2L, vm.uiState.value.currentMedia?.id)
            assertTrue(vm.uiState.value.isMotionPlaying)
            assertEquals(2L, vm.uiState.value.currentExif?.mediaId)

            // Now trash item 2: item 3 slides into the SAME index (1 -> 1)!
            // Stale motion playback, motion info, preview file, and item 2's EXIF must all be cleared immediately.
            vm.onIntent(MediaViewerIntent.TrashCurrentClicked)
            runCurrent()

            val stateAfter = vm.uiState.value
            assertEquals(1, stateAfter.currentIndex)
            assertEquals(3L, stateAfter.currentMedia?.id)
            assertFalse(stateAfter.isMotionPlaying)
            assertFalse(stateAfter.isMotionLoop)
            assertNull(stateAfter.motionPreviewFile)
            assertNull(stateAfter.currentMotionInfo)
            assertNull(stateAfter.currentMotionMediaId)
            assertNull(stateAfter.currentExif)
        } finally {
            motionFile.delete()
            staticFile.delete()
        }
    }

    @Test
    fun `undo trash via system restore prompt stays on restored photo across subsequent library emissions`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val authority = "test.qing.viewer.undo_restore"
        registerMediaProvider(context, authority)

        val item1 = item(1L, "content://$authority/1")
        val item2 = item(2L, "content://$authority/2")
        val item3 = item(3L, "content://$authority/3")
        val repo = FakeMediaRepo(listOf(item1, item2, item3))
        val vm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "timeline",
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            exifResolver = LocalExifResolver(context, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
            dispatchers = testDispatchers(),
        )
        runCurrent()
        assertEquals(2L, vm.uiState.value.currentMedia?.id)

        // Trash item 2 without MANAGE_MEDIA: viewer advances to item 3.
        vm.onIntent(MediaViewerIntent.TrashCurrentClicked)
        runCurrent()
        vm.onIntent(MediaViewerIntent.SystemWriteCompleted(ViewerWriteAction.TRASH, 2L, approved = true))
        runCurrent()
        assertEquals(3L, vm.uiState.value.currentMedia?.id)

        // Tap Undo on the snackbar and approve the OS restore prompt.
        vm.onIntent(MediaViewerIntent.UndoTrashClicked(listOf(item2)))
        runCurrent()
        vm.onIntent(MediaViewerIntent.SystemWriteCompleted(ViewerWriteAction.RESTORE, 2L, approved = true))
        runCurrent()
        assertEquals(2L, vm.uiState.value.currentMedia?.id)

        // A follow-up library emission (e.g. EXIF/location sync) must NOT jump back to item 1.
        repo.itemsFlow.value = listOf(item1, item2.copy(locationLabel = "Shanghai"), item3)
        runCurrent()
        assertEquals(2L, vm.uiState.value.currentMedia?.id)
        assertEquals(1, vm.uiState.value.currentIndex)
    }

    @Test
    fun `restoring an item inside trash viewer still anchors to neighbor`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val authority = "test.qing.viewer.trash_restore"
        registerMediaProvider(context, authority)

        val t1 = item(1L, "content://$authority/1").copy(isTrashed = true)
        val t2 = item(2L, "content://$authority/2").copy(isTrashed = true)
        val t3 = item(3L, "content://$authority/3").copy(isTrashed = true)
        val repo = FakeMediaRepo(listOf(t1, t2, t3))
        val vm = MediaViewerViewModel(
            initialMediaId = 2L,
            sourceScope = "QUICK_TRASH",
            appContext = context,
            mediaRepository = repo,
            preferencesRepository = FakePrefsRepo(),
            exifResolver = LocalExifResolver(context, testDispatchers()),
            motionPhotoExtractor = MotionPhotoExtractor(context, testDispatchers()),
            dispatchers = testDispatchers(),
        )
        runCurrent()
        assertEquals(2L, vm.uiState.value.currentMedia?.id)

        vm.onIntent(MediaViewerIntent.RestoreCurrentClicked)
        runCurrent()
        vm.onIntent(MediaViewerIntent.SystemWriteCompleted(ViewerWriteAction.RESTORE, 2L, approved = true))
        runCurrent()

        assertEquals(listOf(1L, 3L), vm.uiState.value.items.map { it.id })
        assertEquals(3L, vm.uiState.value.currentMedia?.id)
    }
}
