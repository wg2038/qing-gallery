package io.github.wg2038.qinggallery.ui.collections

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaWriteGateway
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.ui.components.BulkMediaWriteCoordinator
import io.github.wg2038.qinggallery.ui.components.BulkMediaWriteKind
import io.github.wg2038.qinggallery.ui.photos.MediaActionType
import io.github.wg2038.qinggallery.ui.photos.PhotosEffect
import io.github.wg2038.qinggallery.ui.photos.PhotosIntent
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BulkWriteQueueAndTrashUndoTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMediaRepo(initial: List<MediaItem>) : MediaRepository {
        val itemsFlow = MutableStateFlow(initial)
        var applyFavoriteGate: CompletableDeferred<Unit>? = null
        var favoriteCalls = 0
        var trashCalls = 0
        var deleteCalls = 0

        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> =
            itemsFlow.map { list -> list.filter { !it.isTrashed } }
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = itemsFlow
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = itemsFlow
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {
            applyFavoriteGate?.await()
            favoriteCalls++
            itemsFlow.value = itemsFlow.value.map {
                if (it.id in ids) it.copy(isFavorite = isFavorite) else it
            }
        }
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {
            trashCalls++
            itemsFlow.value = itemsFlow.value.map {
                if (it.id in ids) it.copy(isTrashed = isTrashed) else it
            }
        }
        override suspend fun removeDeletedIds(ids: List<Long>) {
            deleteCalls++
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

    private class FakePrefsRepo(
        override val stripExifOnShare: Flow<Boolean> = flowOf(false),
    ) : PreferencesRepository {
        override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
        override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override suspend fun setThemeConfig(config: QingThemeConfig) {}
        override suspend fun setGridDensityMode(mode: GridDensityMode) {}
        override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
        override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
        override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
        override suspend fun setVideoDefaultMuted(muted: Boolean) {}
        override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
        override suspend fun setTrashRetentionDays(days: Int) {}
        override suspend fun setStripExifOnShare(strip: Boolean) {}
    }

    private class FakeWriteGateway(
        private val context: Context,
        var directGranted: Boolean = false,
        var returnNullSender: Boolean = false,
    ) : SystemMediaWriteGateway {
        var trashSenderCalls = 0
        var favoriteSenderCalls = 0
        var deleteSenderCalls = 0

        private fun dummySender(code: Int): IntentSender =
            PendingIntent.getActivity(
                context,
                code,
                Intent("qing.test.WRITE"),
                PendingIntent.FLAG_IMMUTABLE,
            ).intentSender

        override fun canManageMedia(context: Context): Boolean = directGranted
        override fun tryDirectTrashFailedUris(context: Context, uris: List<Uri>, isTrashed: Boolean): List<Uri> =
            if (directGranted) emptyList() else uris
        override fun tryDirectFavoriteFailedUris(context: Context, uris: List<Uri>, isFavorite: Boolean): List<Uri> =
            if (directGranted) emptyList() else uris
        override fun tryDirectDeleteFailedUris(context: Context, uris: List<Uri>): List<Uri> =
            if (directGranted) emptyList() else uris
        override fun createTrashIntentSender(context: Context, uris: List<Uri>, isTrashed: Boolean): IntentSender? {
            trashSenderCalls++
            return if (returnNullSender) null else dummySender(trashSenderCalls)
        }
        override fun createFavoriteIntentSender(context: Context, uris: List<Uri>, isFavorite: Boolean): IntentSender? {
            favoriteSenderCalls++
            return if (returnNullSender) null else dummySender(100 + favoriteSenderCalls)
        }
        override fun createDeleteIntentSender(context: Context, uris: List<Uri>): IntentSender? {
            deleteSenderCalls++
            return if (returnNullSender) null else dummySender(200 + deleteSenderCalls)
        }
    }

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun item(id: Long) = MediaItem(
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
    fun `photos non-MANAGE_MEDIA multi-batch trash blocks concurrent writes and emits undo snackbar on final batch`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val total = SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE + 5
        val items = (1L..total.toLong()).map(::item)
        val mediaRepo = FakeMediaRepo(items)
        val gateway = FakeWriteGateway(context, directGranted = false)
        val vm = PhotosViewModel(
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = FakePrefsRepo(),
            dispatchers = testDispatchers(),
            writeGateway = gateway,
        )
        val effects = mutableListOf<PhotosEffect>()
        val collectJob = launch { vm.effects.collect { effects += it } }
        runCurrent()

        vm.onIntent(PhotosIntent.SelectAllClicked)
        vm.onIntent(PhotosIntent.TrashSelectedClicked)
        runCurrent()

        val firstLaunch = effects.filterIsInstance<PhotosEffect.LaunchSystemIntentSender>().single()
        assertEquals(MediaActionType.TRASH, firstLaunch.action)
        assertEquals(SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE, firstLaunch.targetIds.size)

        // While batch 1 is awaiting user confirmation, concurrent write intents must be ignored.
        vm.onIntent(PhotosIntent.FavoriteSelectedClicked)
        vm.onIntent(PhotosIntent.UndoTrash(listOf(items.first())))
        runCurrent()
        assertEquals(0, gateway.favoriteSenderCalls)
        assertEquals(1, effects.filterIsInstance<PhotosEffect.LaunchSystemIntentSender>().size)

        // Confirm batch 1 -> batch 2 launches; undo snackbar waits until final batch completes.
        vm.onIntent(PhotosIntent.SystemWriteCompleted(MediaActionType.TRASH, firstLaunch.targetIds, approved = true))
        runCurrent()
        assertTrue(effects.none { it is PhotosEffect.ShowTrashUndoSnackbar })
        val secondLaunch = effects.filterIsInstance<PhotosEffect.LaunchSystemIntentSender>().last()
        assertEquals(5, secondLaunch.targetIds.size)

        // Confirm final batch -> undo snackbar emits with all confirmed trashed items and lock releases.
        vm.onIntent(PhotosIntent.SystemWriteCompleted(MediaActionType.TRASH, secondLaunch.targetIds, approved = true))
        runCurrent()
        val snackbar = effects.filterIsInstance<PhotosEffect.ShowTrashUndoSnackbar>().single()
        assertEquals(total, snackbar.items.size)

        // Lock released -> subsequent UndoTrash proceeds normally (batch 1 + batch 2 + restore = 3).
        vm.onIntent(PhotosIntent.UndoTrash(listOf(items.first())))
        runCurrent()
        assertEquals(3, gateway.trashSenderCalls)
        collectJob.cancel()
    }

    @Test
    fun `album detail drag selection merges dragged range with baseline selection`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val items = (1L..3L).map(::item)
        val vm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = FakeMediaRepo(items),
            preferencesRepository = FakePrefsRepo(),
            dispatchers = testDispatchers(),
        )
        runCurrent()
        assertEquals(3, vm.uiState.value.items.size)

        vm.onIntent(AlbumDetailIntent.ToggleSelection(1L))
        vm.onIntent(
            AlbumDetailIntent.ApplyDragSelection(
                rangeIds = listOf(1L, 2L),
                baselineSelectedIds = setOf(3L),
            ),
        )
        runCurrent()
        assertEquals(setOf(1L, 2L, 3L), vm.uiState.value.selectedIds)
        assertTrue(vm.uiState.value.isSelectionMode)
    }

    @Test
    fun `album detail non-MANAGE_MEDIA trash emits undo snackbar and guards reentrancy across cancel, null sender, and direct write`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val items = (1L..3L).map(::item)
        val mediaRepo = FakeMediaRepo(items)
        val gateway = FakeWriteGateway(context, directGranted = false)
        val vm = AlbumDetailViewModel(
            target = CollectionTarget.BUCKET,
            bucketId = 10L,
            initialTitle = "Camera",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = FakePrefsRepo(),
            dispatchers = testDispatchers(),
            writeGateway = gateway,
        )
        val effects = mutableListOf<AlbumDetailEffect>()
        val collectJob = launch { vm.effects.collect { effects += it } }
        runCurrent()

        // 1. Null IntentSender releases lock and emits failure message.
        gateway.returnNullSender = true
        vm.onIntent(AlbumDetailIntent.ToggleSelection(1L))
        vm.onIntent(AlbumDetailIntent.TrashSelectedClicked)
        runCurrent()
        assertTrue(effects.any { it is AlbumDetailEffect.ShowMessage && it.messageRes == R.string.viewer_action_failed })

        // 2. Normal system trash confirmation emits ShowTrashUndoSnackbar.
        gateway.returnNullSender = false
        vm.onIntent(AlbumDetailIntent.ToggleSelection(2L))
        vm.onIntent(AlbumDetailIntent.TrashSelectedClicked)
        runCurrent()
        val trashLaunch = effects.filterIsInstance<AlbumDetailEffect.LaunchSystemIntentSender>().last()
        assertEquals(DetailWriteAction.TRASH, trashLaunch.action)

        // Concurrent Delete / Favorite / Restore while system write is active must be ignored.
        vm.onIntent(AlbumDetailIntent.FavoriteSelectedClicked)
        vm.onIntent(AlbumDetailIntent.DeleteSelectedForeverClicked)
        runCurrent()
        assertEquals(0, gateway.favoriteSenderCalls)
        assertTrue(vm.uiState.value.pendingPermanentDeleteItems.isEmpty())

        vm.onIntent(AlbumDetailIntent.SystemWriteCompleted(DetailWriteAction.TRASH, trashLaunch.targetIds, approved = true))
        runCurrent()
        val snackbar = effects.filterIsInstance<AlbumDetailEffect.ShowTrashUndoSnackbar>().single()
        assertEquals(listOf(1L, 2L), snackbar.items.map { it.id })

        // 3. User cancellation releases lock cleanly without emitting extra snackbar.
        vm.onIntent(AlbumDetailIntent.ToggleSelection(3L))
        vm.onIntent(AlbumDetailIntent.FavoriteSelectedClicked)
        runCurrent()
        val favLaunch = effects.filterIsInstance<AlbumDetailEffect.LaunchSystemIntentSender>().last()
        vm.onIntent(AlbumDetailIntent.SystemWriteCompleted(DetailWriteAction.FAVORITE, favLaunch.targetIds, approved = false))
        runCurrent()

        // 4. Direct write suspended while another write arrives -> second write is ignored until direct write finishes.
        gateway.directGranted = true
        val gate = CompletableDeferred<Unit>()
        mediaRepo.applyFavoriteGate = gate
        vm.onIntent(AlbumDetailIntent.FavoriteSelectedClicked)
        runCurrent()
        vm.onIntent(AlbumDetailIntent.TrashSelectedClicked)
        runCurrent()
        assertEquals(1, mediaRepo.trashCalls) // Only from the confirmed TRASH earlier, not the blocked concurrent trash
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, mediaRepo.favoriteCalls)

        // Lock is released after direct write finishes -> subsequent direct write succeeds.
        vm.onIntent(AlbumDetailIntent.TrashSelectedClicked)
        runCurrent()
        assertEquals(2, mediaRepo.trashCalls)
        collectJob.cancel()
    }

    @Test
    fun `trash permanent delete skips in-app dialog without MANAGE_MEDIA and prompts with MANAGE_MEDIA`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val dispatchers = testDispatchers()
        val mediaRepo = FakeMediaRepo(listOf(item(1L).copy(isTrashed = true), item(2L).copy(isTrashed = true)))
        val prefsRepo = FakePrefsRepo()
        val gateway = FakeWriteGateway(context, directGranted = false)
        val vm = AlbumDetailViewModel(
            target = CollectionTarget.QUICK_TRASH,
            bucketId = -1L,
            initialTitle = "Trash",
            appContext = context,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            dispatchers = dispatchers,
            writeGateway = gateway,
        )
        val effects = mutableListOf<AlbumDetailEffect>()
        val collectJob = launch { vm.effects.collect { effects += it } }
        runCurrent()

        // Without MANAGE_MEDIA: skip the in-app dialog and launch the OS delete confirmation directly.
        vm.onIntent(AlbumDetailIntent.EmptyTrashClicked)
        assertTrue(vm.uiState.value.pendingPermanentDeleteItems.isEmpty())
        runCurrent()
        assertEquals(1, gateway.deleteSenderCalls)
        val deleteLaunch = effects.filterIsInstance<AlbumDetailEffect.LaunchSystemIntentSender>().single()
        assertEquals(DetailWriteAction.DELETE_FOREVER, deleteLaunch.action)
        vm.onIntent(AlbumDetailIntent.SystemWriteCompleted(DetailWriteAction.DELETE_FOREVER, deleteLaunch.targetIds, approved = false))
        runCurrent()
        assertEquals(0, mediaRepo.deleteCalls)

        // With MANAGE_MEDIA: show the in-app confirmation first and delete only after confirmation.
        gateway.directGranted = true
        vm.onIntent(AlbumDetailIntent.EmptyTrashClicked)
        assertEquals(listOf(1L, 2L), vm.uiState.value.pendingPermanentDeleteItems.map { it.id })
        assertEquals(0, mediaRepo.deleteCalls)
        vm.onIntent(AlbumDetailIntent.ConfirmPermanentDelete)
        assertTrue(vm.uiState.value.pendingPermanentDeleteItems.isEmpty())
        runCurrent()
        assertEquals(1, mediaRepo.deleteCalls)
        collectJob.cancel()
    }

    @Test
    fun `shareSelection catches IO and Security exceptions and rethrows CancellationException`() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val mediaItem = item(1L)

        suspend fun runCase(thrown: Throwable): Pair<Throwable?, Pair<List<Int>, Boolean>> {
            var uncaught: Throwable? = null
            var launched = false
            val messages = mutableListOf<Int>()
            val job = SupervisorJob()
            val handler = CoroutineExceptionHandler { _, error -> uncaught = error }
            val scope = CoroutineScope(job + testDispatcher + handler)
            try {
                val coordinator = BulkMediaWriteCoordinator<BulkMediaWriteKind>(
                    appContext = context,
                    scope = scope,
                    mediaRepository = FakeMediaRepo(listOf(mediaItem)),
                    preferencesRepository = FakePrefsRepo(
                        stripExifOnShare = flow { throw thrown },
                    ),
                    dispatchers = testDispatchers(),
                    writeGateway = FakeWriteGateway(context),
                    kindOf = { it },
                    fallbackPoolProvider = { emptyList() },
                    onLaunchSystemIntentSender = { _, _, _ -> },
                    onShowMessage = { messages += it },
                    onShowTrashUndoSnackbar = {},
                    onLaunchShareChooser = { _, _ -> launched = true },
                    onBatchCommitted = { _, _, _ -> },
                )
                coordinator.shareSelection(listOf(mediaItem))
                val childJob = job.children.single()
                runCurrent()
                assertFalse(launched)
                return uncaught to (messages to childJob.isCancelled)
            } finally {
                scope.cancel()
            }
        }

        val (ioUncaught, ioResult) = runCase(IOException("disk read failed"))
        assertNull(ioUncaught)
        assertEquals(listOf(R.string.share_prepare_failed), ioResult.first)
        assertFalse(ioResult.second)

        val (secUncaught, secResult) = runCase(SecurityException("permission denied"))
        assertNull(secUncaught)
        assertEquals(listOf(R.string.share_prepare_failed), secResult.first)
        assertFalse(secResult.second)

        val (cancelUncaught, cancelResult) = runCase(CancellationException("cancelled"))
        assertNull(cancelUncaught)
        assertTrue(cancelResult.first.isEmpty())
        assertTrue(cancelResult.second)
    }
}
