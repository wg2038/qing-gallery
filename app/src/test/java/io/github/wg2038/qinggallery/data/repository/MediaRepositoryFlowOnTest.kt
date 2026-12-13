package io.github.wg2038.qinggallery.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.mediastore.MediaContentObserver
import io.github.wg2038.qinggallery.data.mediastore.MediaStoreScanner
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaRepositoryFlowOnTest {

    private class CountingDispatcher(name: String) : CoroutineDispatcher() {
        val dispatchCount = AtomicInteger(0)
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, name).apply { isDaemon = true }
        }

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatchCount.incrementAndGet()
            executor.execute(block)
        }

        fun shutdown() {
            executor.shutdownNow()
        }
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

    @Test
    fun `repository projection and aggregation flows run upstream mapping on default dispatcher`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, QingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val ioDispatcher = CountingDispatcher("test-io")
        val defaultDispatcher = CountingDispatcher("test-default")
        val mainDispatcher = CountingDispatcher("test-main")
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = ioDispatcher
            override val default: CoroutineDispatcher = defaultDispatcher
            override val main: CoroutineDispatcher = mainDispatcher
        }

        try {
            runBlocking {
                db.mediaDao().upsertAll(
                    listOf(
                        MediaEntity.fromDomain(
                            MediaItem(
                                id = 1L,
                                contentUri = "content://media/1",
                                displayName = "IMG_1.jpg",
                                mimeType = "image/jpeg",
                                mediaType = MediaType.IMAGE,
                                dateTakenMillis = 1_700_000_000_000L,
                                dateAddedSeconds = 1_700_000_000L,
                                dateModifiedSeconds = 1_700_000_000L,
                                sizeBytes = 1024L,
                                width = 1000,
                                height = 1000,
                                durationMillis = 0L,
                                bucketId = 10L,
                                bucketName = "Camera",
                                relativePath = "DCIM/Camera/",
                                isFavorite = true,
                                isTrashed = false,
                                latitude = 31.23,
                                longitude = 121.47,
                                locationLabel = "Shanghai",
                                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
                            ),
                        ),
                    ),
                )
            }

            val repo = MediaRepositoryImpl(
                mediaDao = db.mediaDao(),
                scanner = MediaStoreScanner(context.contentResolver),
                contentObserver = MediaContentObserver(context.contentResolver),
                preferencesRepository = FakePrefsRepo(),
                dispatchers = dispatchers,
                canBrowseLibrary = { false },
            )

            runBlocking {
                val beforePlaces = defaultDispatcher.dispatchCount.get()
                assertEquals(1, repo.observePlacesCount().first())
                assertTrue(defaultDispatcher.dispatchCount.get() > beforePlaces)

                val beforeTimeline = defaultDispatcher.dispatchCount.get()
                assertEquals(1, repo.observeTimelineMedia().first().size)
                assertTrue(defaultDispatcher.dispatchCount.get() > beforeTimeline)

                val beforeBuckets = defaultDispatcher.dispatchCount.get()
                assertEquals(1, repo.observeAlbumBucketSummaries().first().size)
                assertTrue(defaultDispatcher.dispatchCount.get() > beforeBuckets)

                val beforeQuick = defaultDispatcher.dispatchCount.get()
                assertEquals(6, repo.observeQuickCollectionSummaries().first().size)
                assertTrue(defaultDispatcher.dispatchCount.get() > beforeQuick)
            }
        } finally {
            db.close()
            ioDispatcher.shutdown()
            defaultDispatcher.shutdown()
            mainDispatcher.shutdown()
        }
    }
}
