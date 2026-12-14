package io.github.wg2038.qinggallery.data.media

import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaThumbnailCacheKeyTest {

    @Test
    fun `image keys carry v2 prefix to bypass stale EXIF thumbnail cache entries`() {
        assertEquals(
            "ms_thumb_v2_42_1700000000_320",
            mediaThumbnailCacheKey(42L, 1_700_000_000L, 320, MediaType.IMAGE),
        )
    }

    @Test
    fun `video keys are versioned first-frame keys that never collide with system thumbnails`() {
        assertEquals(
            "ms_vthumb_f0_42_1700000000_320",
            mediaThumbnailCacheKey(42L, 1_700_000_000L, 320, MediaType.VIDEO),
        )
    }
}
