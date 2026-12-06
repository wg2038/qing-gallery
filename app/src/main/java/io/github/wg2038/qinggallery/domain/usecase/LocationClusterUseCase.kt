package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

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

    /**
     * Deduplicates and orders city/district/province/country components into a compact label
     * matching FTS search expectations.
     */
    fun formatComponents(
        locality: String?,
        subLocality: String?,
        adminArea: String?,
        countryName: String?,
    ): String? {
        val rawParts = listOf(locality, subLocality, adminArea, countryName)
        val seenLower = HashSet<String>(4)
        val normalized = ArrayList<String>(3)
        for (raw in rawParts) {
            val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val key = clean.lowercase(Locale.ROOT)
            if (seenLower.add(key)) {
                normalized.add(clean)
                if (normalized.size >= 3) break
            }
        }
        return normalized.joinToString(" · ").ifBlank { null }
    }

    fun extractCityTitle(locationLabel: String?): String? {
        val trimmed = locationLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = trimmed.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        return parts.firstOrNull() ?: trimmed
    }

    fun extractSecondaryRegion(locationLabel: String?): String? {
        val trimmed = locationLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = trimmed.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size > 1) parts.drop(1).joinToString(" · ") else null
    }
}

data class MapPhotoCluster(
    val id: String,
    val centerLat: Double,
    val centerLon: Double,
    val label: String,
    val items: List<MediaItem>,
    val coverItem: MediaItem,
)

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
 * Spatial grid clustering for interactive footprint maps and offline-resilient city grouping.
 */
object LocationClusterUseCase {

    fun gridSizeForZoom(zoomLevel: Double): Double = when {
        zoomLevel < 4.5 -> 12.0
        zoomLevel < 7.0 -> 3.0
        zoomLevel < 10.0 -> 0.45
        zoomLevel < 13.0 -> 0.08
        zoomLevel < 15.5 -> 0.015
        else -> 0.0025
    }

    fun clusterForZoom(
        items: List<MediaItem>,
        zoomLevel: Double,
    ): List<MapPhotoCluster> {
        val geoItems = items.filter {
            !it.isTrashed && LocationNormalizer.isValidCoordinate(it.latitude, it.longitude)
        }
        if (geoItems.isEmpty()) return emptyList()

        val cellSize = gridSizeForZoom(zoomLevel)
        val grouped = LinkedHashMap<Pair<Int, Int>, MutableList<MediaItem>>()
        for (item in geoItems) {
            val lat = item.latitude!!
            val lon = item.longitude!!
            val cellX = floor(lat / cellSize).toInt()
            val cellY = floor(lon / cellSize).toInt()
            grouped.getOrPut(cellX to cellY) { ArrayList() }.add(item)
        }

        return grouped.entries.map { (cell, bucket) ->
            val sorted = bucket.sortedByDescending { it.effectiveDateMillis }
            var sumLat = 0.0
            var sumLon = 0.0
            val labelCounts = HashMap<String, Int>()
            for (item in sorted) {
                sumLat += item.latitude!!
                sumLon += item.longitude!!
                val city = LocationNormalizer.extractCityTitle(item.locationLabel)
                if (!city.isNullOrBlank()) {
                    labelCounts[city] = (labelCounts[city] ?: 0) + 1
                }
            }
            val centerLat = sumLat / sorted.size
            val centerLon = sumLon / sorted.size
            val dominantLabel = labelCounts.entries
                .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                ?.key
                ?: String.format(Locale.US, "%.2f°, %.2f°", centerLat, centerLon)

            MapPhotoCluster(
                id = "${cell.first}_${cell.second}",
                centerLat = centerLat,
                centerLon = centerLon,
                label = dominantLabel,
                items = sorted,
                coverItem = sorted.first(),
            )
        }.sortedByDescending { it.items.size }
    }

    private fun resolvePlaceKey(item: MediaItem): String? {
        if (item.isTrashed) return null
        val city = LocationNormalizer.extractCityTitle(item.locationLabel)
        if (!city.isNullOrBlank()) {
            return "city:${city.lowercase(Locale.ROOT)}"
        }
        if (LocationNormalizer.isValidCoordinate(item.latitude, item.longitude)) {
            val bucket = LocationNormalizer.coordinateBucketKey(item.latitude!!, item.longitude!!)
            return "coord:$bucket"
        }
        return null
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
            val meanLon = if (geoBucket.isNotEmpty()) geoBucket.sumOf { it.longitude!! } / geoBucket.size else null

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
