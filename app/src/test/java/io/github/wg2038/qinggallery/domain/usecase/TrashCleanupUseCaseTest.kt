package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `never retention returns empty expired list and null remaining days`() {
        val now = 100L * dayMs
        val item = sample(id = 1L, trashed = true, trashedAt = now - 45L * dayMs)

        val expired = TrashCleanupUseCase.findExpiredTrashedItems(listOf(item), retentionDays = 0, nowMillis = now)
        assertTrue(expired.isEmpty())
        assertNull(TrashCleanupUseCase.remainingDays(item, retentionDays = 0, nowMillis = now))
    }

    @Test
    fun `remainingDays rounds up partial days accurately`() {
        val now = 100L * dayMs
        val item = sample(id = 1L, trashed = true, trashedAt = now - (10L * dayMs + 1_000L))
        assertEquals(20, TrashCleanupUseCase.remainingDays(item, retentionDays = 30, nowMillis = now))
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
