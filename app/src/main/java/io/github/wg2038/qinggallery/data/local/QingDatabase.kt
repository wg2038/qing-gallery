package io.github.wg2038.qinggallery.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wg2038.qinggallery.data.local.dao.MediaDao
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity

@Database(
    entities = [
        MediaEntity::class,
    ],
    version = 14,
    exportSchema = true,
)
abstract class QingDatabase : RoomDatabase() {

    abstract fun mediaDao(): MediaDao

    companion object {
        private const val DATABASE_NAME = "qing_gallery.db"

        @Volatile
        var isFtsTableReady: Boolean = false
            private set

        fun create(context: Context): QingDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                QingDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(*QingMigrations.ALL_MIGRATIONS)
                .addCallback(FtsSchemaCallback)
                .build()

        /**
         * Installs full-text search virtual table (`media_fts`) and sync triggers.
         * Attempts SQLite FTS5 first; automatically falls back to AOSP-universal FTS4
         * when system `libsqlite` is built without `SQLITE_ENABLE_FTS5`.
         */
        internal object FtsSchemaCallback : Callback() {
            private val FTS5_TRIGGERS = setOf(
                "media_items_fts_ai",
                "media_items_fts_ad",
                "media_items_fts_au",
            )
            private val FTS4_TRIGGERS = setOf(
                "media_items_fts_ai",
                "media_items_fts_bd",
                "media_items_fts_bu",
                "media_items_fts_au",
            )

            @Volatile
            private var createdDbIdentity: Int = 0

            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                createdDbIdentity = System.identityHashCode(db)
                ensureFtsObjects(db, isCreate = true)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                val dbId = System.identityHashCode(db)
                if (createdDbIdentity == dbId) {
                    createdDbIdentity = 0
                    return
                }
                ensureFtsObjects(db, isCreate = false)
            }

            internal fun ensureFtsObjects(
                db: SupportSQLiteDatabase,
                isCreate: Boolean,
            ) {
                val hasExistingTable = hasTable(db, "media_fts")
                if (hasExistingTable) {
                    val ftsTableSql = readTableSql(db, "media_fts").orEmpty()
                    if (hasCompleteFtsTriggers(db, ftsTableSql)) {
                        isFtsTableReady = true
                        return
                    }
                    dropFtsObjects(db)
                }
                val needsRebuild = !isCreate || hasExistingTable
                if (tryInstallFts5(db, rebuild = needsRebuild)) {
                    isFtsTableReady = true
                    return
                }
                dropFtsObjects(db)
                if (tryInstallFts4(db, rebuild = needsRebuild)) {
                    isFtsTableReady = true
                    return
                }
                dropFtsObjects(db)
                isFtsTableReady = false
            }

            private fun hasTable(db: SupportSQLiteDatabase, name: String): Boolean =
                runCatching {
                    db.query(
                        "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
                        arrayOf(name),
                    ).use { cursor -> cursor.moveToFirst() }
                }.getOrDefault(false)

            private fun readTableSql(db: SupportSQLiteDatabase, name: String): String? =
                runCatching {
                    db.query(
                        "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
                        arrayOf(name),
                    ).use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }.getOrNull()

            private fun existingTriggerNames(db: SupportSQLiteDatabase): Set<String> =
                runCatching {
                    val names = HashSet<String>()
                    db.query(
                        "SELECT name FROM sqlite_master WHERE type='trigger' AND tbl_name='media_items'",
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            names += cursor.getString(0)
                        }
                    }
                    names
                }.getOrDefault(emptySet())

            private fun hasCompleteFtsTriggers(
                db: SupportSQLiteDatabase,
                ftsTableSql: String,
            ): Boolean {
                val normalized = ftsTableSql.lowercase()
                val (expected, forbidden) = when {
                    normalized.contains("fts5") ->
                        FTS5_TRIGGERS to setOf("media_items_fts_bd", "media_items_fts_bu")
                    normalized.contains("fts4") ->
                        FTS4_TRIGGERS to setOf("media_items_fts_ad")
                    else -> return false
                }
                val existing = existingTriggerNames(db)
                return existing.containsAll(expected) && existing.none { it in forbidden }
            }

            private inline fun runFtsInstallTransaction(
                db: SupportSQLiteDatabase,
                block: () -> Unit,
            ): Boolean = if (db.inTransaction()) {
                val savepoint = "qing_fts_install"
                var savepointCreated = false
                try {
                    db.execSQL("SAVEPOINT $savepoint")
                    savepointCreated = true
                    block()
                    db.execSQL("RELEASE SAVEPOINT $savepoint")
                    true
                } catch (_: Throwable) {
                    if (savepointCreated) {
                        try {
                            db.execSQL("ROLLBACK TO SAVEPOINT $savepoint")
                        } catch (_: Throwable) {
                        }
                        try {
                            db.execSQL("RELEASE SAVEPOINT $savepoint")
                        } catch (_: Throwable) {
                        }
                    }
                    false
                }
            } else {
                runCatching {
                    db.beginTransaction()
                    try {
                        block()
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    true
                }.getOrDefault(false)
            }

            internal fun tryInstallFts5(
                db: SupportSQLiteDatabase,
                rebuild: Boolean,
            ): Boolean = runFtsInstallTransaction(db) {
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS media_fts USING fts5(
                        displayName,
                        bucketName,
                        relativePath,
                        locationLabel,
                        mimeType,
                        content='media_items',
                        content_rowid='id',
                        tokenize='unicode61'
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_ai AFTER INSERT ON media_items BEGIN
                        INSERT INTO media_fts(rowid, displayName, bucketName, relativePath, locationLabel, mimeType)
                        VALUES (new.id, new.displayName, new.bucketName, new.relativePath, COALESCE(new.locationLabel, ''), new.mimeType);
                    END
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_ad AFTER DELETE ON media_items BEGIN
                        INSERT INTO media_fts(media_fts, rowid, displayName, bucketName, relativePath, locationLabel, mimeType)
                        VALUES ('delete', old.id, old.displayName, old.bucketName, old.relativePath, COALESCE(old.locationLabel, ''), old.mimeType);
                    END
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_au AFTER UPDATE ON media_items BEGIN
                        INSERT INTO media_fts(media_fts, rowid, displayName, bucketName, relativePath, locationLabel, mimeType)
                        VALUES ('delete', old.id, old.displayName, old.bucketName, old.relativePath, COALESCE(old.locationLabel, ''), old.mimeType);
                        INSERT INTO media_fts(rowid, displayName, bucketName, relativePath, locationLabel, mimeType)
                        VALUES (new.id, new.displayName, new.bucketName, new.relativePath, COALESCE(new.locationLabel, ''), new.mimeType);
                    END
                    """.trimIndent(),
                )
                if (rebuild) {
                    db.execSQL("INSERT INTO media_fts(media_fts) VALUES('rebuild')")
                }
            }

            internal fun tryInstallFts4(
                db: SupportSQLiteDatabase,
                rebuild: Boolean,
            ): Boolean = runFtsInstallTransaction(db) {
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS media_fts USING fts4(
                        displayName,
                        bucketName,
                        relativePath,
                        locationLabel,
                        mimeType,
                        content="media_items",
                        tokenize=unicode61
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_ai AFTER INSERT ON media_items BEGIN
                        INSERT INTO media_fts(docid, displayName, bucketName, relativePath, locationLabel, mimeType)
                        VALUES (new.id, new.displayName, new.bucketName, new.relativePath, COALESCE(new.locationLabel, ''), new.mimeType);
                    END
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_bd BEFORE DELETE ON media_items BEGIN
                        DELETE FROM media_fts WHERE docid = old.id;
                    END
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_bu BEFORE UPDATE ON media_items BEGIN
                        DELETE FROM media_fts WHERE docid = old.id;
                    END
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS media_items_fts_au AFTER UPDATE ON media_items BEGIN
                        INSERT INTO media_fts(docid, displayName, bucketName, relativePath, locationLabel, mimeType)
                        VALUES (new.id, new.displayName, new.bucketName, new.relativePath, COALESCE(new.locationLabel, ''), new.mimeType);
                    END
                    """.trimIndent(),
                )
                if (rebuild) {
                    // A table created on an existing database starts empty and external-content
                    // FTS4 never backfills by itself, so rebuild once from media_items.
                    db.execSQL("INSERT INTO media_fts(media_fts) VALUES('rebuild')")
                }
            }

            internal fun dropFtsObjects(db: SupportSQLiteDatabase) {
                listOf(
                    "DROP TRIGGER IF EXISTS media_items_fts_ai",
                    "DROP TRIGGER IF EXISTS media_items_fts_ad",
                    "DROP TRIGGER IF EXISTS media_items_fts_bd",
                    "DROP TRIGGER IF EXISTS media_items_fts_bu",
                    "DROP TRIGGER IF EXISTS media_items_fts_au",
                    "DROP TABLE IF EXISTS media_fts",
                ).forEach { sql ->
                    try {
                        db.execSQL(sql)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }
}
