package io.github.wg2038.qinggallery.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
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
class QingDatabaseMigration2To3Test {

    private val testDbName = "qing_migration_2_to_3.db"

    @get:Rule
    val helper = MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(),
        QingDatabase::class.java,
    )

    @Test
    fun `migrates v2 to v3 preserves existing data and updates FTS on location scan`() = runTest {
        helper.createDatabase(testDbName, 2).apply {
            val row = ContentValues().apply {
                put("id", 77L)
                put("contentUri", "content://media/external/images/media/77")
                put("displayName", "IMG_0077.jpg")
                put("mimeType", "image/jpeg")
                put("mediaType", "IMAGE")
                put("dateTakenMillis", 1_710_000_000_000L)
                put("dateAddedSeconds", 1_710_000_000L)
                put("dateModifiedSeconds", 1_710_000_000L)
                put("effectiveDateMillis", 1_710_000_000_000L)
                put("sizeBytes", 800_000L)
                put("width", 4000)
                put("height", 3000)
                put("durationMillis", 0L)
                put("bucketId", 10L)
                put("bucketName", "Camera")
                put("relativePath", "DCIM/Camera/")
                put("isFavorite", 1)
                put("isTrashed", 0)
            }
            insert("media_items", SQLiteDatabase.CONFLICT_REPLACE, row)
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            3,
            true,
            QingMigrations.MIGRATION_2_3,
        )
        migratedDb.close()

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
            val dao = roomDb.mediaDao()
            val pending = dao.getMediaNeedingLocationScan(50)
            assertEquals(1, pending.size)
            assertEquals(MediaItem.GEOCODE_UNCHECKED, pending.first().geocodeStatus)

            dao.updateLocationScanResult(
                id = 77L,
                latitude = 30.2741,
                longitude = 120.1551,
                locationLabel = "Hangzhou · Zhejiang · China",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            )

            val updated = dao.getMediaByIds(listOf(77L)).first()
            assertEquals("Hangzhou · Zhejiang · China", updated.locationLabel)
            assertEquals(MediaItem.GEOCODE_RESOLVED, updated.geocodeStatus)
            assertEquals(0, dao.getMediaNeedingLocationScan(50).size)

            val ftsHits = dao.searchFts(
                SimpleSQLiteQuery(
                    """
                    SELECT m.* FROM media_items AS m
                    INNER JOIN media_fts ON m.id = media_fts.rowid
                    WHERE m.isTrashed = 0 AND media_fts MATCH ?
                    """.trimIndent(),
                    arrayOf("Hangzhou*"),
                ),
            ).first()
            assertEquals(listOf(77L), ftsHits.map { it.id })
        } finally {
            roomDb.close()
        }
    }
}
