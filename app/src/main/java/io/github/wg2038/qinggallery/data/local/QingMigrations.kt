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

    /**
     * Historical v4 offered on-device OCR and face clustering tables. Those features were removed
     * again in v5, so v3 -> v5 only has to guarantee that no leftover table survives. A v3 install
     * never had them, hence the idempotent drops.
     */
    val MIGRATION_3_5: Migration = object : Migration(3, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `ocr_texts`")
            db.execSQL("DROP TABLE IF EXISTS `face_detections`")
            db.execSQL("DROP TABLE IF EXISTS `face_clusters`")
            db.execSQL("DROP TABLE IF EXISTS `face_media_scan`")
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

    /**
     * v6 removes the unreleased custom-album persistence layer (`custom_albums` + its cross
     * reference table). No shipping code path ever wrote to those tables, so dropping them cannot
     * lose user data; child table goes first so the foreign key never dangles.
     */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `album_media_cross_ref`")
            db.execSQL("DROP TABLE IF EXISTS `custom_albums`")
        }
    }

    /**
     * v7 persists the resolved locale tag (`locationLocale`) alongside `locationLabel` so
     * overseas Latin place names resolved under a Chinese locale are not endlessly re-geocoded.
     */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `media_items` ADD COLUMN `locationLocale` TEXT DEFAULT NULL")
        }
    }

    /**
     * v8 adds composite indices for fast per-bucket date sorting and background geocode queue
     * lookups without touching any table rows.
     */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_media_items_bucketId_isTrashed_effectiveDateMillis`
                ON `media_items` (`bucketId`, `isTrashed`, `effectiveDateMillis`)
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_media_items_isTrashed_geocodeStatus`
                ON `media_items` (`isTrashed`, `geocodeStatus`)
                """.trimIndent(),
            )
        }
    }

    /**
     * v9 tracks rows outside the current partial photo grant so their local metadata survives a
     * full-to-partial permission downgrade without exposing them in any user-facing query.
     */
    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `media_items` ADD COLUMN `partialHidden` INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /**
     * v10 persists MediaStore's per-row `GENERATION_MODIFIED` counter so external renames and
     * cross-album moves that leave `DATE_MODIFIED` untouched are caught by incremental stamp diffs.
     */
    val MIGRATION_9_10: Migration = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `media_items` ADD COLUMN `generationModified` INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /**
     * v11 tracks whether EXIF/XMP date resolution has been attempted for rows whose MediaStore
     * `DATE_TAKEN` was missing, so one post-upgrade sync can backfill historical capture dates.
     */
    val MIGRATION_10_11: Migration = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `media_items` ADD COLUMN `dateTakenProbed` INTEGER NOT NULL DEFAULT 1",
            )
            db.execSQL(
                "UPDATE `media_items` SET `dateTakenProbed` = 0 WHERE `dateTakenMillis` <= 0",
            )
        }
    }

    /**
     * v12 queues every existing image for one EXIF/XMP capture-date probe so photos whose
     * MediaStore `DATE_TAKEN` was filled with the import timestamp are corrected as well.
     */
    val MIGRATION_11_12: Migration = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "UPDATE `media_items` SET `dateTakenProbed` = 0 WHERE `mediaType` = 'IMAGE'",
            )
        }
    }

    /**
     * v13 persists whether each image carries explicit camera exposure EXIF so Moments can
     * exclude edited/social/screenshot junk without reopening every file during curation. Existing
     * images are queued for one metadata reprobe via the capture-date probe flag.
     */
    val MIGRATION_12_13: Migration = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `media_items` ADD COLUMN `hasCameraExif` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "UPDATE `media_items` SET `dateTakenProbed` = 0 WHERE `mediaType` = 'IMAGE'",
            )
        }
    }

    /**
     * v14 requeues image metadata once more after broadening camera EXIF detection so photos
     * with Make/Model-only EXIF are no longer treated as missing metadata.
     */
    val MIGRATION_13_14: Migration = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "UPDATE `media_items` SET `dateTakenProbed` = 0 WHERE `mediaType` = 'IMAGE'",
            )
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_5,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
    )
}
