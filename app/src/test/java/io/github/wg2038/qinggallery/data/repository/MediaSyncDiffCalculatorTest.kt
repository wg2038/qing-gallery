package io.github.wg2038.qinggallery.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaSyncDiffCalculatorTest {

    @Test
    fun `detects new, modified, favorite-toggled, and removed media items`() {
        val scanned = listOf(
            stamp(id = 1L, modified = 100L), // unchanged
            stamp(id = 2L, modified = 250L), // modified timestamp
            stamp(id = 3L, modified = 100L, favorite = true), // favorite flipped
            stamp(id = 4L, modified = 300L), // brand new
        )
        val existing = listOf(
            stamp(id = 1L, modified = 100L),
            stamp(id = 2L, modified = 200L),
            stamp(id = 3L, modified = 100L),
            stamp(id = 99L, modified = 100L),
        )

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertTrue(delta.hasChanges)
        assertEquals(listOf(2L, 3L, 4L), delta.upsertIds)
        assertEquals(listOf(99L), delta.removedIds)
    }

    @Test
    fun `reports no changes when scanned snapshot matches existing stamps`() {
        val scanned = listOf(stamp(id = 1L, modified = 500L, favorite = true))
        val existing = listOf(stamp(id = 1L, modified = 500L, favorite = true))

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertFalse(delta.hasChanges)
        assertTrue(delta.upsertIds.isEmpty())
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `detects trash state flips and keeps ids unique`() {
        val scanned = listOf(
            stamp(id = 7L, modified = 10L, trashed = true),
            stamp(id = 7L, modified = 10L, trashed = true),
            stamp(id = 8L, modified = 10L, trashed = true),
        )
        val existing = listOf(stamp(id = 7L, modified = 10L), stamp(id = 8L, modified = 10L))

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertEquals(listOf(7L, 8L), delta.upsertIds)
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `partial hidden rows are treated as changed when scanned again`() {
        val scanned = listOf(stamp(id = 1L, modified = 100L))
        val existing = listOf(stamp(id = 1L, modified = 100L, partialHidden = true))

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertEquals(listOf(1L), delta.upsertIds)
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `rows missing a probed capture date are upserted for exif fallback`() {
        val scanned = listOf(
            stamp(id = 1L, modified = 100L, dateTakenProbed = true),
            stamp(id = 2L, modified = 100L, dateTakenProbed = true),
        )
        val existing = listOf(
            stamp(id = 1L, modified = 100L, dateTakenProbed = true),
            stamp(id = 2L, modified = 100L, dateTakenProbed = false),
        )

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertEquals(listOf(2L), delta.upsertIds)
    }

    @Test
    fun `force full replace upserts every scanned id`() {
        val scanned = listOf(stamp(id = 1L, modified = 1L), stamp(id = 2L, modified = 2L))
        val existing = listOf(stamp(id = 1L, modified = 1L), stamp(id = 2L, modified = 2L))

        val delta = MediaSyncDiffCalculator.calculate(
            scannedStamps = scanned,
            existingStamps = existing,
            forceFullReplace = true,
        )

        assertEquals(listOf(1L, 2L), delta.upsertIds)
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `empty snapshot removes every cached id`() {
        val existing = listOf(stamp(id = 5L, modified = 1L), stamp(id = 6L, modified = 1L))

        val delta = MediaSyncDiffCalculator.calculate(emptyList(), existing)

        assertTrue(delta.upsertIds.isEmpty())
        assertEquals(listOf(5L, 6L), delta.removedIds)
    }

    private fun newInMemoryDatabase(): QingDatabase =
        Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            QingDatabase::class.java,
        )
            .addCallback(QingDatabase.Companion.FtsSchemaCallback)
            .allowMainThreadQueries()
            .build()

    private fun mediaItem(
        id: Long,
        modified: Long,
        trashed: Boolean = false,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_000_000L,
        dateAddedSeconds = 900L,
        dateModifiedSeconds = modified,
        sizeBytes = 2_048L,
        width = 1_080,
        height = 1_920,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = trashed,
    )

    @Test
    fun `partial access hides rows without losing local metadata and restores them on regrant`() = runTest {
        val db = newInMemoryDatabase()
        try {
            val dao = db.mediaDao()
            val tagged = mediaItem(id = 11L, modified = 100L).copy(
                isFavorite = true,
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "Hangzhou",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            )
            dao.upsertAll(listOf(MediaEntity.fromDomain(tagged)))

            // Partial access scan no longer returns this row: hide it instead of deleting.
            dao.mergeAndApplySyncDelta(
                upserts = emptyList(),
                removedIds = emptyList(),
                nowMillis = 5_000L,
                hiddenIds = listOf(11L),
            )
            assertTrue(dao.observeActiveMedia().first().isEmpty())
            assertTrue(dao.getMediaByIds(listOf(11L)).isEmpty())
            val preserved = dao.getAllPreservedLocalFields().single()
            assertTrue(preserved.partialHidden)
            assertEquals(31.2304, preserved.latitude)
            assertEquals("Hangzhou", preserved.locationLabel)
            assertTrue(preserved.isFavorite)

            // Re-granting access upserts the same media item and reveals it with metadata intact.
            dao.mergeAndApplySyncDelta(
                upserts = listOf(mediaItem(id = 11L, modified = 100L).copy(isFavorite = true)),
                removedIds = emptyList(),
                nowMillis = 6_000L,
            )
            val visible = dao.observeActiveMedia().first().single()
            assertEquals(11L, visible.id)
            assertFalse(visible.partialHidden)
            assertEquals(31.2304, visible.latitude)
            assertEquals("Hangzhou", visible.locationLabel)
        } finally {
            db.close()
        }
    }

    @Test
    fun `merge sync preserves location for unchanged files and resets it after external edits`() = runTest {
        val db = newInMemoryDatabase()
        try {
            val dao = db.mediaDao()
            val geotagged = mediaItem(id = 1L, modified = 100L).copy(
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "Hangzhou",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            )
            dao.upsertAll(listOf(MediaEntity.fromDomain(geotagged)))

            // Unchanged mtime: scanned item carries no location, cached one wins.
            dao.mergeAndApplySyncDelta(
                upserts = listOf(mediaItem(id = 1L, modified = 100L)),
                removedIds = emptyList(),
                nowMillis = 5_000L,
            )
            var entity = dao.getMediaByIds(listOf(1L)).single()
            assertEquals(31.2304, entity.latitude)
            assertEquals(121.4737, entity.longitude)
            assertEquals("Hangzhou", entity.locationLabel)
            assertEquals(MediaItem.GEOCODE_RESOLVED, entity.geocodeStatus)

            // Changed mtime: stale location is dropped and geocoding restarts.
            dao.mergeAndApplySyncDelta(
                upserts = listOf(mediaItem(id = 1L, modified = 200L)),
                removedIds = emptyList(),
                nowMillis = 6_000L,
            )
            entity = dao.getMediaByIds(listOf(1L)).single()
            assertNull(entity.latitude)
            assertNull(entity.longitude)
            assertNull(entity.locationLabel)
            assertEquals(MediaItem.GEOCODE_UNCHECKED, entity.geocodeStatus)
            assertEquals(200L, entity.dateModifiedSeconds)
        } finally {
            db.close()
        }
    }

    @Test
    fun `merge sync preserves trash timestamp and applies removals`() = runTest {
        val db = newInMemoryDatabase()
        try {
            val dao = db.mediaDao()
            val trashedEntity = MediaEntity.fromDomain(
                mediaItem(id = 2L, modified = 100L, trashed = true)
                    .copy(trashedAtMillis = 123_000L),
            )
            dao.upsertAll(
                listOf(
                    trashedEntity,
                    MediaEntity.fromDomain(mediaItem(id = 3L, modified = 100L)),
                ),
            )

            dao.mergeAndApplySyncDelta(
                upserts = listOf(mediaItem(id = 2L, modified = 100L, trashed = true)),
                removedIds = listOf(3L),
                nowMillis = 9_999L,
            )

            val entity = dao.getMediaByIds(listOf(2L)).single()
            assertEquals(123_000L, entity.trashedAtMillis)
            assertTrue(dao.getMediaByIds(listOf(3L)).isEmpty())

            // Restoring the item clears the trash timestamp.
            dao.mergeAndApplySyncDelta(
                upserts = listOf(mediaItem(id = 2L, modified = 100L, trashed = false)),
                removedIds = emptyList(),
                nowMillis = 10_999L,
            )
            assertNull(dao.getMediaByIds(listOf(2L)).single().trashedAtMillis)
        } finally {
            db.close()
        }
    }

    @Test
    fun `detects external rename or cross-album move via generationModified change`() {
        val scanned = listOf(
            stamp(id = 1L, modified = 100L, generationModified = 5L),
            stamp(id = 2L, modified = 100L, generationModified = 9L),
        )
        val existing = listOf(
            stamp(id = 1L, modified = 100L, generationModified = 5L),
            stamp(id = 2L, modified = 100L, generationModified = 8L),
        )

        val delta = MediaSyncDiffCalculator.calculate(scanned, existing)

        assertTrue(delta.hasChanges)
        assertEquals(listOf(2L), delta.upsertIds)
        assertTrue(delta.removedIds.isEmpty())
    }

    @Test
    fun `failed exif probe preserves previous camera exif and stays queued for retry`() = runTest {
        val db = newInMemoryDatabase()
        try {
            val dao = db.mediaDao()
            val original = mediaItem(id = 61L, modified = 100L).copy(
                dateTakenProbed = true,
                hasCameraExif = true,
            )
            dao.upsertAll(listOf(MediaEntity.fromDomain(original)))

            val failedProbe = mediaItem(id = 61L, modified = 100L).copy(
                dateTakenProbed = false,
                hasCameraExif = false,
            )
            dao.mergeAndApplySyncDelta(
                upserts = listOf(failedProbe),
                removedIds = emptyList(),
                nowMillis = 7_000L,
            )

            val stillEligible = dao.getMediaByIds(listOf(61L)).single()
            assertTrue(stillEligible.hasCameraExif)
            assertFalse(stillEligible.dateTakenProbed)
            assertFalse(dao.getAllPreservedLocalFields().single().dateTakenProbed)
            assertTrue(dao.getAllPreservedLocalFields().single().hasCameraExif)

            val successfulProbeNoExif = mediaItem(id = 61L, modified = 100L).copy(
                dateTakenProbed = true,
                hasCameraExif = false,
            )
            dao.mergeAndApplySyncDelta(
                upserts = listOf(successfulProbeNoExif),
                removedIds = emptyList(),
                nowMillis = 8_000L,
            )
            val updated = dao.getMediaByIds(listOf(61L)).single()
            assertFalse(updated.hasCameraExif)
            assertTrue(updated.dateTakenProbed)
        } finally {
            db.close()
        }
    }

    @Test
    fun `merge sync updates name and bucket on generationModified change while preserving location`() = runTest {
        val db = newInMemoryDatabase()
        try {
            val dao = db.mediaDao()
            val original = mediaItem(id = 42L, modified = 100L).copy(
                generationModified = 10L,
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "Shanghai",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            )
            dao.upsertAll(listOf(MediaEntity.fromDomain(original)))

            val renamedAndMoved = mediaItem(id = 42L, modified = 100L).copy(
                displayName = "VACATION_01.jpg",
                bucketId = 99L,
                bucketName = "Trips",
                relativePath = "Pictures/Trips/",
                generationModified = 11L,
            )
            dao.mergeAndApplySyncDelta(
                upserts = listOf(renamedAndMoved),
                removedIds = emptyList(),
                nowMillis = 5_000L,
            )

            val updated = dao.getMediaByIds(listOf(42L)).single()
            assertEquals("VACATION_01.jpg", updated.displayName)
            assertEquals(99L, updated.bucketId)
            assertEquals("Trips", updated.bucketName)
            assertEquals(11L, updated.generationModified)
            assertEquals("Shanghai", updated.locationLabel)
            assertEquals(MediaItem.GEOCODE_RESOLVED, updated.geocodeStatus)
            assertEquals(11L, dao.getAllPreservedLocalFields().single().generationModified)
        } finally {
            db.close()
        }
    }

    @Test
    fun `merge sync resets location on same-second in-place edit via generationModified`() = runTest {
        val db = newInMemoryDatabase()
        try {
            val dao = db.mediaDao()
            val original = mediaItem(id = 51L, modified = 100L).copy(
                generationModified = 20L,
                sizeBytes = 2_048L,
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "Shanghai",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            )
            val sameSizeOriginal = mediaItem(id = 52L, modified = 100L).copy(
                generationModified = 30L,
                sizeBytes = 2_048L,
                latitude = 39.9042,
                longitude = 116.4074,
                locationLabel = "Beijing",
                geocodeStatus = MediaItem.GEOCODE_RESOLVED,
            )
            dao.upsertAll(
                listOf(
                    MediaEntity.fromDomain(original),
                    MediaEntity.fromDomain(sameSizeOriginal),
                ),
            )

            // Same dateModifiedSeconds (100L), bumped generationModified:
            // - id 51: sizeBytes changed (in-place edit with different file size)
            // - id 52: identical size/dimensions and identical metadata (in-place same-size EXIF/content edit)
            val editedSize = mediaItem(id = 51L, modified = 100L).copy(
                generationModified = 21L,
                sizeBytes = 4_096L,
            )
            val editedSameSize = mediaItem(id = 52L, modified = 100L).copy(
                generationModified = 31L,
                sizeBytes = 2_048L,
            )
            dao.mergeAndApplySyncDelta(
                upserts = listOf(editedSize, editedSameSize),
                removedIds = emptyList(),
                nowMillis = 6_000L,
            )

            val updated51 = dao.getMediaByIds(listOf(51L)).single()
            assertNull(updated51.latitude)
            assertNull(updated51.longitude)
            assertNull(updated51.locationLabel)
            assertEquals(MediaItem.GEOCODE_UNCHECKED, updated51.geocodeStatus)
            assertEquals(21L, updated51.generationModified)

            val updated52 = dao.getMediaByIds(listOf(52L)).single()
            assertNull(updated52.latitude)
            assertNull(updated52.longitude)
            assertNull(updated52.locationLabel)
            assertEquals(MediaItem.GEOCODE_UNCHECKED, updated52.geocodeStatus)
            assertEquals(31L, updated52.generationModified)
        } finally {
            db.close()
        }
    }

    private fun stamp(
        id: Long,
        modified: Long,
        favorite: Boolean = false,
        trashed: Boolean = false,
        partialHidden: Boolean = false,
        generationModified: Long = 0L,
        dateTakenProbed: Boolean = true,
    ): MediaSyncStamp = MediaSyncStamp(
        id = id,
        dateModifiedSeconds = modified,
        isFavorite = favorite,
        isTrashed = trashed,
        partialHidden = partialHidden,
        generationModified = generationModified,
        dateTakenProbed = dateTakenProbed,
    )
}
