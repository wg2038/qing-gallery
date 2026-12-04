package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateFinderUseCaseTest {

    @Test
    fun `groups exact and similar images and prefers high-res sharpest or favorite keeper`() {
        val sharpHiRes = samplePhoto(id = 1L, dHash = 0x1111_2222_3333_4444L, width = 4000, height = 3000, size = 3_000_000L)
        val blurryCopy = samplePhoto(id = 2L, dHash = 0x1111_2222_3333_4445L, width = 2000, height = 1500, size = 900_000L)
        val favoriteLowRes = samplePhoto(id = 3L, dHash = 0x7777_0000_1111_2222L, width = 1200, height = 900, size = 500_000L, fav = true)
        val nonFavHiRes = samplePhoto(id = 4L, dHash = 0x7777_0000_1111_22FFL, width = 3000, height = 2250, size = 2_000_000L, fav = false)
        val unrelated = samplePhoto(id = 5L, dHash = -0x5555_5555_5555_5555L, width = 4000, height = 3000, size = 2_500_000L)

        val groups = DuplicateFinderUseCase.findDuplicateGroups(
            mediaItems = listOf(sharpHiRes, blurryCopy, favoriteLowRes, nonFavHiRes, unrelated),
            sharpnessScores = mapOf(1L to 22f, 2L to 4f),
        )
        assertEquals(2, groups.size)

        val exactGroup = groups.first { it.kind == DuplicateGroupKind.EXACT_OR_NEAR }
        assertEquals(1L, exactGroup.bestItemId)

        val favGroup = groups.first { it.id.contains("3") }
        assertEquals(3L, favGroup.bestItemId)

        val deleteDefaults = DuplicateFinderUseCase.defaultDeleteSelection(groups)
        assertTrue(2L in deleteDefaults)
        assertTrue(4L in deleteDefaults)
        assertFalse(1L in deleteDefaults)
        assertFalse(3L in deleteDefaults)
        assertEquals(2_900_000L, DuplicateFinderUseCase.calculateReclaimableBytes(
            listOf(sharpHiRes, blurryCopy, favoriteLowRes, nonFavHiRes, unrelated).associateBy { it.id },
            deleteDefaults,
        ))
    }

    private fun samplePhoto(
        id: Long,
        dHash: Long,
        width: Int,
        height: Int,
        size: Long,
        fav: Boolean = false,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_710_000_000_000L + id,
        dateAddedSeconds = 1_710_000_000L,
        dateModifiedSeconds = 1_710_000_000L,
        sizeBytes = size,
        width = width,
        height = height,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = fav,
        isTrashed = false,
        dHash = dHash,
    )
}
