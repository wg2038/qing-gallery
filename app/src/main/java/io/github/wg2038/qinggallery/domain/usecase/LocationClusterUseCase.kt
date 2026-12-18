package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Parses ISO-6709 coordinate strings commonly embedded in MP4/MOV video metadata
 * (for example "+30.2741+120.1551/" or "+30.2741-120.1551+12.34/").
 */
object Iso6709LocationParser {
    private val pattern = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)(?:[+-]\d+(?:\.\d+)?)?/?$""")

    fun parse(raw: String?): Pair<Double, Double>? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = pattern.matchEntire(trimmed) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        return if (LocationNormalizer.isValidCoordinate(lat, lon)) lat to lon else null
    }
}

/**
 * Pure normalization helpers for coordinates, batch geocode cache keys, and address segments.
 */
object LocationNormalizer {
    fun isValidCoordinate(lat: Double?, lon: Double?): Boolean {
        if (lat == null || lon == null) return false
        if (!lat.isFinite() || !lon.isFinite()) return false
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return false
        return !(abs(lat) < 1e-6 && abs(lon) < 1e-6)
    }

    /**
     * Rounds coordinates onto a ~1.1 km (0.01 degree) grid so burst or same-spot shots
     * share a single reverse-geocoding query.
     */
    fun coordinateBucketKey(lat: Double, lon: Double): String {
        val latBucket = (lat * 100.0).roundToInt()
        val lonBucket = (lon * 100.0).roundToInt()
        return "$latBucket:$lonBucket"
    }

    /** Latin transliterations of Chinese administrative levels, e.g. "Dong Guan Shi". */
    private val PINYIN_ADMIN_SUFFIX_TOKENS = setOf("shi", "sheng", "qu", "zhou", "xian", "zizhiqu")
    private val ENGLISH_ADMIN_SUFFIX_TOKENS = setOf("province")

    private val CHINA_ALIASES = setOf("china", "prc", "cn", "中国", "中國", "中华人民共和国", "中華人民共和國")

    private const val SEPARATOR = " · "

    /**
     * Builds the persisted `city · province` label used by search, place grouping and the viewer.
     *
     * Only two levels are kept on purpose: districts and country names made the label read like a
     * postal address, and the country is dropped whenever the city already implies it.
     */
    fun formatComponents(
        locality: String?,
        subLocality: String?,
        adminArea: String?,
        countryName: String?,
    ): String? {
        val city = sanitizeComponent(locality) ?: sanitizeComponent(subLocality)
        val region = sanitizeComponent(adminArea)
        val country = sanitizeComponent(countryName)

        val parts = ArrayList<String>(2)
        city?.let(parts::add)
        region?.takeIf { candidate -> parts.none { it.equals(candidate, ignoreCase = true) } }?.let(parts::add)

        if (parts.isEmpty()) {
            parts += country ?: return null
        } else if (parts.size == 1 &&
            !country.isNullOrBlank() &&
            !isChinaAlias(country) &&
            !country.equals(parts.first(), ignoreCase = true)
        ) {
            // Sole city outside China keeps its country, e.g. "Tokyo · Japan".
            parts += country
        }
        return parts.joinToString(SEPARATOR)
    }

    /**
     * Renders a persisted label for display.
     *
     * Chinese reads big-to-small and rarely needs the province, so only the city is shown;
     * Latin locales follow the city-first convention and join the two levels with a comma.
     */
    fun formatForDisplay(locationLabel: String?, locale: Locale): String? {
        val parts = splitLabel(locationLabel)
            ?.map { LocationLabelScript.normalize(it, locale) }
            ?.mapNotNull(::sanitizeComponent)
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return if (locale.language.equals("zh", ignoreCase = true)) {
            parts.first()
        } else {
            parts.take(2).joinToString(", ")
        }
    }

    fun splitLabel(locationLabel: String?): List<String>? =
        locationLabel
            ?.split("·")
            ?.mapNotNull(::sanitizeComponent)
            ?.takeIf { it.isNotEmpty() }

    fun hasHanCharacters(text: String?): Boolean =
        text?.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } == true

    /**
     * Canonical language/script tag persisted alongside a resolved place label so
     * language matching does not rely solely on script heuristics (e.g. overseas
     * Latin place names resolved under a Chinese locale).
     */
    fun localeTag(locale: Locale): String {
        val lang = locale.language.lowercase(Locale.ROOT)
        return if (lang == "zh") {
            if (LocationLabelScript.isTraditional(locale)) "zh-Hant" else "zh-Hans"
        } else {
            lang
        }
    }

    /**
     * True when [locationLabel] was produced for [locale] — using the persisted
     * [locationLocale] tag when available, and falling back to script heuristics
     * for legacy rows written before [locationLocale] existed.
     */
    fun matchesLanguage(
        locationLabel: String?,
        locale: Locale,
        locationLocale: String? = null,
    ): Boolean {
        if (locationLabel == null) return false
        if (!locationLocale.isNullOrBlank()) {
            return locationLocale.equals(localeTag(locale), ignoreCase = true)
        }
        val isJapanese = locale.language.equals("ja", ignoreCase = true)
        // Japanese place names legitimately contain kanji (Han) characters, so
        // a Han label under a Japanese locale is a language match, not a
        // Chinese label that must be re-resolved on every geocode pass.
        if (isJapanese && hasHanCharacters(locationLabel)) return true
        val isChinese = LocationLabelScript.isChinese(locale)
        if (hasHanCharacters(locationLabel) != isChinese) return false
        return !isChinese || LocationLabelScript.isCompatible(locationLabel, locale)
    }

    private fun isChinaAlias(country: String): Boolean =
        CHINA_ALIASES.contains(country.trim().lowercase(Locale.ROOT))

    /**
     * Drops romanized administrative suffixes and collapses the remaining syllables, so
     * "Dong Guan Shi" becomes "Dongguan" while native names are left untouched.
     */
    private fun sanitizeComponent(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (clean.any { it.code > 127 }) return clean

        val tokens = clean.split(' ').filter { it.isNotBlank() }
        if (tokens.size < 2) return normalizeLatinCasing(clean)
        val lastToken = tokens.last().lowercase(Locale.ROOT)
        return when {
            lastToken in PINYIN_ADMIN_SUFFIX_TOKENS -> {
                tokens.dropLast(1).mapIndexed { index, token ->
                    val lower = token.lowercase(Locale.ROOT)
                    if (index == 0) {
                        lower.replaceFirstChar { it.titlecase(Locale.ROOT) }
                    } else {
                        lower
                    }
                }.joinToString("")
            }
            lastToken in ENGLISH_ADMIN_SUFFIX_TOKENS -> {
                normalizeLatinCasing(tokens.dropLast(1).joinToString(" ") { normalizeLatinToken(it) })
            }
            else -> normalizeLatinCasing(clean)
        }
    }

    private fun normalizeLatinCasing(text: String): String {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return text
        val hasUpper = letters.any { it.isUpperCase() }
        val hasLower = letters.any { it.isLowerCase() }
        return if (!hasUpper || !hasLower) {
            text.split(' ').joinToString(" ") { normalizeLatinToken(it) }
        } else {
            text
        }
    }

    private fun normalizeLatinToken(token: String): String {
        if (token.isEmpty()) return token
        val letters = token.filter { it.isLetter() }
        if (letters.isEmpty()) return token
        val allLower = letters.none { it.isUpperCase() }
        val allUpper = letters.none { it.isLowerCase() }
        if (!allLower && !allUpper) return token
        return token.lowercase(Locale.ROOT).replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
        }
    }

    fun extractCityTitle(locationLabel: String?): String? =
        splitLabel(locationLabel)?.firstOrNull()

    fun extractSecondaryRegion(locationLabel: String?): String? =
        splitLabel(locationLabel)?.drop(1)?.takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR)
}

data class CityPlaceGroup(
    val id: String,
    val cityName: String,
    val subtitle: String?,
    val coverItem: MediaItem,
    val items: List<MediaItem>,
    val centerLat: Double?,
    val centerLon: Double?,
)

/**
 * Pure offline city/place grouping and filtering by normalized place key.
 */
object LocationClusterUseCase {

    fun resolvePlaceKey(
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
        isTrashed: Boolean = false,
    ): String? {
        if (isTrashed) return null
        val city = LocationNormalizer.extractCityTitle(locationLabel)
        if (!city.isNullOrBlank()) {
            // Canonical Simplified-Chinese key: the same city stored once as 東莞市 and once as
            // 东莞市 (e.g. from different caches/scripts) must still land in one place group.
            val canonicalCity = LocationLabelScript.normalize(city, Locale.SIMPLIFIED_CHINESE)
            return "city:${canonicalCity.lowercase(Locale.ROOT)}"
        }
        if (LocationNormalizer.isValidCoordinate(latitude, longitude)) {
            val bucket = LocationNormalizer.coordinateBucketKey(latitude!!, longitude!!)
            return "coord:$bucket"
        }
        return null
    }

    fun resolvePlaceKey(item: MediaItem): String? = resolvePlaceKey(
        latitude = item.latitude,
        longitude = item.longitude,
        locationLabel = item.locationLabel,
        isTrashed = item.isTrashed,
    )

    fun filterByPlaceKey(
        items: List<MediaItem>,
        placeKey: String,
    ): List<MediaItem> {
        if (placeKey.isBlank()) return emptyList()
        return items.filter { resolvePlaceKey(it) == placeKey }
    }

    fun countDistinctPlaces(items: List<MediaItem>): Int {
        val keys = HashSet<String>()
        for (item in items) {
            val key = resolvePlaceKey(item)
            if (key != null) {
                keys.add(key)
            }
        }
        return keys.size
    }

    fun buildCityPlaces(
        items: List<MediaItem>,
        coordinateFallbackTitle: String,
    ): List<CityPlaceGroup> {
        val grouped = LinkedHashMap<String, MutableList<MediaItem>>()
        for (item in items) {
            val key = resolvePlaceKey(item) ?: continue
            grouped.getOrPut(key) { ArrayList() }.add(item)
        }
        if (grouped.isEmpty()) return emptyList()

        return grouped.entries.map { (key, bucket) ->
            val sorted = bucket.sortedByDescending { it.effectiveDateMillis }
            val firstWithLabel = sorted.firstOrNull { !it.locationLabel.isNullOrBlank() }
            val geoBucket = sorted.filter { LocationNormalizer.isValidCoordinate(it.latitude, it.longitude) }
            val meanLat = if (geoBucket.isNotEmpty()) geoBucket.sumOf { it.latitude!! } / geoBucket.size else null
            val meanLon = if (geoBucket.isNotEmpty()) {
                var sinSum = 0.0
                var cosSum = 0.0
                for (item in geoBucket) {
                    val rad = Math.toRadians(item.longitude!!)
                    sinSum += sin(rad)
                    cosSum += cos(rad)
                }
                Math.toDegrees(atan2(sinSum, cosSum))
            } else {
                null
            }

            val title: String
            val subtitle: String?
            if (firstWithLabel != null) {
                title = LocationNormalizer.extractCityTitle(firstWithLabel.locationLabel) ?: firstWithLabel.locationLabel!!
                val regions = sorted.mapNotNull { LocationNormalizer.extractSecondaryRegion(it.locationLabel) }
                    .distinct()
                subtitle = regions.firstOrNull()
            } else {
                title = coordinateFallbackTitle
                subtitle = if (meanLat != null && meanLon != null) {
                    String.format(Locale.US, "%.3f°, %.3f°", meanLat, meanLon)
                } else {
                    null
                }
            }

            CityPlaceGroup(
                id = key,
                cityName = title,
                subtitle = subtitle,
                coverItem = sorted.first(),
                items = sorted,
                centerLat = meanLat,
                centerLon = meanLon,
            )
        }.sortedWith(
            compareByDescending<CityPlaceGroup> { it.items.size }
                .thenByDescending { it.coverItem.effectiveDateMillis },
        )
    }
}
