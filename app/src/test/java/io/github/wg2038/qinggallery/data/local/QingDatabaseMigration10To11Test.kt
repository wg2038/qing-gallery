package io.github.wg2038.qinggallery.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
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
class QingDatabaseMigration10To11Test {

    private val testDbName = "qing_migration_10_to_11.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v10 to v11 and marks rows missing date taken for reprobe`() = runTest {
        helper.createDatabase(testDbName, 10).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 401L, displayName = "IMG_0401.jpg"),
            )
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 402L, displayName = "IMG_0402.jpg").apply {
                    put("dateTakenMillis", 0L)
                    put("effectiveDateMillis", 1_740_000_000L * 1000L)
                },
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            11,
            true,
            QingMigrations.MIGRATION_10_11,
        ).use { db ->
            db.query("SELECT id, dateTakenProbed FROM media_items ORDER BY id").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(401L, cursor.getLong(0))
                assertEquals(1, cursor.getInt(1))
                assertTrue(cursor.moveToNext())
                assertEquals(402L, cursor.getLong(0))
                assertEquals(0, cursor.getInt(1))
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
            // Full migration to the latest version also queues images for the v12 reprobe.
            assertFalse(rows.getValue(401L).dateTakenProbed)
            assertFalse(rows.getValue(402L).dateTakenProbed)
        } finally {
            roomDb.close()
        }
    }
}
