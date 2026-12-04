package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MemoryCategory
import io.github.wg2038.qinggallery.domain.model.MemoryCluster
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class MemoryStrings(
    val onThisDayTitle: String = "On this day",
    val yearsAgoSubtitle: (Int) -> String = { years -> "$years years ago" },
    val lastWeekendTitle: String = "Last weekend",
    val lastWeekendSubtitle: (Int) -> String = { count -> "$count moments" },
    val recentHighlightsTitle: String = "Recent highlights",
    val recentHighlightsSubtitle: (Int) -> String = { count -> "$count selected moments" },
    val flashbackTitle: String = "Flashback",
    val flashbackSubtitle: (Int, Int) -> String = { year, month -> "$year-$month" },
)

/**
 * Pure on-device memory cluster generator computing "On This Day", "Last Weekend",
 * "Recent Highlights", and "Flashback" stories without network or cloud services.
 */
class MemoriesClusterUseCase {

    fun computeMemories(
        items: List<MediaItem>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        strings: MemoryStrings = MemoryStrings(),
    ): List<MemoryCluster> {
        if (items.isEmpty()) return emptyList()

        val activeItems = items
            .filter { !it.isTrashed }
            .sortedByDescending { it.effectiveDateMillis }
        if (activeItems.isEmpty()) return emptyList()

        val itemDates = activeItems.associateWith { item ->
            Instant.ofEpochMilli(item.effectiveDateMillis).atZone(zoneId).toLocalDate()
        }

        val clusters = mutableListOf<MemoryCluster>()

        // 1. On this day (same month & day across previous years)
        val todayMd = MonthDay.from(today)
        val onThisDayItems = activeItems.filter { item ->
            val d = itemDates.getValue(item)
            d.year < today.year && MonthDay.from(d) == todayMd
        }
        if (onThisDayItems.isNotEmpty()) {
            val oldestYear = onThisDayItems.minOf { itemDates.getValue(it).year }
            val yearsSpan = (today.year - oldestYear).coerceAtLeast(1)
            clusters += MemoryCluster(
                id = "memory_on_this_day_${today.toEpochDay()}",
                category = MemoryCategory.ON_THIS_DAY,
                title = strings.onThisDayTitle,
                subtitle = strings.yearsAgoSubtitle(yearsSpan),
                coverUri = onThisDayItems.first().contentUri,
                items = onThisDayItems.take(15),
            )
        }

        // 2. Last weekend (previous Saturday & Sunday)
        val lastSunday = today.with(TemporalAdjusters.previous(DayOfWeek.SUNDAY))
        val lastSaturday = lastSunday.minusDays(1)
        val weekendItems = activeItems.filter { item ->
            val d = itemDates.getValue(item)
            d == lastSaturday || d == lastSunday
        }
        if (weekendItems.size >= 2) {
            clusters += MemoryCluster(
                id = "memory_last_weekend_${lastSaturday.toEpochDay()}",
                category = MemoryCategory.LAST_WEEKEND,
                title = strings.lastWeekendTitle,
                subtitle = strings.lastWeekendSubtitle(weekendItems.size),
                coverUri = weekendItems.first().contentUri,
                items = weekendItems.take(15),
            )
        }

        // 3. Recent highlights (last 14 days, prioritizing favorites)
        val cutoffRecent = today.minusDays(14)
        val recentItems = activeItems
            .filter { !itemDates.getValue(it).isBefore(cutoffRecent) }
            .sortedWith(
                compareByDescending<MediaItem> { it.isFavorite }
                    .thenByDescending { it.effectiveDateMillis },
            )
        if (recentItems.size >= 3) {
            val selectedRecent = recentItems.take(12)
            clusters += MemoryCluster(
                id = "memory_recent_${today.toEpochDay()}",
                category = MemoryCategory.RECENT_HIGHLIGHTS,
                title = strings.recentHighlightsTitle,
                subtitle = strings.recentHighlightsSubtitle(selectedRecent.size),
                coverUri = selectedRecent.first().contentUri,
                items = selectedRecent,
            )
        }

        // 4. Flashback (densest older month > 45 days ago)
        val cutoffOlder = today.minusDays(45)
        val olderByMonth = activeItems
            .filter { itemDates.getValue(it).isBefore(cutoffOlder) }
            .groupBy { item ->
                val d = itemDates.getValue(item)
                d.year to d.monthValue
            }
            .maxByOrNull { (_, monthItems) -> monthItems.size }

        if (olderByMonth != null && olderByMonth.value.size >= 3) {
            val (year, month) = olderByMonth.key
            val flashbackItems = olderByMonth.value.take(12)
            clusters += MemoryCluster(
                id = "memory_flashback_${year}_$month",
                category = MemoryCategory.FLASHBACK,
                title = strings.flashbackTitle,
                subtitle = strings.flashbackSubtitle(year, month),
                coverUri = flashbackItems.first().contentUri,
                items = flashbackItems,
            )
        }

        return clusters
    }
}
