package io.github.wg2038.qinggallery.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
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
class QingDatabaseMigration4To5Test {

    private val testDbName = "qing_migration_4_to_5.db"

    @get:Rule
    val helper = MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v4 to v5 dropping AI tables and keeps media_items through v6`() = runTest {
        helper.createDatabase(testDbName, 4).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("id", 301L)
                    put("contentUri", "content://media/external/images/media/301")
                    put("displayName", "IMG_0301.jpg")
                    put("mimeType", "image/jpeg")
                    put("mediaType", "IMAGE")
                    put("dateTakenMillis", 1_730_000_000_000L)
                    put("dateAddedSeconds", 1_730_000_000L)
                    put("dateModifiedSeconds", 1_730_000_000L)
                    put("effectiveDateMillis", 1_730_000_000_000L)
                    put("sizeBytes", 1_024_000L)
                    put("width", 4000)
                    put("height", 3000)
                    put("durationMillis", 0L)
                    put("bucketId", 20L)
                    put("bucketName", "Camera")
                    put("relativePath", "DCIM/Camera/")
                    put("isFavorite", 1)
                    put("isTrashed", 0)
                    put("geocodeStatus", 1)
                },
            )
            insert(
                "custom_albums",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("id", 5L)
                    put("name", "Favorites 2026")
                    put("customCoverMediaId", 301L)
                    put("shapeStyle", "DIAMOND")
                    put("isPinned", 1)
                    put("sortOrder", 0)
                    put("createdAtMillis", 1_730_000_000_000L)
                    put("updatedAtMillis", 1_730_000_000_000L)
                },
            )
            insert(
                "album_media_cross_ref",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("albumId", 5L)
                    put("mediaId", 301L)
                    put("addedAtMillis", 1_730_000_000_000L)
                },
            )
            insert(
                "ocr_texts",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("mediaId", 301L)
                    put("recognizedText", "legacy ocr text")
                    put("documentCategory", "NOTES_PPT")
                    put("ocrStatus", 1)
                    put("updatedAtMillis", 1_730_000_000_000L)
                },
            )
            insert(
                "face_clusters",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("clusterId", 1L)
                    put("label", "Bob")
                    put("coverFaceId", 1L)
                    put("faceCount", 1)
                    put("isManualLocked", 1)
                    put("isHidden", 0)
                    put("updatedAtMillis", 1_730_000_000_000L)
                },
            )
            insert(
                "face_detections",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("id", 1L)
                    put("mediaId", 301L)
                    put("leftNorm", 0.1f)
                    put("topNorm", 0.1f)
                    put("rightNorm", 0.5f)
                    put("bottomNorm", 0.5f)
                    put("landmarksPacked", "")
                    put("clusterId", 1L)
                    put("qualityScore", 80f)
                },
            )
            insert(
                "face_media_scan",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("mediaId", 301L)
                    put("scanStatus", 2)
                    put("faceCount", 1)
                    put("updatedAtMillis", 1_730_000_000_000L)
                },
            )
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            5,
            true,
            QingMigrations.MIGRATION_4_5,
        )
        migratedDb.use { db ->
            val remainingTables = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
                while (cursor.moveToNext()) {
                    remainingTables += cursor.getString(0)
                }
            }
            assertFalse("ocr_texts" in remainingTables)
            assertFalse("face_detections" in remainingTables)
            assertFalse("face_clusters" in remainingTables)
            assertFalse("face_media_scan" in remainingTables)
            // v5 still carries the custom album tables (they are only dropped by v5 -> v6).
            assertTrue("custom_albums" in remainingTables)
            assertTrue("album_media_cross_ref" in remainingTables)
            db.query("SELECT COUNT(*) FROM custom_albums").use { cursor ->
                cursor.moveToFirst()
                assertEquals(1, cursor.getInt(0))
            }
        }

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
            testDbName,
        )
            .addMigrations(*QingMigrations.ALL_MIGRATIONS)
            .addCallback(QingDatabase.Companion.FtsSchemaCallback)
            .allowMainThreadQueries()
            .build()

        try {
            val media = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(301L), media.map { it.id })
            assertEquals("IMG_0301.jpg", media.first().displayName)

            val tables = roomDb.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type='table'",
            ).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        cursor.getString(0)?.let(::add)
                    }
                }
            }
            assertFalse("custom_albums" in tables)
            assertFalse("album_media_cross_ref" in tables)
        } finally {
            roomDb.close()
        }
    }
}
