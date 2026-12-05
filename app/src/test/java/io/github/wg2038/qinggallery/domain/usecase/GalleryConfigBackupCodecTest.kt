package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryConfigBackupCodecTest {

    @Test
    fun `encode and decode roundtrips settings and custom albums cleanly while excluding secrets`() {
        val originalSettings = UserGallerySettings(
            themeConfig = QingThemeConfig(
                useDynamicColor = false,
                palette = QingSeedPalette.JadeMist,
                themeMode = QingThemeMode.DARK,
                amoledPureBlack = true,
                useSystemFont = true,
            ),
            gridDensityMode = GridDensityMode.COMPACT_4,
            videoDefaultMuted = false,
            videoAutoPlay = false,
            albumSortOrder = AlbumSortOrder.COUNT_DESC,
            pinnedBucketIds = setOf(101L, 202L),
            hiddenBucketIds = setOf(999L),
            trashRetentionDays = 14,
            stripExifOnShare = true,
            stackSimilarPhotos = false,
            onlineMapTilesEnabled = false,
            localAiIndexingEnabled = true,
            aiRequireCharging = true,
            autoCheckUpdates = false,
        )
        val albums = listOf(
            CustomAlbum(
                id = 5L,
                name = "旅行足迹 \"2026\"",
                itemCount = 12,
                coverUri = "content://1",
                customCoverMediaId = 1L,
                shapeStyle = AlbumCoverShape.CLOVER,
                isPinned = true,
                sortOrder = 2,
                updatedAtMillis = 123456L,
            ),
        )

        val encoded = GalleryConfigBackupCodec.encode(
            settings = originalSettings,
            customAlbums = albums,
            exportedAtMillis = 1_760_000_000_000L,
        )

        val lower = encoded.lowercase()
        assertFalse(lower.contains("pinhash"))
        assertFalse(lower.contains("biometric"))
        assertFalse(lower.contains("locked_vault"))
        assertFalse(lower.contains("keystore"))
        assertFalse(lower.contains("salt"))

        val decoded = GalleryConfigBackupCodec.decode(encoded)
        assertEquals(originalSettings.copy(pendingExpiredTrashCount = 0), decoded.settings)
        assertEquals(1, decoded.customAlbums.size)
        assertEquals("旅行足迹 \"2026\"", decoded.customAlbums.first().name)
        assertEquals(AlbumCoverShape.CLOVER, decoded.customAlbums.first().shapeStyle)
        assertTrue(decoded.customAlbums.first().isPinned)
        assertEquals(2, decoded.customAlbums.first().sortOrder)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `decode rejects unsupported future schema version`() {
        GalleryConfigBackupCodec.decode("""{"schemaVersion": 99, "settings": {}, "customAlbums": []}""")
    }
}
