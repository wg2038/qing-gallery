package io.github.wg2038.qinggallery.domain.model

import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Minimal 64-bin RGB/luma histogram extracted from the 64x64 probe bitmap.
 * Lists stay [Float] based (never `FloatArray`) so equality and Compose
 * skipping stability behave like a plain immutable value.
 */
@Immutable
data class ImageHistogram(
    val luma: List<Float>,
    val red: List<Float>,
    val green: List<Float>,
    val blue: List<Float>,
)

@Immutable
enum class AiMediaKind {
    GENERATED,
    EDITED,
}

/**
 * Which metadata channel proved the provenance entry, so the UI can explain itself.
 */
@Immutable
enum class ProvenanceSignal {
    /** C2PA / Content Credentials manifest. */
    CONTENT_CREDENTIALS,

    /** XMP or IPTC metadata (DigitalSourceType, CreatorTool, history). */
    XMP,

    /** Tool-specific parameters embedded by the generator itself (PNG/COM chunks). */
    GENERATION_PARAMETERS,
}

/**
 * How far a C2PA claim has been checked. Mirrors the vocabulary used by validators:
 * a manifest can be present, signed, or signed by an issuer on the C2PA trust list.
 */
@Immutable
enum class ProvenanceTrust {
    /** Manifest found, signature not verified (or no readable certificate). */
    UNVERIFIED,

    /** Claim and certificate are present, but the signature does not match the claim. */
    INVALID,

    /** Claim signature is valid, but the certificate is not chained to a trusted anchor. */
    SIGNED,

    /** Claim signature is valid and the certificate chains into the C2PA trust list. */
    TRUSTED,
}

@Immutable
data class MediaProvenance(
    val sourceAppName: String? = null,
    val aiKind: AiMediaKind? = null,
    val hasContentCredentials: Boolean = false,
    val generatorName: String? = null,
    val signal: ProvenanceSignal? = null,
    /** Legal entity read from the signing certificate (`O=`, falling back to `CN=`). */
    val signerName: String? = null,
    val trust: ProvenanceTrust = ProvenanceTrust.UNVERIFIED,
)

/**
 * Rich local metadata extracted from MediaStore + AndroidX ExifInterface + local Geocoder.
 */
@Immutable
data class ExifMetadata(
    val mediaId: Long,
    val displayName: String,
    val mimeType: String,
    val dateTimeFormatted: String,
    val resolutionText: String,
    val aspectRatioText: String? = null,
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
    val isVideo: Boolean = false,
    val software: String? = null,
    val exposureBiasFormatted: String? = null,
    val flashFired: Boolean? = null,
    val whiteBalanceManual: Boolean? = null,
    val altitudeFormatted: String? = null,
    val ultraHdrGainFormatted: String? = null,
    val histogram: ImageHistogram? = null,
    val durationFormatted: String? = null,
    val videoCodecLabel: String? = null,
    val videoFrameRateFormatted: String? = null,
    val videoBitrateFormatted: String? = null,
    val videoHdrLabel: String? = null,
    val audioSpecFormatted: String? = null,
    val provenance: MediaProvenance? = null,
    val lensName: String? = null,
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

    fun formatAspectRatio(width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        val ratio = width.toDouble() / height.toDouble()

        var bestLabel: String? = null
        var bestError = Double.MAX_VALUE
        for ((target, label) in STANDARD_ASPECT_RATIOS) {
            val relativeError = abs(ratio - target) / target
            if (relativeError <= ASPECT_RATIO_TOLERANCE && relativeError < bestError) {
                bestError = relativeError
                bestLabel = label
            }
        }
        if (bestLabel != null) return bestLabel

        val divisor = gcd(width, height)
        val rw = width / divisor
        val rh = height / divisor
        if (maxOf(rw, rh) <= 20) {
            return "$rw:$rh"
        }

        val base = if (ratio in 0.25..4.0) 9.0 else 1.0
        return if (width >= height) {
            val scaled = formatRatioComponent((width.toDouble() / height.toDouble()) * base)
            val baseStr = formatRatioComponent(base)
            "$scaled:$baseStr"
        } else {
            val scaled = formatRatioComponent((height.toDouble() / width.toDouble()) * base)
            val baseStr = formatRatioComponent(base)
            "$baseStr:$scaled"
        }
    }

    private fun formatRatioComponent(value: Double): String {
        val rounded = (value * 10.0).roundToInt() / 10.0
        return if (rounded % 1.0 == 0.0) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }

    private tailrec fun gcd(a: Int, b: Int): Int {
        return if (b == 0) a else gcd(b, a % b)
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
     * Builds a readable lens description from EXIF lens tags, falling back to the
     * `LensSpecification` range (`24-70mm f/2.8`) when the model string is absent.
     */
    fun formatLensName(
        lensMake: String?,
        lensModel: String?,
        lensSpecification: String? = null,
    ): String? {
        val cleanMake = lensMake
            ?.trim()
            ?.replace(LOOSE_CORPORATE_SUFFIX, "")
            ?.trim()
            .orEmpty()
        val cleanModel = lensModel?.trim().orEmpty()
        val modelText = when {
            cleanModel.isNotEmpty() && cleanMake.isNotEmpty() &&
                !cleanModel.startsWith(cleanMake, ignoreCase = true) -> "$cleanMake $cleanModel"
            cleanModel.isNotEmpty() -> cleanModel
            else -> null
        }
        return modelText?.takeIf { it.isNotBlank() }
            ?: formatLensSpecification(lensSpecification)
    }

    /**
     * Detects lens tags that merely repeat the camera name (common in modified GCam ports
     * and cameras without a recognizable lens) after stripping vendor name, case, and
     * punctuation differences.
     */
    fun isRedundantLensName(
        lensName: String?,
        cameraName: String?,
        make: String? = null,
    ): Boolean {
        if (lensName.isNullOrBlank() || cameraName.isNullOrBlank()) return false
        val cleanMake = make?.trim().orEmpty()
        fun normalize(value: String): String {
            val withoutMake = if (cleanMake.isNotEmpty()) {
                value.replace(Regex(Regex.escape(cleanMake), RegexOption.IGNORE_CASE), "")
            } else {
                value
            }
            return withoutMake.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        }
        val normalizedLens = normalize(lensName)
        return normalizedLens.isNotEmpty() && normalizedLens == normalize(cameraName)
    }

    fun formatLensSpecification(raw: String?): String? {
        val tokens = raw
            ?.trim()
            ?.split(Regex("""[\s,;]+"""))
            ?.filter { it.isNotBlank() }
            .orEmpty()
        if (tokens.size != 4) return null
        val values = tokens.map { token ->
            val parts = token.split('/')
            when (parts.size) {
                1 -> parts[0].toDoubleOrNull()
                2 -> {
                    val numerator = parts[0].toDoubleOrNull()
                    val denominator = parts[1].toDoubleOrNull()
                    if (numerator != null && denominator != null && denominator != 0.0) {
                        numerator / denominator
                    } else {
                        null
                    }
                }
                else -> null
            }
        }
        if (values.any { it == null || !it.isFinite() || it <= 0.0 }) return null
        val minFocal = values[0]!!
        val maxFocal = values[1]!!
        val minAperture = values[2]!!
        val maxAperture = values[3]!!
        val focal = if (abs(minFocal - maxFocal) < 0.05) {
            "${formatLensNumber(minFocal)}mm"
        } else {
            "${formatLensNumber(minFocal)}-${formatLensNumber(maxFocal)}mm"
        }
        val aperture = if (abs(minAperture - maxAperture) < 0.05) {
            "f/${formatLensNumber(minAperture)}"
        } else {
            "f/${formatLensNumber(minAperture)}-${formatLensNumber(maxAperture)}"
        }
        return "$focal $aperture"
    }

    fun extractLensFromXmp(xmp: String?): String? {
        if (xmp.isNullOrBlank()) return null
        val tags = listOf("aux:Lens", "exifEX:LensModel", "tiff:LensModel", "aux:LensModel")
        for (tag in tags) {
            val escaped = Regex.escape(tag)
            val attribute = Regex("""(?i)$escaped\s*=\s*["']([^"']+)["']""")
                .find(xmp)?.groupValues?.getOrNull(1)?.trim()
            if (!attribute.isNullOrBlank()) return attribute
            val element = Regex("""(?is)<$escaped>\s*([^<]+?)\s*</""")
                .find(xmp)?.groupValues?.getOrNull(1)?.trim()
            if (!element.isNullOrBlank()) return element
        }
        return null
    }

    private fun formatLensNumber(value: Double): String {
        val rounded = (value * 10.0).roundToInt() / 10.0
        return if (abs(rounded - rounded.roundToInt()) < 0.05) {
            rounded.roundToInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }

    private val LOOSE_CORPORATE_SUFFIX =
        Regex("""(?i)\s+(corporation|corp\.?|co\.,?\s*ltd\.?|inc\.?|ag)$""")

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

    fun formatExposureBias(ev: Double?): String? {
        if (ev == null || !ev.isFinite() || abs(ev) < 0.05) return null
        return String.format(Locale.US, "%+.1f EV", ev)
    }

    fun formatAltitude(meters: Double?): String? {
        if (meters == null || !meters.isFinite() || meters !in -500.0..15000.0) return null
        return "${meters.roundToInt()} m"
    }

    fun formatUltraHdrGainStops(maxLinearRatio: Float?): String? {
        if (maxLinearRatio == null || !maxLinearRatio.isFinite() || maxLinearRatio <= 1.05f) return null
        val stops = ln(maxLinearRatio.toDouble()) / ln(2.0)
        return String.format(Locale.US, "+%.1f EV", stops)
    }

    fun formatDuration(durationMs: Long): String? {
        if (durationMs <= 0L) return null
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatFrameRate(fps: Double?): String? {
        if (fps == null || !fps.isFinite() || fps <= 0.0) return null
        val rounded = fps.roundToInt()
        return if (abs(fps - rounded) < 0.05) {
            "$rounded fps"
        } else {
            String.format(Locale.US, "%.2f fps", fps)
        }
    }

    fun formatBitrate(bps: Long?): String? {
        if (bps == null || bps <= 0L) return null
        return if (bps < 1_000_000L) {
            "${(bps / 1000.0).roundToInt()} kbps"
        } else {
            String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
        }
    }

    fun formatVideoCodec(mime: String?): String? {
        val clean = mime?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            clean.contains("hevc") || clean.contains("h265") -> "HEVC"
            clean.contains("avc") || clean.contains("h264") -> "H.264"
            clean.contains("av01") || clean.contains("av1") -> "AV1"
            clean.contains("vp9") -> "VP9"
            clean.contains("vp8") -> "VP8"
            clean.contains("mp4v") -> "MPEG-4"
            else -> null
        }
    }

    fun formatAudioSpec(mime: String?, channelCount: Int?, sampleRateHz: Int?): String? {
        val parts = mutableListOf<String>()
        val cleanMime = mime?.trim()?.lowercase(Locale.US)
        val codecLabel = when {
            cleanMime.isNullOrEmpty() -> null
            cleanMime.contains("mp4a") -> "AAC"
            cleanMime.contains("eac3") || cleanMime.contains("ec-3") -> "E-AC-3"
            cleanMime.contains("ac3") || cleanMime.contains("ac-3") -> "AC-3"
            cleanMime.contains("opus") -> "Opus"
            cleanMime.contains("vorbis") -> "Vorbis"
            cleanMime.contains("flac") -> "FLAC"
            cleanMime.contains("mp3") || cleanMime.contains("mpeg") -> "MP3"
            else -> null
        }
        codecLabel?.let { parts.add(it) }
        when {
            channelCount == null || channelCount <= 0 -> Unit
            channelCount == 1 -> parts.add("Mono")
            channelCount == 2 -> parts.add("Stereo")
            else -> parts.add("${channelCount}ch")
        }
        if (sampleRateHz != null && sampleRateHz > 0) {
            val khz = sampleRateHz / 1000.0
            val khzText = if (sampleRateHz % 1000 == 0) {
                (sampleRateHz / 1000).toString()
            } else {
                String.format(Locale.US, "%.1f", khz).removeSuffix(".0")
            }
            parts.add("$khzText kHz")
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun parseIso6709Location(raw: String?): Triple<Double, Double, Double?>? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = ISO6709_REGEX.matchEntire(trimmed) ?: return null
        val lat = match.groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
        val lon = match.groupValues.getOrNull(2)?.toDoubleOrNull() ?: return null
        val altitude = match.groupValues.getOrNull(3)?.toDoubleOrNull()
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        if (abs(lat) < 1e-6 && abs(lon) < 1e-6) return null
        return Triple(lat, lon, altitude?.takeIf { it.isFinite() })
    }

    private val ISO6709_REGEX = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)(?:([+-]\d+(?:\.\d+)?))?/?""")

    private const val ASPECT_RATIO_TOLERANCE = 0.025

    private data class AspectRatioPreset(val ratio: Double, val label: String)

    private val STANDARD_ASPECT_RATIOS = listOf(
        AspectRatioPreset(1.0 / 1.0, "1:1"),
        AspectRatioPreset(4.0 / 3.0, "4:3"),
        AspectRatioPreset(3.0 / 4.0, "3:4"),
        AspectRatioPreset(3.0 / 2.0, "3:2"),
        AspectRatioPreset(2.0 / 3.0, "2:3"),
        AspectRatioPreset(16.0 / 9.0, "16:9"),
        AspectRatioPreset(9.0 / 16.0, "9:16"),
        AspectRatioPreset(21.0 / 9.0, "21:9"),
        AspectRatioPreset(9.0 / 21.0, "9:21"),
        AspectRatioPreset(5.0 / 4.0, "5:4"),
        AspectRatioPreset(4.0 / 5.0, "4:5"),
        AspectRatioPreset(16.0 / 10.0, "16:10"),
        AspectRatioPreset(10.0 / 16.0, "10:16"),
        AspectRatioPreset(19.5 / 9.0, "19.5:9"),
        AspectRatioPreset(9.0 / 19.5, "9:19.5"),
        AspectRatioPreset(20.0 / 9.0, "20:9"),
        AspectRatioPreset(9.0 / 20.0, "9:20"),
        AspectRatioPreset(19.0 / 9.0, "19:9"),
        AspectRatioPreset(9.0 / 19.0, "9:19"),
    )

    private val RAW_KEYWORDS = setOf("dng", "raw", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2", "pef")
    private val RAW_EXTENSIONS = RAW_KEYWORDS
}
