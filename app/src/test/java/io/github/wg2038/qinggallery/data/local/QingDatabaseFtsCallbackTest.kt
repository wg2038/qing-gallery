package io.github.wg2038.qinggallery.data.local

import android.app.Application
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QingDatabaseFtsCallbackTest {

    private fun openInMemoryRoomDb(): QingDatabase =
        Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            QingDatabase::class.java,
        )
            .addCallback(QingDatabase.Companion.FtsSchemaCallback)
            .allowMainThreadQueries()
            .build()

    private fun insertSampleMediaRow(db: SupportSQLiteDatabase, id: Long, displayName: String) {
        db.execSQL(
            """
            INSERT INTO media_items(
                id, contentUri, displayName, mimeType, mediaType,
                dateTakenMillis, dateAddedSeconds, dateModifiedSeconds, effectiveDateMillis,
                sizeBytes, width, height, durationMillis,
                bucketId, bucketName, relativePath, isFavorite, isTrashed, geocodeStatus
            ) VALUES (
                $id, 'content://media/$id', '$displayName', 'image/jpeg', 'IMAGE',
                1700000000000, 1700000000, 1700000000, 1700000000000,
                1024, 1000, 1000, 0,
                10, 'Camera', 'DCIM/Camera/', 0, 0, 0
            )
            """.trimIndent(),
        )
    }

    private fun tableExists(db: SupportSQLiteDatabase, name: String): Boolean =
        db.query(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(name),
        ).use { it.moveToFirst() }

    private fun triggerNames(db: SupportSQLiteDatabase): Set<String> {
        val names = HashSet<String>()
        db.query("SELECT name FROM sqlite_master WHERE type='trigger'").use { cursor ->
            while (cursor.moveToNext()) {
                names += cursor.getString(0)
            }
        }
        return names
    }

    private fun ftsMatchRowIds(db: SupportSQLiteDatabase, query: String): List<Long> {
        val ids = mutableListOf<Long>()
        db.query(
            "SELECT rowid FROM media_fts WHERE media_fts MATCH ?",
            arrayOf(query),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ids += cursor.getLong(0)
            }
        }
        return ids
    }

    @Test
    fun `ensureFtsObjects repairs existing fts table with missing sync triggers and rebuilds index`() = runTest {
        val roomDb = openInMemoryRoomDb()
        try {
            val db = roomDb.openHelper.writableDatabase
            assertTrue(QingDatabase.isFtsTableReady)
            assertTrue(tableExists(db, "media_fts"))

            // Simulate a half-broken state: drop the UPDATE/DELETE triggers and insert a row while triggers are missing.
            db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_au")
            db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_ai")
            insertSampleMediaRow(db, id = 101L, displayName = "hangzhou_bridge.jpg")
            assertEquals(emptyList<Long>(), ftsMatchRowIds(db, "hangzhou*"))

            // Re-opening must detect missing triggers, drop the stale table, reinstall atomically, and rebuild.
            QingDatabase.Companion.FtsSchemaCallback.ensureFtsObjects(db, isCreate = false)

            assertTrue(QingDatabase.isFtsTableReady)
            assertTrue(tableExists(db, "media_fts"))
            assertTrue("media_items_fts_ai" in triggerNames(db))
            assertTrue("media_items_fts_au" in triggerNames(db))
            assertEquals(listOf(101L), ftsMatchRowIds(db, "hangzhou*"))
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `tryInstallFts5 rebuild failure rolls back transaction atomically and degrades cleanly`() = runTest {
        val roomDb = openInMemoryRoomDb()
        try {
            val db = roomDb.openHelper.writableDatabase
            QingDatabase.Companion.FtsSchemaCallback.dropFtsObjects(db)
            assertFalse(tableExists(db, "media_fts"))
            assertTrue(triggerNames(db).isEmpty())

            insertSampleMediaRow(db, id = 202L, displayName = "sunset_kyoto.jpg")

            val failFts4RebuildDb = object : SupportSQLiteDatabase by db {
                override fun execSQL(sql: String) {
                    if (sql.contains("VALUES('rebuild')", ignoreCase = true)) {
                        throw SQLiteException("simulated rebuild failure")
                    }
                    db.execSQL(sql)
                }
            }

            // Direct FTS install must roll back both virtual table and all triggers on rebuild failure.
            assertFalse(QingDatabase.Companion.FtsSchemaCallback.tryInstallFts4(failFts4RebuildDb, rebuild = true))
            assertFalse(tableExists(db, "media_fts"))
            assertTrue(triggerNames(db).isEmpty())

            // Full ensureFtsObjects degrades cleanly (FTS5 unavailable/failed -> FTS4) and indexes existing rows.
            QingDatabase.Companion.FtsSchemaCallback.ensureFtsObjects(db, isCreate = false)
            assertTrue(QingDatabase.isFtsTableReady)
            assertTrue(tableExists(db, "media_fts"))
            assertTrue("media_items_fts_bd" in triggerNames(db))
            assertEquals(listOf(202L), ftsMatchRowIds(db, "kyoto*"))

            // When both FTS5 and FTS4 fail during rebuild, transaction rollback leaves no objects and ready=false.
            QingDatabase.Companion.FtsSchemaCallback.dropFtsObjects(db)
            QingDatabase.Companion.FtsSchemaCallback.ensureFtsObjects(failFts4RebuildDb, isCreate = false)
            assertFalse(QingDatabase.isFtsTableReady)
            assertFalse(tableExists(db, "media_fts"))
            assertTrue(triggerNames(db).isEmpty())
        } finally {
            roomDb.close()
        }
    }
}
