package io.github.wg2038.qinggallery.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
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
class QingDatabaseMigration3To5Test {

    private val testDbName = "qing_migration_3_to_5.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v3 straight to v5 without the legacy AI tables and keeps media`() = runTest {
        helper.createDatabase(testDbName, 3).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 512L, displayName = "IMG_0512.jpg", geocodeStatus = 2),
            )
            insert(
                "custom_albums",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("id", 7L)
                    put("name", "Keep me until v6")
                    put("shapeStyle", "ROUNDED_RECT")
                    put("isPinned", 0)
                    put("sortOrder", 0)
                    put("createdAtMillis", 1_740_000_000_000L)
                    put("updatedAtMillis", 1_740_000_000_000L)
                },
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            5,
            true,
            QingMigrations.MIGRATION_3_5,
        ).use { db ->
            val tables = db.tableNames()
            assertFalse("ocr_texts" in tables)
            assertFalse("face_detections" in tables)
            assertFalse("face_clusters" in tables)
            assertFalse("face_media_scan" in tables)
            // The v5 schema itself still contains the album tables.
            assertTrue("custom_albums" in tables)
            assertTrue("album_media_cross_ref" in tables)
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
            val media = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(512L), media.map { it.id })
            assertEquals("IMG_0512.jpg", media.first().displayName)
            val tables = roomDb.openHelper.readableDatabase.tableNames()
            assertFalse("custom_albums" in tables)
            assertFalse("album_media_cross_ref" in tables)
        } finally {
            roomDb.close()
        }
    }
}

internal fun mediaRow(
    id: Long,
    displayName: String,
    geocodeStatus: Int = 0,
): ContentValues = ContentValues().apply {
    put("id", id)
    put("contentUri", "content://media/external/images/media/$id")
    put("displayName", displayName)
    put("mimeType", "image/jpeg")
    put("mediaType", "IMAGE")
    put("dateTakenMillis", 1_740_000_000_000L)
    put("dateAddedSeconds", 1_740_000_000L)
    put("dateModifiedSeconds", 1_740_000_000L)
    put("effectiveDateMillis", 1_740_000_000_000L)
    put("sizeBytes", 640_000L)
    put("width", 3000)
    put("height", 2000)
    put("durationMillis", 0L)
    put("bucketId", 30L)
    put("bucketName", "Camera")
    put("relativePath", "DCIM/Camera/")
    put("isFavorite", 0)
    put("isTrashed", 0)
    put("geocodeStatus", geocodeStatus)
}

internal fun SupportSQLiteDatabase.tableNames(): Set<String> {
    val tables = mutableSetOf<String>()
    query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
        while (cursor.moveToNext()) {
            cursor.getString(0)?.let(tables::add)
        }
    }
    return tables
}
