package io.github.wg2038.qinggallery.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration7To8Test {

    private val testDbName = "qing_migration_7_to_8.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v7 to v8 preserving data and adding composite indexes`() = runTest {
        helper.createDatabase(testDbName, 7).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 101L, displayName = "IMG_0101.jpg"),
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            8,
            true,
            QingMigrations.MIGRATION_7_8,
        ).use { db ->
            val indexNames = mutableSetOf<String>()
            db.query("PRAGMA index_list('media_items')").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    cursor.getString(nameCol)?.let(indexNames::add)
                }
            }
            assertTrue(
                "index_media_items_bucketId_isTrashed_effectiveDateMillis" in indexNames,
            )
            assertTrue(
                "index_media_items_isTrashed_geocodeStatus" in indexNames,
            )
        }

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
            testDbName,
        )
            .addMigrations(*QingMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val rows = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(101L), rows.map { it.id })
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `single-pass observeQuickCollectionSummary handles empty, categories, and id tie-breaking`() = runTest {
        val roomDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomDb.mediaDao()

            val emptySummary = dao.observeQuickCollectionSummary(
                hasHidden = 0,
                hiddenBucketIds = listOf(Long.MIN_VALUE),
            ).first()
            assertEquals(0, emptySummary.favoritesCount)
            assertNull(emptySummary.favoritesCover)
            assertEquals(0, emptySummary.trashCount)
            assertNull(emptySummary.trashCover)
            assertEquals(0, emptySummary.videosCount)
            assertNull(emptySummary.videosCover)
            assertEquals(0, emptySummary.screenshotsCount)
            assertNull(emptySummary.screenshotsCover)
            assertEquals(0, emptySummary.gifsCount)
            assertNull(emptySummary.gifsCover)
            assertEquals(0, emptySummary.downloadsCount)
            assertNull(emptySummary.downloadsCover)

            dao.upsertAll(
                listOf(
                    testMediaEntity(
                        id = 10L,
                        isFavorite = true,
                        effectiveDateMillis = 1_750_000_000_000L,
                    ),
                    testMediaEntity(
                        id = 20L,
                        isFavorite = true,
                        effectiveDateMillis = 1_750_000_000_000L,
                    ),
                    testMediaEntity(
                        id = 30L,
                        mediaType = "VIDEO",
                        mimeType = "video/mp4",
                        effectiveDateMillis = 1_750_000_100_000L,
                    ),
                    testMediaEntity(
                        id = 40L,
                        relativePath = "Pictures/Screenshots/",
                        bucketName = "Screenshots",
                        effectiveDateMillis = 1_750_000_200_000L,
                    ),
                    testMediaEntity(
                        id = 50L,
                        mimeType = "image/gif",
                        displayName = "anim.gif",
                        effectiveDateMillis = 1_750_000_300_000L,
                    ),
                    testMediaEntity(
                        id = 60L,
                        relativePath = "Download/",
                        bucketName = "Download",
                        effectiveDateMillis = 1_750_000_400_000L,
                    ),
                    // Trashed favorite video in Downloads: must only count toward trash.
                    testMediaEntity(
                        id = 70L,
                        mediaType = "VIDEO",
                        mimeType = "video/mp4",
                        relativePath = "Download/",
                        isFavorite = true,
                        isTrashed = true,
                        effectiveDateMillis = 1_750_000_500_000L,
                    ),
                ),
            )

            val summary = dao.observeQuickCollectionSummary(
                hasHidden = 0,
                hiddenBucketIds = listOf(Long.MIN_VALUE),
            ).first()
            assertEquals(2, summary.favoritesCount)
            assertEquals("content://media/external/images/media/20", summary.favoritesCover)
            assertEquals(1, summary.trashCount)
            assertEquals("content://media/external/images/media/70", summary.trashCover)
            assertEquals(1, summary.videosCount)
            assertEquals("content://media/external/images/media/30", summary.videosCover)
            assertEquals(1, summary.screenshotsCount)
            assertEquals("content://media/external/images/media/40", summary.screenshotsCover)
            assertEquals(1, summary.gifsCount)
            assertEquals("content://media/external/images/media/50", summary.gifsCover)
            assertEquals(1, summary.downloadsCount)
            assertEquals("content://media/external/images/media/60", summary.downloadsCover)
        } finally {
            roomDb.close()
        }
    }

    private fun testMediaEntity(
        id: Long,
        mimeType: String = "image/jpeg",
        mediaType: String = "IMAGE",
        displayName: String = "IMG_$id.jpg",
        relativePath: String = "DCIM/Camera/",
        bucketName: String = "Camera",
        isFavorite: Boolean = false,
        isTrashed: Boolean = false,
        effectiveDateMillis: Long = 1_740_000_000_000L,
    ) = MediaEntity(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = displayName,
        mimeType = mimeType,
        mediaType = mediaType,
        dateTakenMillis = effectiveDateMillis,
        dateAddedSeconds = effectiveDateMillis / 1000L,
        dateModifiedSeconds = effectiveDateMillis / 1000L,
        effectiveDateMillis = effectiveDateMillis,
        sizeBytes = 1024L,
        width = 1920,
        height = 1080,
        durationMillis = if (mediaType == "VIDEO") 5000L else 0L,
        bucketId = 1L,
        bucketName = bucketName,
        relativePath = relativePath,
        isFavorite = isFavorite,
        isTrashed = isTrashed,
    )
}
