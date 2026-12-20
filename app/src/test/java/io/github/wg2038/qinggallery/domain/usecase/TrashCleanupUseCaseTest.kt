package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashCleanupUseCaseTest {

    private val dayMs = 86_400_000L

    @Test
    fun `finds only trashed items older than retention period`() {
        val now = 100L * dayMs
        val items = listOf(
            sample(id = 1L, trashed = true, trashedAt = now - 35L * dayMs),
            sample(id = 2L, trashed = true, trashedAt = now - 30L * dayMs),
            sample(id = 3L, trashed = true, trashedAt = now - 10L * dayMs),
            sample(id = 4L, trashed = false, trashedAt = now - 60L * dayMs),
        )

        val expired = TrashCleanupUseCase.findExpiredTrashedItems(
            items = items,
            retentionDays = 30,
            nowMillis = now,
        )

        assertEquals(listOf(1L, 2L), expired.map { it.id })
    }

    @Test
    fun `null, zero, or negative trashed timestamps do not expire based on ancient dateModifiedSeconds`() {
        val now = 100L * dayMs
        val items = listOf(
            // Unknown or invalid trashedAt values must NOT fall back to ancient
            // dateModifiedSeconds (sample() uses 1_000L, well past retention).
            sample(id = 1L, trashed = true, trashedAt = null),
            sample(id = 2L, trashed = true, trashedAt = 0L),
            sample(id = 3L, trashed = true, trashedAt = -dayMs),
            sample(id = 4L, trashed = true, trashedAt = 0L)
                .copy(dateModifiedSeconds = 0L),
            sample(id = 5L, trashed = true, trashedAt = now - 35L * dayMs),
        )

        val expired = TrashCleanupUseCase.findExpiredTrashedItems(
            items = items,
            retentionDays = 30,
            nowMillis = now,
        )

        assertEquals(listOf(5L), expired.map { it.id })
    }

    @Test
    fun `zero retention day budget disables cleanup entirely`() {
        val now = 100L * dayMs
        val item = sample(id = 1L, trashed = true, trashedAt = now - 45L * dayMs)

        val expired = TrashCleanupUseCase.findExpiredTrashedItems(listOf(item), retentionDays = 0, nowMillis = now)
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `abnormal forward clock jump skips automatic trash cleanup`() {
        val baseWall = 100L * dayMs
        val baseElapsed = 10L * dayMs
        val recentTrashed = sample(id = 1L, trashed = true, trashedAt = baseWall - 2L * dayMs)

        // Same-boot wall clock jumped forward by 40 days while elapsedRealtime only advanced 1 hour.
        val jumpedSameBoot = TrashCleanupUseCase.findExpiredTrashedItems(
            items = listOf(recentTrashed),
            retentionDays = 30,
            nowMillis = baseWall + 40L * dayMs,
            lastTrustedClockMillis = baseWall,
            nowElapsedMillis = baseElapsed + 3_600_000L,
            lastTrustedElapsedMillis = baseElapsed,
        )
        assertTrue(jumpedSameBoot.isEmpty())

        // Cross-boot extreme forward jump (> 180 days) also skips cleanup.
        val jumpedCrossBoot = TrashCleanupUseCase.findExpiredTrashedItems(
            items = listOf(recentTrashed),
            retentionDays = 30,
            nowMillis = baseWall + 200L * dayMs,
            lastTrustedClockMillis = baseWall,
            nowElapsedMillis = 1_000L, // rebooted
            lastTrustedElapsedMillis = baseElapsed,
        )
        assertTrue(jumpedCrossBoot.isEmpty())

        // Legitimate same-boot progression (wall and elapsed both advance 35 days) expires normally.
        val normalExpired = TrashCleanupUseCase.findExpiredTrashedItems(
            items = listOf(recentTrashed),
            retentionDays = 30,
            nowMillis = baseWall + 35L * dayMs,
            lastTrustedClockMillis = baseWall,
            nowElapsedMillis = baseElapsed + 35L * dayMs,
            lastTrustedElapsedMillis = baseElapsed,
        )
        assertEquals(listOf(1L), normalExpired.map { it.id })

        // Future trashedAt timestamp must not expire.
        val futureItem = sample(id = 2L, trashed = true, trashedAt = baseWall + dayMs)
        assertTrue(
            TrashCleanupUseCase.findExpiredTrashedItems(
                items = listOf(futureItem),
                retentionDays = 30,
                nowMillis = baseWall,
            ).isEmpty(),
        )
    }

    private fun sample(id: Long, trashed: Boolean, trashedAt: Long?): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_000_000L,
        dateAddedSeconds = 1_000L,
        dateModifiedSeconds = 1_000L,
        sizeBytes = 2048L,
        width = 1080,
        height = 1920,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = trashed,
        trashedAtMillis = trashedAt,
    )
}
