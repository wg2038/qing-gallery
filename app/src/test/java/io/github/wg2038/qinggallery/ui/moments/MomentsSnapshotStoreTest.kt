package io.github.wg2038.qinggallery.ui.moments

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.MemoryStoryKind
import io.github.wg2038.qinggallery.domain.usecase.YearCapsule
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MomentsSnapshotStoreTest {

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
            isFavorite = id % 2L == 0L,
            isTrashed = false,
            locationLabel = "Tokyo",
            hasCameraExif = true,
        )
    }

    private fun sampleState(): MomentsUiState {
        val items = (1L..4L).map(::media)
        val story = MemoryStory(
            id = "story",
            kind = MemoryStoryKind.TRIP,
            cover = items.first(),
            items = items,
            cityName = "Tokyo",
            startMillis = items.minOf { it.effectiveDateMillis },
            endMillis = items.maxOf { it.effectiveDateMillis },
            years = listOf(2026),
            dayCount = 4,
        )
        val capsule = YearCapsule(
            year = 2026,
            count = items.size,
            cover = items[2],
            startMillis = items.minOf { it.effectiveDateMillis },
            endMillis = items.maxOf { it.effectiveDateMillis },
            items = items,
        )
        return MomentsUiState(
            isLoading = false,
            stories = listOf(story),
            rediscover = items.take(2),
            yearCapsules = listOf(capsule),
        )
    }

    private fun tempFile(): File {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return File(app.cacheDir, "moments_snapshot_test_${System.nanoTime()}.json")
    }

    @Test
    fun `snapshot store roundtrip preserves covers, item ids, and rediscover tiles`() {
        val file = tempFile()
        val today = LocalDate.of(2026, 5, 15)
        val state = sampleState()
        val snapshot = MomentsPersistedSnapshot.fromUiState(
            state = state,
            today = today,
            hiddenBucketIds = setOf(11L, 12L),
        )
        assertNotNull(snapshot)
        val store = MomentsSnapshotStore(file)
        store.save(snapshot!!)

        val loaded = MomentsSnapshotStore(file).load()
        assertNotNull(loaded)
        loaded!!
        assertEquals(today.toEpochDay(), loaded.todayEpochDay)
        assertEquals(setOf(11L, 12L), loaded.hiddenBucketIds)
        assertEquals(state.rediscover, loaded.rediscover)

        val restored = loaded.toUiState()
        assertFalse(restored.isLoading)
        assertEquals(1, restored.stories.size)
        val story = restored.stories.single()
        assertEquals("story", story.id)
        assertEquals(MemoryStoryKind.TRIP, story.kind)
        assertEquals("Tokyo", story.cityName)
        assertEquals(4, story.count)
        assertEquals(state.stories.single().cover, story.cover)
        assertEquals(listOf(1L, 2L, 3L, 4L), story.items.map { it.id })
        assertEquals(state.stories.single().items.first(), story.items.first())

        val capsule = restored.yearCapsules.single()
        assertEquals(2026, capsule.year)
        assertEquals(4, capsule.count)
        assertEquals(state.yearCapsules.single().cover, capsule.cover)
        val second = capsule.items.firstOrNull { it.id != capsule.cover.id }
        assertNotNull(second)
        assertEquals(state.yearCapsules.single().items.first { it.id != state.yearCapsules.single().cover.id }, second)
        file.delete()
    }

    @Test
    fun `persisted session snapshot validates day and hidden buckets and clears on invalidation`() {
        val file = tempFile()
        val today = LocalDate.of(2026, 5, 15)
        val store = MomentsSnapshotStore(file)
        val snapshot = MomentsPersistedSnapshot.fromUiState(
            state = sampleState(),
            today = today,
            hiddenBucketIds = emptySet(),
        )!!
        store.save(snapshot)

        val session = MomentsRediscoverSession(snapshotStore = store)
        session.restoreFromDisk()
        session.syncHiddenBucketIds(emptySet())
        val initial = session.takePersistedInitialState(today)
        assertNotNull(initial)
        assertFalse(initial!!.isLoading)
        assertEquals(2, initial.rediscover.size)
        assertNull(session.takePersistedInitialState(today.plusDays(1)))

        session.syncHiddenBucketIds(setOf(99L))
        assertNull(session.takePersistedInitialState(today))
        assertFalse(file.exists())

        // A fresh session also sees nothing after the hidden-bucket mismatch deleted the cache.
        val reopened = MomentsRediscoverSession(snapshotStore = store)
        reopened.restoreFromDisk()
        reopened.syncHiddenBucketIds(setOf(99L))
        assertNull(reopened.takePersistedInitialState(today))
    }

    @Test
    fun `session invalidate clears persisted snapshot on disk`() {
        val file = tempFile()
        val today = LocalDate.of(2026, 5, 15)
        val store = MomentsSnapshotStore(file)
        store.save(
            MomentsPersistedSnapshot.fromUiState(
                state = sampleState(),
                today = today,
                hiddenBucketIds = emptySet(),
            )!!,
        )
        val session = MomentsRediscoverSession(snapshotStore = store)
        session.restoreFromDisk()
        session.syncHiddenBucketIds(emptySet())
        session.invalidate()
        assertNull(session.takePersistedInitialState(today))
        assertFalse(file.exists())
        assertTrue(session.persistUiState(today, emptySet(), sampleState(), session.currentVersion()))
        assertTrue(file.exists())
        file.delete()
    }
}
