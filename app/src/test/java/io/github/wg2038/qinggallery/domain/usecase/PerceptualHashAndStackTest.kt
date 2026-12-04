package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class PerceptualHashAndStackTest {

    @Test
    fun `identical and slightly perturbed gradients have small hamming distance`() {
        val lumaA = IntArray(9 * 8) { idx -> (idx % 9) * 28 }
        val lumaB = IntArray(9 * 8) { idx -> (idx % 9) * 28 + if (idx == 0) 2 else 0 }
        val lumaInverted = IntArray(9 * 8) { idx -> (8 - (idx % 9)) * 28 }

        val hashA = PerceptualHash.computeDHashFromLuma(lumaA)
        val hashB = PerceptualHash.computeDHashFromLuma(lumaB)
        val hashInv = PerceptualHash.computeDHashFromLuma(lumaInverted)

        assertEquals(0, PerceptualHash.hammingDistance(hashA, hashB))
        assertTrue(PerceptualHash.areSimilar(hashA, hashB))
        assertFalse(PerceptualHash.areSimilar(hashA, hashInv))
    }

    @Test
    fun `photo stack groups similar burst photos and picks favorite or highest resolution`() {
        val baseTime = LocalDate.of(2026, 12, 5).atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val burst = listOf(
            img(id = 10L, dateMs = baseTime + 2000L, hash = 0x1234L, width = 1000, height = 1000),
            img(id = 11L, dateMs = baseTime + 1000L, hash = 0x1235L, width = 2000, height = 2000, fav = true),
            img(id = 12L, dateMs = baseTime, hash = 0x1230L, width = 1500, height = 1500),
            img(id = 13L, dateMs = baseTime - 15_000L, hash = 0x1234L, width = 1000, height = 1000),
        )

        val useCase = PhotoStackUseCase()
        val stacks = useCase.groupStacks(burst)

        assertEquals(2, stacks.size)
        assertEquals(3, stacks[0].size)
        assertEquals(11L, stacks[0].representative.id)
        assertEquals(1, stacks[1].size)
        assertEquals(13L, stacks[1].representative.id)
    }

    @Test
    fun `timeline grouping preserves stack items when collapseStacks is enabled`() {
        val day = LocalDate.of(2026, 12, 5)
        val baseTime = day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val items = listOf(
            img(id = 1L, dateMs = baseTime + 800L, hash = 0xAAAAL),
            img(id = 2L, dateMs = baseTime, hash = 0xAAAAL),
            img(id = 3L, dateMs = baseTime - 30_000L, hash = 0xFFFF0000FFFF0000UL.toLong()),
        )

        val feed = TimelineGroupingUseCase().buildTimeline(
            items = items,
            densityMode = GridDensityMode.STANDARD_3,
            today = day,
            zoneId = ZoneOffset.UTC,
            collapseStacks = true,
        )

        val tiles = feed.entries.filterIsInstance<TimelineEntry.MediaTile>()
        assertEquals(2, tiles.size)
        assertEquals(2, tiles[0].stackCount)
        assertEquals(1, tiles[1].stackCount)
        assertEquals(3, feed.totalMediaCount)
    }

    private fun img(
        id: Long,
        dateMs: Long,
        hash: Long? = null,
        width: Int = 1080,
        height: Int = 1080,
        fav: Boolean = false,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = dateMs,
        dateAddedSeconds = dateMs / 1000L,
        dateModifiedSeconds = dateMs / 1000L,
        sizeBytes = 4096L,
        width = width,
        height = height,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = fav,
        isTrashed = false,
        dHash = hash,
    )
}
