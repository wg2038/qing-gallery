package io.github.wg2038.qinggallery.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Rich local metadata extracted from MediaStore + AndroidX ExifInterface + local Geocoder.
 */
data class ExifMetadata(
    val mediaId: Long,
    val displayName: String,
    val mimeType: String,
    val dateTimeFormatted: String,
    val resolutionText: String,
    val megapixelsText: String?,
    val fileSizeFormatted: String,
    val cameraName: String?,
    val apertureFormatted: String?,
    val shutterSpeedFormatted: String?,
    val isoFormatted: String?,
    val focalLengthFormatted: String?,
    val latitude: Double?,
    val longitude: Double?,
    val coordinatesFormatted: String?,
    val resolvedLocation: String?,
    val storagePathText: String,
    val isUltraHdr: Boolean = false,
    val isRaw: Boolean = false,
    val colorSpaceLabel: String? = null,
)

/**
 * Pure formatting helpers for photographic EXIF parameters, file sizes, and coordinates.
 */
object ExifFormatter {

    fun formatDateTime(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val pattern = if (locale.language.startsWith("zh", ignoreCase = true)) {
            "yyyy年M月d日 HH:mm:ss"
        } else {
            "MMM d, yyyy · HH:mm:ss"
        }
        return Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .format(DateTimeFormatter.ofPattern(pattern, locale))
    }

    /**
     * Compact timestamp for the fullscreen viewer top bar: omits seconds and current year
     * to prevent truncation while preserving full-precision timestamps in [formatDateTime].
     */
    fun formatCompactDateTime(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        referenceYear: Int = Instant.now().atZone(zoneId).year,
    ): String {
        val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        val isChinese = locale.language.startsWith("zh", ignoreCase = true)
        val sameYear = zoned.year == referenceYear
        val pattern = when {
            isChinese && sameYear -> "M月d日 HH:mm"
            isChinese -> "yyyy年M月d日 HH:mm"
            sameYear -> "MMM d · HH:mm"
            else -> "MMM d, yyyy · HH:mm"
        }
        return zoned.format(DateTimeFormatter.ofPattern(pattern, locale))
    }

    fun formatAperture(fNumber: Double?): String? {
        if (fNumber == null || fNumber <= 0.0 || fNumber.isNaN()) return null
        val rounded = (fNumber * 10.0).roundToInt() / 10.0
        return if (rounded % 1.0 == 0.0) {
            "f/${rounded.toInt()}"
        } else {
            String.format(Locale.US, "f/%.1f", rounded)
        }
    }

    fun formatExposureTime(seconds: Double?): String? {
        if (seconds == null || seconds <= 0.0 || seconds.isNaN()) return null
        return if (seconds < 0.5) {
            val denominator = (1.0 / seconds).roundToInt().coerceAtLeast(2)
            "1/$denominator s"
        } else if (seconds < 10.0) {
            String.format(Locale.US, "%.1f s", seconds).replace(".0 s", " s")
        } else {
            "${seconds.roundToInt()} s"
        }
    }

    fun formatIso(isoValue: String?): String? {
        val clean = isoValue?.trim()?.takeWhile { it.isDigit() }?.takeIf { it.isNotEmpty() } ?: return null
        return "ISO $clean"
    }

    fun formatFocalLength(focalMm: Double?): String? {
        if (focalMm == null || focalMm <= 0.0 || focalMm.isNaN()) return null
        val rounded = (focalMm * 10.0).roundToInt() / 10.0
        return if (rounded % 1.0 == 0.0) {
            "${rounded.toInt()} mm"
        } else {
            String.format(Locale.US, "%.1f mm", rounded)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatMegapixels(width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        val mp = (width.toLong() * height.toLong()) / 1_000_000.0
        if (mp < 0.1) return null
        return String.format(Locale.US, "%.1f MP", mp)
    }

    fun formatCoordinates(lat: Double, lon: Double): String {
        val latDir = if (lat >= 0.0) "N" else "S"
        val lonDir = if (lon >= 0.0) "E" else "W"
        return String.format(
            Locale.US,
            "%.4f° %s, %.4f° %s",
            abs(lat),
            latDir,
            abs(lon),
            lonDir,
        )
    }

    fun formatCameraName(make: String?, model: String?): String? {
        val cleanMake = make?.trim().orEmpty()
        val cleanModel = model?.trim().orEmpty()
        return when {
            cleanModel.isEmpty() && cleanMake.isEmpty() -> null
            cleanModel.isEmpty() -> cleanMake
            cleanMake.isEmpty() -> cleanModel
            cleanModel.startsWith(cleanMake, ignoreCase = true) -> cleanModel
            else -> "$cleanMake $cleanModel"
        }
    }

    /**
     * Maps MIME type (with filename extension fallback) to a compact uppercase badge label
     * such as `HEIC`, `JPEG`, `PNG`, `DNG`, `RAW`, or `MP4`.
     */
    fun formatMediaBadge(
        mimeType: String,
        displayName: String = "",
    ): String {
        val lowerMime = mimeType.trim().lowercase(Locale.US)
        val ext = displayName.substringAfterLast('.', "").trim().lowercase(Locale.US)
        return when {
            lowerMime.contains("heic") || ext == "heic" -> "HEIC"
            lowerMime.contains("heif") || ext == "heif" -> "HEIF"
            lowerMime.contains("jpeg") || lowerMime.contains("jpg") -> "JPEG"
            lowerMime.contains("png") -> "PNG"
            lowerMime.contains("webp") -> "WEBP"
            lowerMime.contains("gif") -> "GIF"
            lowerMime.contains("avif") -> "AVIF"
            lowerMime.contains("dng") || ext == "dng" -> "DNG"
            lowerMime.contains("cr3") || ext == "cr3" -> "CR3"
            lowerMime.contains("cr2") || ext == "cr2" -> "CR2"
            lowerMime.contains("nef") || ext == "nef" -> "NEF"
            lowerMime.contains("arw") || ext == "arw" -> "ARW"
            lowerMime.contains("raf") || ext == "raf" -> "RAF"
            lowerMime.contains("orf") || ext == "orf" -> "ORF"
            lowerMime.contains("rw2") || ext == "rw2" -> "RW2"
            lowerMime.contains("pef") || ext == "pef" -> "PEF"
            lowerMime.contains("raw") || ext == "raw" -> "RAW"
            lowerMime.contains("mp4") -> "MP4"
            lowerMime.contains("quicktime") || ext == "mov" -> "MOV"
            lowerMime.contains("matroska") || ext == "mkv" -> "MKV"
            lowerMime.contains("webm") -> "WEBM"
            lowerMime.contains("3gpp") -> "3GP"
            else -> lowerMime.substringAfter('/', "")
                .substringAfter("x-", "")
                .substringBefore(';')
                .trim()
                .uppercase(Locale.US)
                .takeIf { it.isNotEmpty() && it != "*" }
                ?: ext.uppercase(Locale.US)
        }
    }

    fun isRawFormat(
        mimeType: String,
        displayName: String = "",
    ): Boolean {
        val lowerMime = mimeType.trim().lowercase(Locale.US)
        val ext = displayName.substringAfterLast('.', "").trim().lowercase(Locale.US)
        return RAW_KEYWORDS.any { lowerMime.contains(it) } || ext in RAW_EXTENSIONS
    }

    fun hasUltraHdrXmp(xmpXml: String?): Boolean {
        if (xmpXml.isNullOrBlank()) return false
        return xmpXml.contains("hdrgm:Version", ignoreCase = true) ||
            xmpXml.contains("GainMap", ignoreCase = true)
    }

    fun formatColorSpaceLabel(rawName: String?): String? {
        val clean = rawName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            clean.contains("P3", ignoreCase = true) -> "Display P3"
            clean.contains("2020", ignoreCase = true) -> "BT.2020"
            clean.contains("Adobe", ignoreCase = true) -> "Adobe RGB"
            clean.contains("sRGB", ignoreCase = true) -> "sRGB"
            else -> clean
        }
    }

    private val RAW_KEYWORDS = setOf("dng", "raw", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2", "pef")
    private val RAW_EXTENSIONS = RAW_KEYWORDS
}
