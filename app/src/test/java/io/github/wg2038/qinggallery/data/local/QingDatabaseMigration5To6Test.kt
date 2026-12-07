package io.github.wg2038.qinggallery.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import android.content.ContentValues
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration5To6Test {

    private val testDbName = "qing_migration_5_to_6.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v5 to v6 dropping the unreleased custom album tables without touching media`() = runTest {
        helper.createDatabase(testDbName, 5).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 808L, displayName = "IMG_0808.jpg", geocodeStatus = 1),
            )
            insert(
                "custom_albums",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("id", 11L)
                    put("name", "Legacy album")
                    put("customCoverMediaId", 808L)
                    put("shapeStyle", "CLOVER")
                    put("isPinned", 1)
                    put("sortOrder", 0)
                    put("createdAtMillis", 1_750_000_000_000L)
                    put("updatedAtMillis", 1_750_000_000_000L)
                },
            )
            insert(
                "album_media_cross_ref",
                SQLiteDatabase.CONFLICT_REPLACE,
                ContentValues().apply {
                    put("albumId", 11L)
                    put("mediaId", 808L)
                    put("addedAtMillis", 1_750_000_000_000L)
                },
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            6,
            true,
            QingMigrations.MIGRATION_5_6,
        ).use { db ->
            val tables = db.tableNames()
            assertFalse("custom_albums" in tables)
            assertFalse("album_media_cross_ref" in tables)
            db.query("SELECT COUNT(*) FROM media_items").use { cursor ->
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
            .allowMainThreadQueries()
            .build()

        try {
            val media = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(808L), media.map { it.id })
            assertEquals("IMG_0808.jpg", media.first().displayName)
            assertEquals(1, media.first().geocodeStatus)
        } finally {
            roomDb.close()
        }
    }
}
