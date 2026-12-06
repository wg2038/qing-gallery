package io.github.wg2038.qinggallery.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit non-destructive Room migrations preserving user custom albums, hidden/trash metadata,
 * hashes, and location labels across schema upgrades.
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

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ocr_texts` (
                    `mediaId` INTEGER NOT NULL,
                    `recognizedText` TEXT NOT NULL,
                    `documentCategory` TEXT NOT NULL,
                    `ocrStatus` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL,
                    PRIMARY KEY(`mediaId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_texts_documentCategory` ON `ocr_texts` (`documentCategory`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_texts_ocrStatus` ON `ocr_texts` (`ocrStatus`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `face_detections` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `mediaId` INTEGER NOT NULL,
                    `leftNorm` REAL NOT NULL,
                    `topNorm` REAL NOT NULL,
                    `rightNorm` REAL NOT NULL,
                    `bottomNorm` REAL NOT NULL,
                    `landmarksPacked` TEXT NOT NULL,
                    `embeddingBlob` BLOB,
                    `clusterId` INTEGER,
                    `qualityScore` REAL NOT NULL,
                    `thumbPath` TEXT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_face_detections_mediaId` ON `face_detections` (`mediaId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_face_detections_clusterId` ON `face_detections` (`clusterId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `face_clusters` (
                    `clusterId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `label` TEXT,
                    `coverFaceId` INTEGER,
                    `faceCount` INTEGER NOT NULL,
                    `isManualLocked` INTEGER NOT NULL,
                    `isHidden` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `face_media_scan` (
                    `mediaId` INTEGER NOT NULL,
                    `scanStatus` INTEGER NOT NULL,
                    `faceCount` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL,
                    PRIMARY KEY(`mediaId`)
                )
                """.trimIndent(),
            )
        }
    }

    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `ocr_texts`")
            db.execSQL("DROP TABLE IF EXISTS `face_detections`")
            db.execSQL("DROP TABLE IF EXISTS `face_clusters`")
            db.execSQL("DROP TABLE IF EXISTS `face_media_scan`")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
    )
}
