package io.github.wg2038.qinggallery.data.exif

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Parses capture timestamps embedded in EXIF, XMP and container metadata. EXIF wall-clock
 * timestamps have no timezone unless an `OffsetTime*` tag is present, so they are interpreted in
 * the caller's local zone by default, matching how gallery apps present shooting time.
 */
internal object CapturedDateParser {

    private val EXIF_DATE_PATTERN =
        Regex("""^(\d{4}):(\d{2}):(\d{2})[ T](\d{2}):(\d{2}):(\d{2})(?:\.\d+)?$""")
    private val OFFSET_PATTERN = Regex("""^([+-])(\d{2}):?(\d{2})$""")
    private val MEDIA_DATE_COMPACT_PATTERN =
        Regex("""^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})(?:\.(\d+))?Z?$""")

    private val XMP_DATE_TAGS = listOf(
        "exif:DateTimeOriginal",
        "photoshop:DateCreated",
        "xmp:CreateDate",
    )
    private val XMP_ATTRIBUTE_PATTERNS = XMP_DATE_TAGS.map { tag ->
        Regex("""(?i)${Regex.escape(tag)}\s*=\s*["']([^"']+)["']""")
    }
    private val XMP_ELEMENT_PATTERNS = XMP_DATE_TAGS.map { tag ->
        Regex("""(?is)<${Regex.escape(tag)}>\s*([^<]+?)\s*</""")
    }

    fun parseExifDateTime(
        raw: String?,
        offsetText: String? = null,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val match = EXIF_DATE_PATTERN.matchEntire(clean) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        if (year <= 0) return null
        val dateTime = runCatching {
            LocalDateTime.of(
                year,
                match.groupValues[2].toInt(),
                match.groupValues[3].toInt(),
                match.groupValues[4].toInt(),
                match.groupValues[5].toInt(),
                match.groupValues[6].toInt(),
            )
        }.getOrNull() ?: return null
        val offset = parseOffset(offsetText)
        val millis = if (offset != null) {
            dateTime.toInstant(offset).toEpochMilli()
        } else {
            dateTime.atZone(defaultZone).toInstant().toEpochMilli()
        }
        return millis.takeIf { it > 0L }
    }

    fun parseXmpDateTime(
        raw: String?,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        runCatching { OffsetDateTime.parse(clean).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it.takeIf { millis -> millis > 0L } }
        runCatching { LocalDateTime.parse(clean).atZone(defaultZone).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it.takeIf { millis -> millis > 0L } }
        runCatching { LocalDate.parse(clean).atStartOfDay(defaultZone).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it.takeIf { millis -> millis > 0L } }
        return null
    }

    fun extractXmpDateMillis(
        xmp: String?,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (xmp.isNullOrBlank()) return null
        for (pattern in XMP_ATTRIBUTE_PATTERNS) {
            val raw = pattern.find(xmp)?.groupValues?.getOrNull(1) ?: continue
            parseXmpDateTime(raw, defaultZone)?.let { return it }
        }
        for (pattern in XMP_ELEMENT_PATTERNS) {
            val raw = pattern.find(xmp)?.groupValues?.getOrNull(1) ?: continue
            parseXmpDateTime(raw, defaultZone)?.let { return it }
        }
        return null
    }

    fun parseMediaDate(
        raw: String?,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        MEDIA_DATE_COMPACT_PATTERN.matchEntire(clean)?.let { match ->
            val dateTime = runCatching {
                LocalDateTime.of(
                    match.groupValues[1].toInt(),
                    match.groupValues[2].toInt(),
                    match.groupValues[3].toInt(),
                    match.groupValues[4].toInt(),
                    match.groupValues[5].toInt(),
                    match.groupValues[6].toInt(),
                )
            }.getOrNull()
            if (dateTime != null) {
                val zone = if (clean.endsWith("Z", ignoreCase = true)) ZoneOffset.UTC else defaultZone
                return dateTime.atZone(zone).toInstant().toEpochMilli().takeIf { it > 0L }
            }
        }
        return parseXmpDateTime(clean, defaultZone)
    }

    private fun parseOffset(raw: String?): ZoneOffset? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        if (clean.equals("Z", ignoreCase = true)) return ZoneOffset.UTC
        val match = OFFSET_PATTERN.matchEntire(clean) ?: return null
        val sign = if (match.groupValues[1] == "-") -1 else 1
        val hours = match.groupValues[2].toIntOrNull() ?: return null
        val minutes = match.groupValues[3].toIntOrNull() ?: return null
        if (hours > 18 || minutes > 59) return null
        return runCatching {
            ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes)
        }.getOrNull()
    }
}
