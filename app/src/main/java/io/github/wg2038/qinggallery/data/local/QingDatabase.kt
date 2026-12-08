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
    version = 6,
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
        internal fun ftsCallback(): Callback = FtsSchemaCallback

        internal object FtsSchemaCallback : Callback() {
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

            private fun ensureFtsObjects(
                db: SupportSQLiteDatabase,
                isCreate: Boolean,
            ) {
                if (hasTable(db, "media_fts")) {
                    isFtsTableReady = true
                    return
                }
                if (tryInstallFts5(db, rebuild = !isCreate)) {
                    isFtsTableReady = true
                    return
                }
                dropFtsObjects(db)
                if (tryInstallFts4(db, rebuild = !isCreate)) {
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

            private fun tryInstallFts5(
                db: SupportSQLiteDatabase,
                rebuild: Boolean,
            ): Boolean = runCatching {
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
                    runCatching { db.execSQL("INSERT INTO media_fts(media_fts) VALUES('rebuild')") }
                }
                true
            }.getOrDefault(false)

            private fun tryInstallFts4(
                db: SupportSQLiteDatabase,
                rebuild: Boolean,
            ): Boolean = runCatching {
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
                true
            }.getOrDefault(false)

            private fun dropFtsObjects(db: SupportSQLiteDatabase) {
                runCatching { db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_ai") }
                runCatching { db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_ad") }
                runCatching { db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_bd") }
                runCatching { db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_bu") }
                runCatching { db.execSQL("DROP TRIGGER IF EXISTS media_items_fts_au") }
                runCatching { db.execSQL("DROP TABLE IF EXISTS media_fts") }
            }
        }
    }
}
