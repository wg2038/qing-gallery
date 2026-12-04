package io.github.wg2038.qinggallery.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wg2038.qinggallery.data.local.dao.MediaDao
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity

@Database(
    entities = [MediaEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class QingDatabase : RoomDatabase() {

    abstract fun mediaDao(): MediaDao

    companion object {
        private const val DATABASE_NAME = "qing_gallery.db"

        fun create(context: Context): QingDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                QingDatabase::class.java,
                DATABASE_NAME,
            )
                .addCallback(Fts5SchemaCallback)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        /**
         * Installs and maintains SQLite FTS5 virtual table + external content triggers
         * synchronized automatically with `media_items`.
         */
        private object Fts5SchemaCallback : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                ensureFts5Objects(db)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                ensureFts5Objects(db)
            }

            private fun ensureFts5Objects(db: SupportSQLiteDatabase) {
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
            }
        }
    }
}
