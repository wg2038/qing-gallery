package io.github.wg2038.qinggallery.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.data.local.entity.AlbumEntity
import io.github.wg2038.qinggallery.data.local.entity.AlbumMediaCrossRef
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration1To2Test {

    private val testDbName = "qing_migration_test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v1 to v2 preserving existing media rows and supports custom albums`() = runTest {
        helper.createDatabase(testDbName, 1).apply {
            val row = ContentValues().apply {
                put("id", 42L)
                put("contentUri", "content://media/external/images/media/42")
                put("displayName", "IMG_0042.jpg")
                put("mimeType", "image/jpeg")
                put("mediaType", "IMAGE")
                put("dateTakenMillis", 1_700_000_000_000L)
                put("dateAddedSeconds", 1_700_000_000L)
                put("dateModifiedSeconds", 1_700_000_000L)
                put("effectiveDateMillis", 1_700_000_000_000L)
                put("sizeBytes", 512_000L)
                put("width", 4000)
                put("height", 3000)
                put("durationMillis", 0L)
                put("bucketId", 10L)
                put("bucketName", "Camera")
                put("relativePath", "DCIM/Camera/")
                put("isFavorite", 1)
                put("isTrashed", 0)
            }
            insert("media_items", SQLiteDatabase.CONFLICT_REPLACE, row)
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            2,
            true,
            QingMigrations.MIGRATION_1_2,
        )
        migratedDb.close()

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
            testDbName,
        )
            .addMigrations(*QingMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val allMedia = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(1, allMedia.size)
            assertEquals(42L, allMedia.first().id)
            assertTrue(allMedia.first().isFavorite)

            val customDao = roomDb.customAlbumDao()
            val albumId = customDao.insertAlbum(
                AlbumEntity(
                    name = "Travel",
                    customCoverMediaId = 42L,
                    shapeStyle = AlbumCoverShape.CLOVER.name,
                    isPinned = true,
                    sortOrder = 0,
                    createdAtMillis = 1_700_000_000_000L,
                    updatedAtMillis = 1_700_000_000_000L,
                ),
            )
            customDao.insertCrossRefs(
                listOf(AlbumMediaCrossRef(albumId = albumId, mediaId = 42L, addedAtMillis = 1_700_000_000_000L)),
            )

            // Verify second media row with dHash & trashedAtMillis works cleanly
            roomDb.mediaDao().upsertAll(
                listOf(
                    MediaEntity(
                        id = 99L,
                        contentUri = "content://media/external/images/media/99",
                        displayName = "IMG_0099.jpg",
                        mimeType = "image/jpeg",
                        mediaType = "IMAGE",
                        dateTakenMillis = 1_700_000_100_000L,
                        dateAddedSeconds = 1_700_000_100L,
                        dateModifiedSeconds = 1_700_000_100L,
                        effectiveDateMillis = 1_700_000_100_000L,
                        sizeBytes = 256_000L,
                        width = 1920,
                        height = 1080,
                        durationMillis = 0L,
                        bucketId = 10L,
                        bucketName = "Camera",
                        relativePath = "DCIM/Camera/",
                        isFavorite = false,
                        isTrashed = true,
                        trashedAtMillis = 1_700_000_200_000L,
                        dHash = 0x12345678L,
                    ),
                ),
            )

            val summaries = customDao.observeCustomAlbums().first()
            assertEquals(1, summaries.size)
            assertEquals("Travel", summaries.first().name)
            assertEquals(1, summaries.first().itemCount)
            assertNotNull(summaries.first().coverUri)

            val trashed = roomDb.mediaDao().getTrashedMedia()
            assertEquals(1, trashed.size)
            assertEquals(1_700_000_200_000L, trashed.first().trashedAtMillis)
            assertEquals(0x12345678L, trashed.first().dHash)
        } finally {
            roomDb.close()
        }
    }
}
