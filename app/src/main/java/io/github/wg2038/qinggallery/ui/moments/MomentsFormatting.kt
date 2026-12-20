package io.github.wg2038.qinggallery.ui.moments

import android.content.res.Resources
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.MemoryStoryKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun memoryStoryTitle(
    resources: Resources,
    locale: Locale,
    story: MemoryStory,
): String = when (story.kind) {
    MemoryStoryKind.ON_THIS_DAY -> resources.getString(R.string.moments_on_this_day)
    MemoryStoryKind.THIS_WEEK_YEARS_AGO -> resources.getString(R.string.moments_this_week_years_ago)
    MemoryStoryKind.LAST_YEAR_THIS_MONTH -> resources.getString(R.string.moments_last_year_month)
    MemoryStoryKind.RECENT_HIGHLIGHT -> resources.getString(R.string.moments_recent)
    MemoryStoryKind.TRIP -> story.cityName?.takeIf { it.isNotBlank() }
        ?: resources.getString(R.string.moments_trip_fallback_title)
    MemoryStoryKind.EVENT_BURST -> resources.getString(
        R.string.moments_event_burst_title,
        formatShortDate(story.startMillis, locale, ZoneId.systemDefault()),
    )
    MemoryStoryKind.SESSION_BURST -> resources.getString(
        R.string.moments_session_burst_title,
        formatShortDate(story.startMillis, locale, ZoneId.systemDefault()),
    )
    MemoryStoryKind.FAVORITES -> resources.getString(R.string.moments_favorites_title)
}

internal fun memoryStorySubtitle(
    resources: Resources,
    locale: Locale,
    story: MemoryStory,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val yearsText = story.years.takeIf { it.size >= 2 }?.let { "${it.first()}–${it.last()}" }
    return when (story.kind) {
        MemoryStoryKind.ON_THIS_DAY,
        MemoryStoryKind.THIS_WEEK_YEARS_AGO,
        -> yearsText ?: yearsAgoLabel(resources, story, zone)
        MemoryStoryKind.LAST_YEAR_THIS_MONTH -> formatYearMonth(story.startMillis, locale, zone)
        MemoryStoryKind.RECENT_HIGHLIGHT -> formatDateRangeMaybe(story.startMillis, story.endMillis, locale, zone)
        MemoryStoryKind.TRIP -> formatYearMonth(story.startMillis, locale, zone)
        MemoryStoryKind.EVENT_BURST,
        MemoryStoryKind.SESSION_BURST,
        -> {
            val yearText = formatYear(story.startMillis, locale, zone)
            val place = story.cityName?.takeIf { it.isNotBlank() }
            if (place != null) {
                "$yearText · $place"
            } else {
                val countText = resources.getQuantityString(
                    R.plurals.album_items_count,
                    story.count,
                    story.count,
                )
                "$yearText · $countText"
            }
        }
        MemoryStoryKind.FAVORITES -> {
            val countText = resources.getQuantityString(
                R.plurals.moments_favorites_count,
                story.count,
                story.count,
            )
            yearsText?.let { "$it · $countText" } ?: countText
        }
    }
}

internal fun yearCapsuleTitle(resources: Resources, year: Int): String =
    resources.getString(R.string.moments_year_title, year)

private fun yearsAgoLabel(
    resources: Resources,
    story: MemoryStory,
    zone: ZoneId,
): String {
    val today = LocalDate.now(zone)
    val refMillis = story.endMillis.takeIf { it > 0L } ?: story.startMillis
    val diff = if (refMillis > 0L) {
        val storyDate = toLocalDate(refMillis, zone)
        val days = ChronoUnit.DAYS.between(storyDate, today)
        if (days >= 300L) {
            ((days + 182L) / 365L).toInt().coerceAtLeast(1)
        } else {
            val year = story.years.firstOrNull() ?: storyDate.year
            (today.year - year).coerceAtLeast(1)
        }
    } else {
        val year = story.years.firstOrNull() ?: today.year
        (today.year - year).coerceAtLeast(1)
    }
    return resources.getQuantityString(R.plurals.moments_years_ago, diff, diff)
}

private fun formatDateRangeMaybe(
    startMillis: Long,
    endMillis: Long,
    locale: Locale,
    zone: ZoneId,
): String {
    val startDate = toLocalDate(startMillis, zone)
    val endDate = toLocalDate(endMillis, zone)
    return if (startDate == endDate) {
        formatFullDate(startMillis, locale, zone)
    } else {
        "${formatShortDate(startMillis, locale, zone)} – ${formatShortDate(endMillis, locale, zone)}"
    }
}

private fun formatFullDate(
    millis: Long,
    locale: Locale,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val pattern = if (isChinese(locale)) "yyyy年M月d日" else "MMM d, yyyy"
    return DateTimeFormatter.ofPattern(pattern, locale)
        .format(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate())
}

private fun formatShortDate(
    millis: Long,
    locale: Locale,
    zone: ZoneId,
): String {
    val pattern = if (isChinese(locale)) "M月d日" else "MMM d"
    return DateTimeFormatter.ofPattern(pattern, locale)
        .format(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate())
}

private fun formatYear(
    millis: Long,
    locale: Locale,
    zone: ZoneId,
): String {
    val year = toLocalDate(millis, zone).year
    return if (isChinese(locale)) "${year}年" else year.toString()
}

private fun formatYearMonth(
    millis: Long,
    locale: Locale,
    zone: ZoneId,
): String {
    val pattern = if (isChinese(locale)) "yyyy年M月" else "MMM yyyy"
    return DateTimeFormatter.ofPattern(pattern, locale)
        .format(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate())
}

private fun toLocalDate(millis: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

private fun isChinese(locale: Locale): Boolean =
    locale.language.startsWith("zh", ignoreCase = true)
