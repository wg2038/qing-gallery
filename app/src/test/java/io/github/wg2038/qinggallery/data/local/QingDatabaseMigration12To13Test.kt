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
class QingDatabaseMigration12To13Test {

    private val testDbName = "qing_migration_12_to_13.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v12 to v13 adding camera exif flag and requeueing images`() = runTest {
        helper.createDatabase(testDbName, 12).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 601L, displayName = "IMG_0601.jpg"),
            )
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 602L, displayName = "VID_0602.mp4").apply {
                    put("mediaType", "VIDEO")
                    put("mimeType", "video/mp4")
                    put("durationMillis", 5_000L)
                },
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            13,
            true,
            QingMigrations.MIGRATION_12_13,
        ).use { db ->
            db.query(
                "SELECT id, hasCameraExif, dateTakenProbed FROM media_items ORDER BY id",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertFalse(cursor.getInt(1) != 0)
                assertFalse(cursor.getInt(2) != 0)
                assertTrue(cursor.moveToNext())
                assertFalse(cursor.getInt(1) != 0)
                assertTrue(cursor.getInt(2) != 0)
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
            assertFalse(rows.getValue(601L).hasCameraExif)
            assertFalse(rows.getValue(601L).dateTakenProbed)
            assertFalse(rows.getValue(602L).hasCameraExif)
            assertTrue(rows.getValue(602L).dateTakenProbed)
        } finally {
            roomDb.close()
        }
    }
}
