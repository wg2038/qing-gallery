package io.github.wg2038.qinggallery.ui.moments

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsRediscoverSessionTest {

    private fun media(id: Long): MediaItem {
        val date = LocalDate.of(2026, 1, 1).plusDays(id)
        val millis = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        return MediaItem(
            id = id,
            contentUri = "content://media/$id",
            displayName = "IMG_$id.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = millis,
            dateAddedSeconds = millis / 1000L,
            dateModifiedSeconds = millis / 1000L,
            sizeBytes = 1_000L,
            width = 4000,
            height = 3000,
            durationMillis = 0L,
            bucketId = 10L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isFavorite = false,
            isTrashed = false,
        )
    }

    @Test
    fun `consecutive nextBatch calls return six unique photos per batch`() {
        val session = MomentsRediscoverSession()
        val candidates = (1L..18L).map(::media)
        val today = LocalDate.of(2026, 5, 15)

        val first = session.nextBatch(candidates, today)
        val second = session.nextBatch(candidates, today)
        val third = session.nextBatch(candidates, today)
        val fourth = session.nextBatch(candidates, today)

        assertEquals(6, first.size)
        assertEquals(6, second.size)
        assertEquals(6, third.size)
        assertEquals(6, fourth.size)
        assertTrue(first.toSet().intersect(second.toSet()).isEmpty())
        assertTrue(second.toSet().intersect(third.toSet()).isEmpty())
        assertTrue(third.toSet().intersect(fourth.toSet()).isEmpty())
        assertEquals(18, (first + second + third).toSet().size)
    }
}
