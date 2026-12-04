package io.github.wg2038.qinggallery.domain.model

/**
 * Media item kind backed by MediaStore.Files media_type.
 */
enum class MediaType {
    IMAGE,
    VIDEO,
}

/**
 * Adaptive timeline density presets switched via two-finger pinch gestures.
 */
enum class GridDensityMode(val columns: Int) {
    STANDARD_3(columns = 3),
    COMPACT_4(columns = 4),
    MONTHLY_5(columns = 5),
    ;

    fun zoomIn(): GridDensityMode = when (this) {
        MONTHLY_5 -> COMPACT_4
        COMPACT_4 -> STANDARD_3
        STANDARD_3 -> STANDARD_3
    }

    fun zoomOut(): GridDensityMode = when (this) {
        STANDARD_3 -> COMPACT_4
        COMPACT_4 -> MONTHLY_5
        MONTHLY_5 -> MONTHLY_5
    }
}

/**
 * Canonical domain representation of a local photo or video indexed from MediaStore.
 */
data class MediaItem(
    val id: Long,
    val contentUri: String,
    val displayName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val dateTakenMillis: Long,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMillis: Long,
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String? = null,
    val trashedAtMillis: Long? = null,
    val dHash: Long? = null,
    val geocodeStatus: Int = GEOCODE_UNCHECKED,
) {
    /** Effective timestamp in milliseconds prioritizing DATE_TAKEN over DATE_ADDED. */
    val effectiveDateMillis: Long
        get() = if (dateTakenMillis > 0L) dateTakenMillis else dateAddedSeconds * 1000L

    val isAnimatedOrGif: Boolean
        get() = mimeType.equals("image/gif", ignoreCase = true)

    val isRaw: Boolean
        get() {
            if (mediaType != MediaType.IMAGE) return false
            val lowerMime = mimeType.lowercase()
            if (lowerMime.contains("dng") || lowerMime.contains("raw") ||
                lowerMime.contains("cr2") || lowerMime.contains("nef") || lowerMime.contains("arw")
            ) {
                return true
            }
            val dotIdx = displayName.lastIndexOf('.')
            if (dotIdx < 0) return false
            val ext = displayName.substring(dotIdx + 1).lowercase()
            return ext in RAW_EXTENSIONS
        }

    companion object {
        const val GEOCODE_UNCHECKED = 0
        const val GEOCODE_RESOLVED = 1
        const val GEOCODE_NO_GPS = 2
        const val GEOCODE_NEEDS_REVERSE = 3

        private val RAW_EXTENSIONS = setOf("dng", "raw", "cr2", "cr3", "nef", "arw", "orf", "raf", "rw2", "pef")
    }
}

/**
 * Local memory collection category computed strictly on-device.
 */
enum class MemoryCategory {
    ON_THIS_DAY,
    LAST_WEEKEND,
    RECENT_HIGHLIGHTS,
    FLASHBACK,
}

/**
 * Curated on-device memory story cluster rendered in the Memories hero carousel.
 */
data class MemoryCluster(
    val id: String,
    val category: MemoryCategory,
    val title: String,
    val subtitle: String,
    val coverUri: String,
    val items: List<MediaItem>,
)

/**
 * Current synchronization state of the MediaStore -> Room incremental indexer.
 */
data class MediaScanState(
    val isScanning: Boolean = false,
    val lastSyncedAtMillis: Long = 0L,
    val indexedCount: Int = 0,
)
