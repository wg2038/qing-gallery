package io.github.wg2038.qinggallery

import io.github.wg2038.qinggallery.data.exif.CborDecoder
import io.github.wg2038.qinggallery.data.exif.CborFormatException
import io.github.wg2038.qinggallery.data.exif.CborValue
import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp
import io.github.wg2038.qinggallery.data.repository.MediaSyncDiffCalculator
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.MemoryStoryKind
import io.github.wg2038.qinggallery.domain.usecase.MomentsCurationUseCase
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BugFixRegressionTest {

    @Test(expected = CborFormatException::class)
    fun `CborDecoder rejects deeply nested arrays without StackOverflowError`() {
        val nested = ByteArray(1000) { 0x81.toByte() } + byteArrayOf(0x00)
        CborDecoder(nested).decode()
    }

    @Test(expected = CborFormatException::class)
    fun `CborDecoder rejects 64-bit oversized byte string length without Int truncation`() {
        // Major type 2 (bytes), additional 27 (uint64) = 0x5B, length = 0x0000000100000004 (2^32 + 4)
        val crafted = byteArrayOf(
            0x5B,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x04,
            0x01, 0x02, 0x03, 0x04,
        )
        CborDecoder(crafted).decode()
    }

    @Test
    fun `CborValue untagged handles deep tag chains iteratively`() {
        var value: CborValue = CborValue.UnsignedInt(42L)
        repeat(5000) {
            value = CborValue.TagValue(18L, value)
        }
        assertEquals(CborValue.UnsignedInt(42L), value.untagged())
    }

    @Test
    fun `MediaSyncDiffCalculator skips already partialHidden rows under partial access`() {
        val scanned = listOf(
            MediaSyncStamp(id = 1L, dateModifiedSeconds = 100L, isFavorite = false, isTrashed = false),
        )
        val existing = listOf(
            MediaSyncStamp(id = 1L, dateModifiedSeconds = 100L, isFavorite = false, isTrashed = false),
            MediaSyncStamp(id = 2L, dateModifiedSeconds = 90L, isFavorite = false, isTrashed = false, partialHidden = true),
        )
        val partialDelta = MediaSyncDiffCalculator.calculate(
            scannedStamps = scanned,
            existingStamps = existing,
            preserveAlreadyHidden = true,
        )
        assertFalse(partialDelta.hasChanges)
        assertTrue(partialDelta.removedIds.isEmpty())

        val fullDelta = MediaSyncDiffCalculator.calculate(
            scannedStamps = scanned,
            existingStamps = existing,
            preserveAlreadyHidden = false,
        )
        assertEquals(listOf(2L), fullDelta.removedIds)
    }

    @Test
    fun `MomentsCurationUseCase does not label 3-day-old Dec photo as years ago on Jan 2`() {
        val zone = ZoneId.of("UTC")
        val dec30Millis = LocalDate.of(2025, 12, 30).atStartOfDay(zone).toInstant().toEpochMilli()
        val item = samplePhoto(id = 10L, dateMillis = dec30Millis)
        val useCase = MomentsCurationUseCase()

        val stories = useCase.buildMemoryStories(
            candidates = listOf(item),
            today = LocalDate.of(2026, 1, 2),
            zone = zone,
        )
        assertFalse(stories.any { it.kind == MemoryStoryKind.THIS_WEEK_YEARS_AGO })
    }

    @Test
    fun `MomentsCurationUseCase weightedOrder ranks high-weight favorites ahead of low-weight items`() {
        val zone = ZoneId.of("UTC")
        val baseMillis = LocalDate.of(2025, 6, 15).atStartOfDay(zone).toInstant().toEpochMilli()
        val favorite = samplePhoto(id = 1L, dateMillis = baseMillis, isFavorite = true, width = 4000, height = 3000)
        val plain = samplePhoto(id = 2L, dateMillis = baseMillis, isFavorite = false, width = 600, height = 600)
        val useCase = MomentsCurationUseCase()

        var favoriteWins = 0
        repeat(100) { seed ->
            val deck = useCase.buildRediscoverDeck(
                candidates = listOf(plain, favorite),
                seed = seed.toLong() + 1L,
                limit = 2,
                zone = zone,
            )
            if (deck.first().id == favorite.id) favoriteWins++
        }
        assertTrue("Expected favorite to win > 65% of draws, got $favoriteWins/100", favoriteWins > 65)
    }

    private fun samplePhoto(
        id: Long,
        dateMillis: Long,
        isFavorite: Boolean = false,
        width: Int = 2000,
        height: Int = 1500,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = dateMillis,
        dateAddedSeconds = dateMillis / 1000L,
        dateModifiedSeconds = dateMillis / 1000L,
        sizeBytes = 1024L * 1024L,
        width = width,
        height = height,
        durationMillis = 0L,
        bucketId = 100L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = isFavorite,
        isTrashed = false,
        hasCameraExif = true,
    )
}
