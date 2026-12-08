package io.github.wg2038.qinggallery.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Suppress("DEPRECATION")
    @Test
    fun `migrates v1 to v2 preserving media rows and carries the chain up to the latest version`() = runTest {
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

        // Step 1: the historical v1 -> v2 migration still has to produce the v2 schema exactly,
        // including the album tables that the later v5 -> v6 migration drops again.
        helper.runMigrationsAndValidate(
            testDbName,
            2,
            true,
            QingMigrations.MIGRATION_1_2,
        ).use { db ->
            val tables = db.tableNames()
            assertTrue("custom_albums" in tables)
            assertTrue("album_media_cross_ref" in tables)
        }

        // Step 2: opening with every migration must walk v2 -> v6 and keep the media row intact.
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

            val trashed = roomDb.mediaDao().getTrashedMedia()
            assertEquals(1, trashed.size)
            assertEquals(1_700_000_200_000L, trashed.first().trashedAtMillis)
            assertEquals(0x12345678L, trashed.first().dHash)

            val tables = roomDb.openHelper.readableDatabase.tableNames()
            assertFalse("custom_albums" in tables)
            assertFalse("album_media_cross_ref" in tables)
            assertFalse("ocr_texts" in tables)
            assertFalse("face_detections" in tables)
        } finally {
            roomDb.close()
        }
    }
}

