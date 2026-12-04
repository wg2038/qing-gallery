package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings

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
        val root = PureJsonReader(rawJson).parseValue() as? Map<String, Any?>
            ?: error("Backup JSON root must be an object")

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

    private fun quoteJson(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}

private class PureJsonReader(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        require(pos < input.length) { "Unexpected end of JSON" }
        return when (val ch = input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> expectLiteral("true", true)
            'f' -> expectLiteral("false", false)
            'n' -> expectLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> error("Unexpected JSON char '$ch' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            require(peek() == '"') { "Expected JSON key at $pos" }
            val key = parseString()
            skipWhitespace()
            require(peek() == ':') { "Expected ':' at $pos" }
            pos++
            map[key] = parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> error("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val list = ArrayList<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> error("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    require(pos < input.length) { "Unterminated escape" }
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            require(pos + 4 <= input.length) { "Invalid unicode escape" }
                            val code = input.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> error("Invalid escape '\\$esc'")
                    }
                }
                else -> sb.append(ch)
            }
        }
        error("Unterminated JSON string")
    }

    private fun parseNumber(): Number {
        val start = pos
        while (pos < input.length && input[pos] in "-+0123456789.eE") {
            pos++
        }
        val token = input.substring(start, pos)
        return token.toLongOrNull() ?: token.toDouble()
    }

    private fun <T> expectLiteral(lit: String, value: T): T {
        require(input.startsWith(lit, startIndex = pos)) { "Expected $lit at $pos" }
        pos += lit.length
        return value
    }

    private fun peek(): Char {
        require(pos < input.length) { "Unexpected EOF" }
        return input[pos]
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }
}
