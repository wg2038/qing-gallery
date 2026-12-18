package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Structured representation of an offline search query combining dates, media types,
 * special categories, and remaining free-text tokens (city, filename, album).
 */
data class ParsedSearchQuery(
    val rawQuery: String,
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null,
    val requiredMediaType: MediaType? = null,
    val requiredMimeExtension: String? = null,
    val onlyFavorites: Boolean = false,
    val onlyScreenshots: Boolean = false,
    val onlyGifs: Boolean = false,
    val onlyRaw: Boolean = false,
    val textTerms: List<String> = emptyList(),
    val hasConflictingConstraints: Boolean = false,
) {
    val isEmpty: Boolean
        get() = year == null &&
            month == null &&
            day == null &&
            requiredMediaType == null &&
            requiredMimeExtension == null &&
            !onlyFavorites &&
            !onlyScreenshots &&
            !onlyGifs &&
            !onlyRaw &&
            !hasConflictingConstraints &&
            textTerms.isEmpty()
}

data class LocationCluster(
    val label: String,
    val count: Int,
    val coverUri: String,
)

/**
 * Pure offline query parser supporting Chinese/English dates ("2025-10-15", "2025年10月15日",
 * "2025年10月", "2025-10", "2026年"), media type & extension keywords ("视频", "mp4", "raw",
 * "动图", "gif", "截图", "收藏"), and free-text location/filename/album tokens.
 */
object SearchQueryParser {

    private val fullDateRegex = Regex(
        """(?<!\d)(19\d{2}|20\d{2})\s*[年\-/.]\s*(1[0-2]|0?[1-9])\s*[月\-/.]\s*(3[01]|[12]\d|0?[1-9])[日号號]?(?!\d)""",
    )
    private val yearMonthRegex = Regex("""(?<!\d)(19\d{2}|20\d{2})\s*[年\-/.]\s*(1[0-2]|0?[1-9])月?(?!\d)""")
    private val yearOnlyRegex = Regex("""(?<!\d)(19\d{2}|20\d{2})年?(?!\d)""")
    private val monthDayRegex = Regex(
        """(?<!\d)(1[0-2]|0?[1-9])(?:\s*月\s*(3[01]|[12]\d|0?[1-9])[日号號]?|\s*[\-/.]\s*(3[01]|[12]\d|0?[1-9]))(?!\d)""",
    )
    private val monthOnlyRegex = Regex("""(?<!\d)(1[0-2]|0?[1-9])月(?!\d)""")

    private val videoKeywords = setOf("视频", "录像", "視頻", "影片", "video", "videos", "movie")
    private val videoExtensions = setOf("mp4", "mov", "mkv", "webm", "avi", "3gp")
    private val imageKeywords = setOf("照片", "图片", "photo", "photos", "image", "images")
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "dng")
    private val rawKeywords = setOf("raw")
    private val gifKeywords = setOf("动图", "動圖", "gif", "gifs")
    private val screenshotKeywords = setOf("截图", "屏幕截图", "截屏", "截圖", "螢幕截圖", "screenshot", "screenshots")
    private val favoriteKeywords = setOf("收藏", "喜欢", "最愛", "我的最愛", "favorite", "favorites", "fav")

    fun parse(rawInput: String): ParsedSearchQuery {
        var remaining = rawInput.trim()
        if (remaining.isEmpty()) return ParsedSearchQuery(rawQuery = "")

        var year: Int? = null
        var month: Int? = null
        var day: Int? = null

        val fullDateMatch = findStandaloneDateMatch(remaining, fullDateRegex)
        val parsedDay = fullDateMatch?.groupValues?.get(3)?.toIntOrNull()
        if (fullDateMatch != null && parsedDay != null && parsedDay in 1..31) {
            year = fullDateMatch.groupValues[1].toIntOrNull()
            month = fullDateMatch.groupValues[2].toIntOrNull()
            day = parsedDay
            remaining = remaining.removeRange(fullDateMatch.range)
        } else {
            val ymMatch = findStandaloneDateMatch(remaining, yearMonthRegex)
            if (ymMatch != null) {
                year = ymMatch.groupValues[1].toIntOrNull()
                month = ymMatch.groupValues[2].toIntOrNull()
                remaining = remaining.removeRange(ymMatch.range)
            } else {
                val yMatch = findStandaloneDateMatch(remaining, yearOnlyRegex)
                if (yMatch != null) {
                    year = yMatch.groupValues[1].toIntOrNull()
                    remaining = remaining.removeRange(yMatch.range)
                }
                val mdMatch = findStandaloneDateMatch(remaining, monthDayRegex)
                val mdDay = mdMatch?.let { m ->
                    m.groupValues[2].ifEmpty { m.groupValues[3] }.toIntOrNull()
                }
                if (mdMatch != null && mdDay != null && mdDay in 1..31) {
                    month = mdMatch.groupValues[1].toIntOrNull()
                    day = mdDay
                    remaining = remaining.removeRange(mdMatch.range)
                } else {
                    val mMatch = findStandaloneDateMatch(remaining, monthOnlyRegex)
                    if (mMatch != null) {
                        month = mMatch.groupValues[1].toIntOrNull()
                        remaining = remaining.removeRange(mMatch.range)
                    }
                }
            }
        }

        var requiredMediaType: MediaType? = null
        var requiredMimeExtension: String? = null
        var onlyFavorites = false
        var onlyScreenshots = false
        var onlyGifs = false
        var onlyRaw = false
        var hasConflictingConstraints = false
        val freeTokens = mutableListOf<String>()

        fun requireMediaType(type: MediaType) {
            if (requiredMediaType != null && requiredMediaType != type) {
                hasConflictingConstraints = true
            } else {
                requiredMediaType = type
            }
        }

        fun requireMimeExtension(ext: String) {
            if (requiredMimeExtension != null && requiredMimeExtension != ext) {
                hasConflictingConstraints = true
            } else {
                requiredMimeExtension = ext
            }
        }

        val tokens = remaining.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        for (rawToken in tokens) {
            val normalized = rawToken.trim().trimStart('.').lowercase()
            when {
                normalized in videoKeywords -> requireMediaType(MediaType.VIDEO)
                normalized in videoExtensions -> {
                    requireMediaType(MediaType.VIDEO)
                    requireMimeExtension(normalized)
                }
                normalized in imageKeywords -> requireMediaType(MediaType.IMAGE)
                normalized in rawKeywords -> {
                    onlyRaw = true
                    requireMediaType(MediaType.IMAGE)
                }
                normalized in imageExtensions -> {
                    requireMediaType(MediaType.IMAGE)
                    requireMimeExtension(if (normalized == "jpg") "jpeg" else normalized)
                }
                normalized in gifKeywords -> {
                    onlyGifs = true
                    requireMediaType(MediaType.IMAGE)
                }
                normalized in screenshotKeywords -> onlyScreenshots = true
                normalized in favoriteKeywords -> onlyFavorites = true
                else -> freeTokens += rawToken
            }
        }

        return ParsedSearchQuery(
            rawQuery = rawInput.trim(),
            year = year,
            month = month,
            day = day,
            requiredMediaType = requiredMediaType,
            requiredMimeExtension = requiredMimeExtension,
            onlyFavorites = onlyFavorites,
            onlyScreenshots = onlyScreenshots,
            onlyGifs = onlyGifs,
            onlyRaw = onlyRaw,
            textTerms = freeTokens,
            hasConflictingConstraints = hasConflictingConstraints,
        )
    }

    private fun findStandaloneDateMatch(text: String, regex: Regex): MatchResult? {
        return regex.findAll(text).firstOrNull { match ->
            val start = match.range.first
            val end = match.range.last
            val prevIsIdentifier = start > 0 && isIdentifierOrPathChar(text[start - 1])
            val nextIsIdentifier = end < text.lastIndex && isIdentifierOrPathChar(text[end + 1])
            !prevIsIdentifier && !nextIsIdentifier
        }
    }

    private fun isIdentifierOrPathChar(ch: Char): Boolean {
        return ch in 'a'..'z' ||
            ch in 'A'..'Z' ||
            ch in '0'..'9' ||
            ch == '_' ||
            ch == '-' ||
            ch == '.' ||
            ch == '/' ||
            ch == '\\'
    }
}

/**
 * Pure matcher applying [ParsedSearchQuery] constraints (date, mime, category, text) over media items.
 */
object SearchMediaMatcher {

    private data class NormalizedTextTerm(
        val lower: String,
        val simplifiedLower: String,
    )

    fun filter(
        items: List<MediaItem>,
        parsed: ParsedSearchQuery,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<MediaItem> {
        if (parsed.isEmpty || parsed.hasConflictingConstraints) return emptyList()
        val normalizedTerms = precomputeTerms(parsed.textTerms)
        return items.filter { item ->
            !item.isTrashed && matchesItemInternal(item, parsed, normalizedTerms, zoneId)
        }
    }

    fun matchesItem(
        item: MediaItem,
        parsed: ParsedSearchQuery,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean = matchesItemInternal(item, parsed, precomputeTerms(parsed.textTerms), zoneId)

    private fun precomputeTerms(terms: List<String>): List<NormalizedTextTerm> {
        if (terms.isEmpty()) return emptyList()
        return terms.map { term ->
            NormalizedTextTerm(
                lower = term.lowercase(),
                simplifiedLower = LocationLabelScript
                    .normalize(term, Locale.SIMPLIFIED_CHINESE)
                    .lowercase(),
            )
        }
    }

    private fun matchesItemInternal(
        item: MediaItem,
        parsed: ParsedSearchQuery,
        normalizedTerms: List<NormalizedTextTerm>,
        zoneId: ZoneId,
    ): Boolean {
        if (parsed.hasConflictingConstraints) return false
        if (parsed.requiredMediaType != null && item.mediaType != parsed.requiredMediaType) {
            return false
        }
        if (parsed.onlyRaw && !item.isRaw) return false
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

        if (parsed.year != null || parsed.month != null || parsed.day != null) {
            val date = Instant.ofEpochMilli(item.effectiveDateMillis).atZone(zoneId).toLocalDate()
            if (parsed.year != null && date.year != parsed.year) return false
            if (parsed.month != null && date.monthValue != parsed.month) return false
            if (parsed.day != null && date.dayOfMonth != parsed.day) return false
        }

        if (normalizedTerms.isNotEmpty()) {
            val searchable = buildString {
                append(item.displayName).append(' ')
                append(item.bucketName).append(' ')
                append(item.relativePath).append(' ')
                append(item.mimeType).append(' ')
                item.locationLabel?.let { append(it) }
            }.lowercase()
            var normalizedLocation: String? = null

            for (term in normalizedTerms) {
                if (searchable.contains(term.lower)) continue
                val locationLabel = item.locationLabel
                if (locationLabel != null) {
                    val normLoc = normalizedLocation ?: LocationLabelScript
                        .normalize(locationLabel, Locale.SIMPLIFIED_CHINESE)
                        .lowercase()
                        .also { normalizedLocation = it }
                    if (normLoc.contains(term.simplifiedLower)) continue
                }
                return false
            }
        }

        return true
    }
}
