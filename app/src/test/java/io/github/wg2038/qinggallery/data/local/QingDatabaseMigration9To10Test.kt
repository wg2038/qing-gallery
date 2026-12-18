package io.github.wg2038.qinggallery.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration9To10Test {

    private val testDbName = "qing_migration_9_to_10.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v9 to v10 adding generationModified default 0 and preserving rows`() = runTest {
        helper.createDatabase(testDbName, 9).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 301L, displayName = "IMG_0301.jpg"),
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            10,
            true,
            QingMigrations.MIGRATION_9_10,
        ).use { db ->
            db.query("SELECT generationModified FROM media_items WHERE id = 301").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0L, cursor.getLong(0))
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
            assertEquals(listOf(301L), rows.map { it.id })
            assertEquals(0L, rows.single().generationModified)
        } finally {
            roomDb.close()
        }
    }
}
