package io.github.wg2038.qinggallery.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration3To4Test {

    private val testDbName = "qing_migration_3_to_4.db"

    @get:Rule
    val helper = MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v3 to v4 creating AI tables and preserves media through v5`() = runTest {
        helper.createDatabase(testDbName, 3).apply {
            val row = ContentValues().apply {
                put("id", 91L)
                put("contentUri", "content://media/external/images/media/91")
                put("displayName", "RECEIPT_91.jpg")
                put("mimeType", "image/jpeg")
                put("mediaType", "IMAGE")
                put("dateTakenMillis", 1_720_000_000_000L)
                put("dateAddedSeconds", 1_720_000_000L)
                put("dateModifiedSeconds", 1_720_000_000L)
                put("effectiveDateMillis", 1_720_000_000_000L)
                put("sizeBytes", 450_000L)
                put("width", 1080)
                put("height", 2400)
                put("durationMillis", 0L)
                put("bucketId", 10L)
                put("bucketName", "Screenshots")
                put("relativePath", "Pictures/Screenshots/")
                put("isFavorite", 0)
                put("isTrashed", 0)
                put("geocodeStatus", 2)
            }
            insert("media_items", SQLiteDatabase.CONFLICT_REPLACE, row)
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            4,
            true,
            QingMigrations.MIGRATION_3_4,
        )
        migratedDb.use { db ->
            val v4Tables = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
                while (cursor.moveToNext()) {
                    v4Tables += cursor.getString(0)
                }
            }
            assertTrue("ocr_texts" in v4Tables)
            assertTrue("face_detections" in v4Tables)
            assertTrue("face_clusters" in v4Tables)
            assertTrue("face_media_scan" in v4Tables)
        }

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
            testDbName,
        )
            .addMigrations(*QingMigrations.ALL_MIGRATIONS)
            .addCallback(QingDatabase.ftsCallback())
            .allowMainThreadQueries()
            .build()

        try {
            val media = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(91L), media.map { it.id })
        } finally {
            roomDb.close()
        }
    }
}
