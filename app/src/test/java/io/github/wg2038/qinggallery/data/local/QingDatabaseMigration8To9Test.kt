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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration8To9Test {

    private val testDbName = "qing_migration_8_to_9.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v8 to v9 adding partialHidden default false and preserving rows`() = runTest {
        helper.createDatabase(testDbName, 8).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 201L, displayName = "IMG_0201.jpg"),
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            9,
            true,
            QingMigrations.MIGRATION_8_9,
        ).use { db ->
            db.query("SELECT partialHidden FROM media_items WHERE id = 201").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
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
            val rows = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(201L), rows.map { it.id })
            assertFalse(rows.single().partialHidden)
        } finally {
            roomDb.close()
        }
    }
}
