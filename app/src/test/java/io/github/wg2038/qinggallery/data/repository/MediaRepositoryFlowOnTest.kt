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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

    @Test
    fun `hidden buckets are excluded from quick collections and places while bucket and trash stay accessible`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, QingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val ioDispatcher = CountingDispatcher("hidden-io")
        val defaultDispatcher = CountingDispatcher("hidden-default")
        val mainDispatcher = CountingDispatcher("hidden-main")
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = ioDispatcher
            override val default: CoroutineDispatcher = defaultDispatcher
            override val main: CoroutineDispatcher = mainDispatcher
        }
        val hiddenFlow = MutableStateFlow(setOf(20L))
        val prefs = object : PreferencesRepository {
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
            override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
            override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
            override suspend fun setVideoDefaultMuted(muted: Boolean) {}
            override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
            override suspend fun setTrashRetentionDays(days: Int) {}
            override suspend fun setStripExifOnShare(strip: Boolean) {}
        }

        try {
            runBlocking {
                fun entity(
                    id: Long,
                    bucketId: Long,
                    city: String,
                    trashed: Boolean = false,
                    mediaType: MediaType = MediaType.IMAGE,
                ) = MediaEntity.fromDomain(
                    MediaItem(
                        id = id,
                        contentUri = "content://media/$id",
                        displayName = if (mediaType == MediaType.VIDEO) "VID_$id.mp4" else "IMG_$id.jpg",
                        mimeType = if (mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg",
                        mediaType = mediaType,
                        dateTakenMillis = 1_700_000_000_000L + id,
                        dateAddedSeconds = 1_700_000_000L,
                        dateModifiedSeconds = 1_700_000_000L,
                        sizeBytes = 1024L,
                        width = 1000,
                        height = 1000,
                        durationMillis = 0L,
                        bucketId = bucketId,
                        bucketName = "Bucket$bucketId",
                        relativePath = "DCIM/Bucket$bucketId/",
                        isFavorite = true,
                        isTrashed = trashed,
                        latitude = 31.23,
                        longitude = 121.47,
                        locationLabel = city,
                        geocodeStatus = MediaItem.GEOCODE_RESOLVED,
                    ),
                )

                db.mediaDao().upsertAll(
                    listOf(
                        entity(id = 1L, bucketId = 10L, city = "Shanghai"),
                        entity(id = 2L, bucketId = 20L, city = "Tokyo", mediaType = MediaType.VIDEO),
                        entity(id = 3L, bucketId = 20L, city = "Tokyo", trashed = true),
                    ),
                )

                val repo = MediaRepositoryImpl(
                    mediaDao = db.mediaDao(),
                    scanner = MediaStoreScanner(context.contentResolver),
                    contentObserver = MediaContentObserver(context.contentResolver),
                    preferencesRepository = prefs,
                    dispatchers = dispatchers,
                    canBrowseLibrary = { false },
                )

                assertEquals(listOf(1L), repo.observeTimelineMedia().first().map { it.id })
                assertEquals(listOf(1L), repo.observeFavoritesMedia().first().map { it.id })
                assertEquals(listOf(1L), repo.observeGeotaggedMedia().first().map { it.id })
                assertEquals(emptyList<Long>(), repo.observeMediaByType(MediaType.VIDEO).first().map { it.id })
                assertEquals(1, repo.observePlacesCount().first())
                // Search (both empty query and text query) must also exclude hidden buckets.
                assertEquals(listOf(1L), repo.searchFtsText("").first().map { it.id })
                assertEquals(emptyList<Long>(), repo.searchFtsText("Tokyo").first().map { it.id })
                assertEquals(listOf(1L), repo.searchFtsText("Shanghai").first().map { it.id })

                val quickByType = repo.observeQuickCollectionSummaries().first().associateBy { it.type }
                assertEquals(1, quickByType[io.github.wg2038.qinggallery.domain.model.QuickCollectionType.FAVORITES]?.count)
                assertEquals(0, quickByType[io.github.wg2038.qinggallery.domain.model.QuickCollectionType.VIDEOS]?.count)
                assertEquals(1, quickByType[io.github.wg2038.qinggallery.domain.model.QuickCollectionType.TRASH]?.count)

                // Direct hidden folder view and Trash remain accessible when explicitly opened.
                assertEquals(listOf(2L), repo.observeMediaByBucket(20L).first().map { it.id })
                assertEquals(listOf(2L), repo.getMediaByBucketHead(20L, limit = 1).map { it.id })
                assertEquals(listOf(3L), repo.observeTrashedMedia().first().map { it.id })
            }
        } finally {
            db.close()
            ioDispatcher.shutdown()
            defaultDispatcher.shutdown()
            mainDispatcher.shutdown()
        }
    }
}
