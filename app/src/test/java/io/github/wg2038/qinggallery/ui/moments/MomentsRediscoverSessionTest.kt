package io.github.wg2038.qinggallery.ui.moments

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
            hasCameraExif = true,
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

    @Test
    fun `invalidate clears cache, resets deck, and rejects stale in-flight cache writes`() {
        val session = MomentsRediscoverSession()
        val candidates = (1L..12L).map(::media)
        val today = LocalDate.of(2026, 5, 15)
        val staleVersion = session.currentVersion()
        val curation = MomentsCachedCuration(
            fingerprint = 123L,
            today = today,
            stories = emptyList(),
            yearCapsules = emptyList(),
            candidatePool = candidates,
            candidateById = candidates.associateBy { it.id },
            hiddenBucketIds = emptySet(),
            version = staleVersion,
        )

        session.syncHiddenBucketIds(emptySet())
        assertTrue(session.cacheCuration(curation))
        assertEquals(6, session.nextBatch(candidates, today).size)
        assertNotNull(session.takeInitialCachedState(today))

        session.invalidate()

        assertNull(session.cachedCurationFor(today))
        assertNull(session.takeInitialCachedState(today))
        assertNull(session.tryTakeCachedBatch(today))
        // Stale curation carrying the pre-invalidation version must be rejected.
        assertFalse(session.cacheCuration(curation))
        assertNull(session.cachedCurationFor(today))

        // Writing with the new version succeeds again.
        val refreshed = curation.copy(version = session.currentVersion())
        assertTrue(session.cacheCuration(refreshed))
        assertNotNull(session.cachedCurationFor(today))
    }

    @Test
    fun `cachedCurationFor fails closed when hiddenBucketIds are unknown or mismatched`() {
        val session = MomentsRediscoverSession()
        val candidates = (1L..6L).map(::media)
        val today = LocalDate.of(2026, 5, 15)
        val curation = MomentsCachedCuration(
            fingerprint = 456L,
            today = today,
            stories = emptyList(),
            yearCapsules = emptyList(),
            candidatePool = candidates,
            candidateById = candidates.associateBy { it.id },
            hiddenBucketIds = setOf(10L),
            version = session.currentVersion(),
        )

        assertTrue(session.cacheCuration(curation))
        // Unknown hiddenBucketIds (never synced and no expected set supplied) must fail closed.
        assertNull(session.cachedCurationFor(today))
        assertNull(session.takeInitialCachedState(today))

        session.syncHiddenBucketIds(setOf(10L))
        assertNotNull(session.cachedCurationFor(today))
        assertNull(session.cachedCurationFor(today, currentHiddenBucketIds = setOf(10L, 20L)))

        // Changing known hidden buckets must invalidate the cache immediately.
        session.syncHiddenBucketIds(setOf(10L, 20L))
        assertNull(session.cachedCurationFor(today))

        // Clearing known hidden buckets also invalidates and fails closed.
        val refreshed = curation.copy(
            hiddenBucketIds = setOf(10L, 20L),
            version = session.currentVersion(),
        )
        assertTrue(session.cacheCuration(refreshed))
        assertNotNull(session.cachedCurationFor(today))
        session.clearKnownHiddenBucketIds()
        assertNull(session.cachedCurationFor(today))
    }
}
