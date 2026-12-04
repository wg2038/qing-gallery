package io.github.wg2038.qinggallery.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit non-destructive Room migrations preserving user custom albums, hidden/trash metadata,
 * hashes, location labels, and AI annotations across schema upgrades.
 */
object QingMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE media_items ADD COLUMN trashedAtMillis INTEGER DEFAULT NULL")
            db.execSQL("ALTER TABLE media_items ADD COLUMN dHash INTEGER DEFAULT NULL")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `custom_albums` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `customCoverMediaId` INTEGER,
                    `shapeStyle` TEXT NOT NULL,
                    `isPinned` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `createdAtMillis` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_custom_albums_isPinned_sortOrder_updatedAtMillis`
                ON `custom_albums` (`isPinned`, `sortOrder`, `updatedAtMillis`)
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `album_media_cross_ref` (
                    `albumId` INTEGER NOT NULL,
                    `mediaId` INTEGER NOT NULL,
                    `addedAtMillis` INTEGER NOT NULL,
                    PRIMARY KEY(`albumId`, `mediaId`),
                    FOREIGN KEY(`albumId`) REFERENCES `custom_albums`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_album_media_cross_ref_albumId`
                ON `album_media_cross_ref` (`albumId`)
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_album_media_cross_ref_mediaId`
                ON `album_media_cross_ref` (`mediaId`)
                """.trimIndent(),
            )
        }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE media_items ADD COLUMN geocodeStatus INTEGER NOT NULL DEFAULT 0")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
    )
}
