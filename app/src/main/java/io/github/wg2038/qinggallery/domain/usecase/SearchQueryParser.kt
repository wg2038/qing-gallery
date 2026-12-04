package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.Instant
import java.time.ZoneId

/**
 * Structured representation of an offline search query combining dates, media types,
 * special categories, and remaining free-text tokens (city, filename, album).
 */
data class ParsedSearchQuery(
    val rawQuery: String,
    val year: Int? = null,
    val month: Int? = null,
    val requiredMediaType: MediaType? = null,
    val requiredMimeExtension: String? = null,
    val onlyFavorites: Boolean = false,
    val onlyScreenshots: Boolean = false,
    val onlyGifs: Boolean = false,
    val onlyDocuments: Boolean = false,
    val textTerms: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = year == null &&
            month == null &&
            requiredMediaType == null &&
            requiredMimeExtension == null &&
            !onlyFavorites &&
            !onlyScreenshots &&
            !onlyGifs &&
            !onlyDocuments &&
            textTerms.isEmpty()

    val hasStructuredFiltersOnly: Boolean
        get() = !isEmpty && textTerms.isEmpty()
}

data class LocationCluster(
    val label: String,
    val count: Int,
    val coverUri: String,
)

/**
 * Pure offline query parser supporting Chinese/English dates ("2025年10月", "2025-10", "2026年"),
 * media type & extension keywords ("视频", "mp4", "动图", "gif", "截图", "文档", "收藏"),
 * and free-text location/filename/album tokens.
 */
object SearchQueryParser {

    private val yearMonthRegex = Regex("""(?<!\d)(19\d{2}|20\d{2})\s*[年\-/.]\s*(1[0-2]|0?[1-9])月?(?!\d)""")
    private val yearOnlyRegex = Regex("""(?<!\d)(19\d{2}|20\d{2})年?(?!\d)""")
    private val monthOnlyRegex = Regex("""(?<!\d)(1[0-2]|0?[1-9])月(?!\d)""")

    private val videoKeywords = setOf("视频", "录像", "video", "videos", "movie")
    private val videoExtensions = setOf("mp4", "mov", "mkv", "webm", "avi", "3gp")
    private val imageKeywords = setOf("照片", "图片", "photo", "photos", "image", "images")
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "dng", "raw")
    private val gifKeywords = setOf("动图", "gif", "gifs")
    private val screenshotKeywords = setOf("截图", "屏幕截图", "截屏", "screenshot", "screenshots")
    private val documentKeywords = setOf("文档", "扫描", "证件", "document", "documents", "scan")
    private val favoriteKeywords = setOf("收藏", "喜欢", "favorite", "favorites", "fav")

    fun parse(rawInput: String): ParsedSearchQuery {
        var remaining = rawInput.trim()
        if (remaining.isEmpty()) return ParsedSearchQuery(rawQuery = "")

        var year: Int? = null
        var month: Int? = null

        val ymMatch = yearMonthRegex.find(remaining)
        if (ymMatch != null) {
            year = ymMatch.groupValues[1].toIntOrNull()
            month = ymMatch.groupValues[2].toIntOrNull()
            remaining = remaining.removeRange(ymMatch.range)
        } else {
            val yMatch = yearOnlyRegex.find(remaining)
            if (yMatch != null) {
                year = yMatch.groupValues[1].toIntOrNull()
                remaining = remaining.removeRange(yMatch.range)
            }
            val mMatch = monthOnlyRegex.find(remaining)
            if (mMatch != null) {
                month = mMatch.groupValues[1].toIntOrNull()
                remaining = remaining.removeRange(mMatch.range)
            }
        }

        var requiredMediaType: MediaType? = null
        var requiredMimeExtension: String? = null
        var onlyFavorites = false
        var onlyScreenshots = false
        var onlyGifs = false
        var onlyDocuments = false
        val freeTokens = mutableListOf<String>()

        val tokens = remaining.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        for (rawToken in tokens) {
            val normalized = rawToken.trim().trimStart('.').lowercase()
            when {
                normalized in videoKeywords -> requiredMediaType = MediaType.VIDEO
                normalized in videoExtensions -> {
                    requiredMediaType = MediaType.VIDEO
                    requiredMimeExtension = normalized
                }
                normalized in imageKeywords -> requiredMediaType = MediaType.IMAGE
                normalized in imageExtensions -> {
                    requiredMediaType = MediaType.IMAGE
                    requiredMimeExtension = if (normalized == "jpg") "jpeg" else normalized
                }
                normalized in gifKeywords -> {
                    onlyGifs = true
                    requiredMediaType = MediaType.IMAGE
                }
                normalized in screenshotKeywords -> onlyScreenshots = true
                normalized in documentKeywords -> onlyDocuments = true
                normalized in favoriteKeywords -> onlyFavorites = true
                else -> freeTokens += rawToken
            }
        }

        return ParsedSearchQuery(
            rawQuery = rawInput.trim(),
            year = year,
            month = month,
            requiredMediaType = requiredMediaType,
            requiredMimeExtension = requiredMimeExtension,
            onlyFavorites = onlyFavorites,
            onlyScreenshots = onlyScreenshots,
            onlyGifs = onlyGifs,
            onlyDocuments = onlyDocuments,
            textTerms = freeTokens,
        )
    }
}

/**
 * Pure matcher applying [ParsedSearchQuery] constraints (date, mime, category, text) over media items.
 */
object SearchMediaMatcher {

    fun filter(
        items: List<MediaItem>,
        parsed: ParsedSearchQuery,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<MediaItem> {
        if (parsed.isEmpty) return emptyList()
        return items.filter { item ->
            !item.isTrashed && matchesItem(item, parsed, zoneId)
        }
    }

    fun matchesItem(
        item: MediaItem,
        parsed: ParsedSearchQuery,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (parsed.requiredMediaType != null && item.mediaType != parsed.requiredMediaType) {
            return false
        }
        if (parsed.requiredMimeExtension != null) {
            val ext = parsed.requiredMimeExtension
            val mimeMatch = item.mimeType.lowercase().contains(ext)
            val nameMatch = item.displayName.lowercase().endsWith(".$ext") ||
                (ext == "jpeg" && item.displayName.lowercase().endsWith(".jpg"))
            if (!mimeMatch && !nameMatch) return false
        }
        if (parsed.onlyFavorites && !item.isFavorite) return false
        if (parsed.onlyScreenshots && !AlbumAggregationUseCase.isScreenshot(item)) return false
        if (parsed.onlyGifs && !item.isAnimatedOrGif) return false
        if (parsed.onlyDocuments && !AlbumAggregationUseCase.isDocumentLike(item)) return false

        if (parsed.year != null || parsed.month != null) {
            val date = Instant.ofEpochMilli(item.effectiveDateMillis).atZone(zoneId).toLocalDate()
            if (parsed.year != null && date.year != parsed.year) return false
            if (parsed.month != null && date.monthValue != parsed.month) return false
        }

        if (parsed.textTerms.isNotEmpty()) {
            val searchable = buildString {
                append(item.displayName).append(' ')
                append(item.bucketName).append(' ')
                append(item.relativePath).append(' ')
                append(item.mimeType).append(' ')
                item.locationLabel?.let { append(it) }
            }.lowercase()

            for (term in parsed.textTerms) {
                if (!searchable.contains(term.lowercase())) {
                    return false
                }
            }
        }

        return true
    }

    fun extractLocationClusters(items: List<MediaItem>): List<LocationCluster> =
        items
            .asSequence()
            .filter { !it.isTrashed && !it.locationLabel.isNullOrBlank() }
            .groupBy { it.locationLabel!!.trim() }
            .map { (label, group) ->
                val sorted = group.sortedByDescending { it.effectiveDateMillis }
                LocationCluster(
                    label = label,
                    count = sorted.size,
                    coverUri = sorted.first().contentUri,
                )
            }
            .sortedByDescending { it.count }
}
