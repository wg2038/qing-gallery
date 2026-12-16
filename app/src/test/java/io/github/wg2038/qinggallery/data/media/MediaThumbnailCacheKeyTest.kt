package io.github.wg2038.qinggallery.data.media

import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaThumbnailCacheKeyTest {

    @Test
    fun `image keys carry v3 prefix to bypass stale long-edge-capped cache entries`() {
        assertEquals(
            "ms_thumb_v3_42_1700000000_440",
            mediaThumbnailCacheKey(42L, 1_700_000_000L, 440, MediaType.IMAGE),
        )
    }

    @Test
    fun `video keys are versioned first-frame keys that never collide with system thumbnails`() {
        assertEquals(
            "ms_vthumb_f1_42_1700000000_440",
            mediaThumbnailCacheKey(42L, 1_700_000_000L, 440, MediaType.VIDEO),
        )
    }

    @Test
    fun `in-flight coalesce keys separate media, modification time, type, and target size`() {
        val base = resolveThumbnailCoalesceKey(
            contentUri = "content://media/42",
            dateModifiedSeconds = 1_700_000_000L,
            mediaType = MediaType.IMAGE,
            dim = 440,
        )
        assertEquals(base, resolveThumbnailCoalesceKey("content://media/42", 1_700_000_000L, MediaType.IMAGE, 440))
        assertNotEquals(base, resolveThumbnailCoalesceKey("content://media/42", 1_700_000_001L, MediaType.IMAGE, 440))
        assertNotEquals(base, resolveThumbnailCoalesceKey("content://media/42", 1_700_000_000L, MediaType.VIDEO, 440))
        assertNotEquals(base, resolveThumbnailCoalesceKey("content://media/42", 1_700_000_000L, MediaType.IMAGE, 280))
    }
}
