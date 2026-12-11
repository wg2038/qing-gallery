package io.github.wg2038.qinggallery.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.wg2038.qinggallery.domain.model.MediaLocationUpdate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingDatabaseMigration6To7Test {

    private val testDbName = "qing_migration_6_to_7.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v6 to v7 adding nullable locationLocale column without touching media`() = runTest {
        helper.createDatabase(testDbName, 6).apply {
            insert(
                "media_items",
                SQLiteDatabase.CONFLICT_REPLACE,
                mediaRow(id = 909L, displayName = "IMG_0909.jpg", geocodeStatus = 1),
            )
            close()
        }

        helper.runMigrationsAndValidate(
            testDbName,
            7,
            true,
            QingMigrations.MIGRATION_6_7,
        ).close()

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
            testDbName,
        )
            .addMigrations(*QingMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val before = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals(listOf(909L), before.map { it.id })
            assertNull(before.first().locationLocale)

            roomDb.mediaDao().updateLocationScanResultsBatch(
                listOf(
                    MediaLocationUpdate(
                        id = 909L,
                        latitude = 48.8566,
                        longitude = 2.3522,
                        locationLabel = "Paris · France",
                        geocodeStatus = 1,
                        locationLocale = "zh-Hans",
                    ),
                ),
            )

            val after = roomDb.mediaDao().observeAllIndexedMedia().first()
            assertEquals("Paris · France", after.first().locationLabel)
            assertEquals("zh-Hans", after.first().locationLocale)
        } finally {
            roomDb.close()
        }
    }
}
