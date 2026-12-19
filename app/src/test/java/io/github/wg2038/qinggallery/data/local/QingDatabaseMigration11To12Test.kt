package io.github.wg2038.qinggallery.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration11To12Test {

    private val testDbName = "qing_migration_11_to_12.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v11 to v12 queueing images for capture date reprobe`() = runTest {
        helper.createDatabase(testDbName, 11).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 501L, displayName = "IMG_0501.jpg"),
            )
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 502L, displayName = "VID_0502.mp4").apply {
                    put("mediaType", "VIDEO")
                    put("mimeType", "video/mp4")
                    put("durationMillis", 5_000L)
                },
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            12,
            true,
            QingMigrations.MIGRATION_11_12,
        ).use { db ->
            db.query("SELECT id, dateTakenProbed FROM media_items ORDER BY id").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertFalse(cursor.getInt(1) != 0)
                assertTrue(cursor.moveToNext())
                assertTrue(cursor.getInt(1) != 0)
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
            val rows = roomDb.mediaDao().observeAllIndexedMedia().first().associateBy { it.id }
            assertFalse(rows.getValue(501L).dateTakenProbed)
            assertTrue(rows.getValue(502L).dateTakenProbed)
        } finally {
            roomDb.close()
        }
    }
}
