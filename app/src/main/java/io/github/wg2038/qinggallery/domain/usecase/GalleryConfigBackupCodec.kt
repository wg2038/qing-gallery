package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.util.SimpleJsonParser
import io.github.wg2038.qinggallery.domain.util.SimpleJsonParser.quoteJson

data class BackupAlbumSpec(
    val name: String,
    val shapeStyle: AlbumCoverShape,
    val isPinned: Boolean,
    val sortOrder: Int,
)

data class GalleryConfigBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long,
    val settings: UserGallerySettings,
    val customAlbums: List<BackupAlbumSpec>,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Pure Kotlin JSON configuration backup/restore codec.
 * Strictly exports theme, browsing, folder visibility, AI throttling preferences, and virtual album
 * schemas while intentionally excluding all PIN hashes, biometric flags, Keystore keys, and Vault secrets.
 */
object GalleryConfigBackupCodec {

    fun encode(
        settings: UserGallerySettings,
        customAlbums: List<CustomAlbum>,
        exportedAtMillis: Long = System.currentTimeMillis(),
    ): String {
        val sb = StringBuilder(512)
        sb.append("{\n")
        sb.append("  \"schemaVersion\": ").append(GalleryConfigBackupPayload.CURRENT_SCHEMA_VERSION).append(",\n")
        sb.append("  \"exportedAtMillis\": ").append(exportedAtMillis).append(",\n")
        sb.append("  \"settings\": {\n")
        sb.append("    \"useDynamicColor\": ").append(settings.themeConfig.useDynamicColor).append(",\n")
        sb.append("    \"palette\": ").append(quoteJson(settings.themeConfig.palette.name)).append(",\n")
        sb.append("    \"themeMode\": ").append(quoteJson(settings.themeConfig.themeMode.name)).append(",\n")
        sb.append("    \"amoledPureBlack\": ").append(settings.themeConfig.amoledPureBlack).append(",\n")
        sb.append("    \"useSystemFont\": ").append(settings.themeConfig.useSystemFont).append(",\n")
        sb.append("    \"gridDensityMode\": ").append(quoteJson(settings.gridDensityMode.name)).append(",\n")
        sb.append("    \"albumSortOrder\": ").append(quoteJson(settings.albumSortOrder.name)).append(",\n")
        sb.append("    \"videoDefaultMuted\": ").append(settings.videoDefaultMuted).append(",\n")
        sb.append("    \"videoAutoPlay\": ").append(settings.videoAutoPlay).append(",\n")
        sb.append("    \"trashRetentionDays\": ").append(settings.trashRetentionDays).append(",\n")
        sb.append("    \"stripExifOnShare\": ").append(settings.stripExifOnShare).append(",\n")
        sb.append("    \"stackSimilarPhotos\": ").append(settings.stackSimilarPhotos).append(",\n")
        sb.append("    \"onlineMapTilesEnabled\": ").append(settings.onlineMapTilesEnabled).append(",\n")
        sb.append("    \"localAiIndexingEnabled\": ").append(settings.localAiIndexingEnabled).append(",\n")
        sb.append("    \"aiRequireCharging\": ").append(settings.aiRequireCharging).append(",\n")
        sb.append("    \"autoCheckUpdates\": ").append(settings.autoCheckUpdates).append(",\n")
        sb.append("    \"pinnedBucketIds\": [").append(settings.pinnedBucketIds.sorted().joinToString(", ")).append("],\n")
        sb.append("    \"hiddenBucketIds\": [").append(settings.hiddenBucketIds.sorted().joinToString(", ")).append("]\n")
        sb.append("  },\n")
        sb.append("  \"customAlbums\": [")
        customAlbums.forEachIndexed { idx, album ->
            if (idx > 0) sb.append(',')
            sb.append("\n    {\n")
            sb.append("      \"name\": ").append(quoteJson(album.name)).append(",\n")
            sb.append("      \"shapeStyle\": ").append(quoteJson(album.shapeStyle.name)).append(",\n")
            sb.append("      \"isPinned\": ").append(album.isPinned).append(",\n")
            sb.append("      \"sortOrder\": ").append(album.sortOrder).append("\n")
            sb.append("    }")
        }
        if (customAlbums.isNotEmpty()) sb.append("\n  ")
        sb.append("]\n}")
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(rawJson: String): GalleryConfigBackupPayload {
        val root = SimpleJsonParser.parseObject(rawJson)

        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt() ?: 1
        require(schemaVersion in 1..GalleryConfigBackupPayload.CURRENT_SCHEMA_VERSION) {
            "Unsupported backup schemaVersion: $schemaVersion"
        }
        val exportedAt = (root["exportedAtMillis"] as? Number)?.toLong() ?: 0L
        val settingsObj = root["settings"] as? Map<String, Any?> ?: emptyMap()

        val palette = (settingsObj["palette"] as? String)?.let { raw ->
            QingSeedPalette.entries.firstOrNull { it.name == raw }
        } ?: QingSeedPalette.QingSky

        val themeMode = (settingsObj["themeMode"] as? String)?.let { raw ->
            QingThemeMode.entries.firstOrNull { it.name == raw }
        } ?: QingThemeMode.SYSTEM

        val gridDensity = (settingsObj["gridDensityMode"] as? String)?.let { raw ->
            GridDensityMode.entries.firstOrNull { it.name == raw }
        } ?: GridDensityMode.STANDARD_3

        val sortOrder = (settingsObj["albumSortOrder"] as? String)?.let { raw ->
            AlbumSortOrder.entries.firstOrNull { it.name == raw }
        } ?: AlbumSortOrder.RECENT

        val pinnedBuckets = (settingsObj["pinnedBucketIds"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toLong() }
            ?.toSet()
            .orEmpty()

        val hiddenBuckets = (settingsObj["hiddenBucketIds"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toLong() }
            ?.toSet()
            .orEmpty()

        val settings = UserGallerySettings(
            themeConfig = QingThemeConfig(
                useDynamicColor = settingsObj["useDynamicColor"] as? Boolean ?: true,
                palette = palette,
                themeMode = themeMode,
                amoledPureBlack = settingsObj["amoledPureBlack"] as? Boolean ?: false,
                useSystemFont = settingsObj["useSystemFont"] as? Boolean ?: false,
            ),
            gridDensityMode = gridDensity,
            videoDefaultMuted = settingsObj["videoDefaultMuted"] as? Boolean ?: true,
            videoAutoPlay = settingsObj["videoAutoPlay"] as? Boolean ?: true,
            albumSortOrder = sortOrder,
            pinnedBucketIds = pinnedBuckets,
            hiddenBucketIds = hiddenBuckets,
            trashRetentionDays = ((settingsObj["trashRetentionDays"] as? Number)?.toInt() ?: 30).coerceIn(1, 365),
            stripExifOnShare = settingsObj["stripExifOnShare"] as? Boolean ?: false,
            stackSimilarPhotos = settingsObj["stackSimilarPhotos"] as? Boolean ?: true,
            onlineMapTilesEnabled = settingsObj["onlineMapTilesEnabled"] as? Boolean ?: true,
            localAiIndexingEnabled = settingsObj["localAiIndexingEnabled"] as? Boolean ?: true,
            aiRequireCharging = settingsObj["aiRequireCharging"] as? Boolean ?: false,
            autoCheckUpdates = settingsObj["autoCheckUpdates"] as? Boolean ?: true,
        )

        val albumsRaw = root["customAlbums"] as? List<*> ?: emptyList<Any?>()
        val albums = albumsRaw.mapNotNull { entry ->
            val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
            val name = (obj["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            BackupAlbumSpec(
                name = name,
                shapeStyle = AlbumCoverShape.fromStorage(obj["shapeStyle"] as? String),
                isPinned = obj["isPinned"] as? Boolean ?: false,
                sortOrder = (obj["sortOrder"] as? Number)?.toInt() ?: 0,
            )
        }

        return GalleryConfigBackupPayload(
            schemaVersion = schemaVersion,
            exportedAtMillis = exportedAt,
            settings = settings,
            customAlbums = albums,
        )
    }
}
