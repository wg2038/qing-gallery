package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Locale-aware label formatter for timeline headers and fast-scroll date bubbles.
 */
interface TimelineDateFormatter {
    fun formatDayHeader(date: LocalDate, today: LocalDate): String
    fun formatMonthHeader(yearMonth: YearMonth, today: LocalDate): String
    fun formatFastScrollBubble(date: LocalDate, today: LocalDate): String
}

/**
 * Default formatter supporting Simplified Chinese and English cleanly without hardcoding UI strings inside Composables.
 * All [DateTimeFormatter] instances are built once per formatter instance so timeline grouping never
 * allocates a pattern formatter per media item.
 */
class DefaultTimelineDateFormatter(
    private val todayLabel: String,
    private val yesterdayLabel: String,
    locale: Locale = Locale.getDefault(),
) : TimelineDateFormatter {

    private val isChinese: Boolean = locale.language.startsWith("zh", ignoreCase = true)

    private val dayHeaderSameYear: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (isChinese) "M月d日 EEEE" else "EEE, MMM d", locale)
    private val dayHeaderOtherYear: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (isChinese) "yyyy年M月d日" else "MMM d, yyyy", locale)
    private val monthHeaderSameYear: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (isChinese) "M月" else "MMMM", locale)
    private val monthHeaderOtherYear: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (isChinese) "yyyy年M月" else "MMMM yyyy", locale)
    private val fastScrollSameYear: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (isChinese) "M月d日" else "MMM d", locale)
    private val fastScrollOtherYear: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (isChinese) "yyyy年M月" else "MMM yyyy", locale)

    override fun formatDayHeader(date: LocalDate, today: LocalDate): String = when (date) {
        today -> todayLabel
        today.minusDays(1) -> yesterdayLabel
        else -> formatDate(
            date = date,
            sameYearFormatter = dayHeaderSameYear,
            otherYearFormatter = dayHeaderOtherYear,
            today = today,
        )
    }

    override fun formatMonthHeader(yearMonth: YearMonth, today: LocalDate): String {
        val formatter = if (yearMonth.year == today.year) monthHeaderSameYear else monthHeaderOtherYear
        return yearMonth.atDay(1).format(formatter)
    }

    override fun formatFastScrollBubble(date: LocalDate, today: LocalDate): String = formatDate(
        date = date,
        sameYearFormatter = fastScrollSameYear,
        otherYearFormatter = fastScrollOtherYear,
        today = today,
    )

    private fun formatDate(
        date: LocalDate,
        sameYearFormatter: DateTimeFormatter,
        otherYearFormatter: DateTimeFormatter,
        today: LocalDate,
    ): String = date.format(
        if (date.year == today.year) sameYearFormatter else otherYearFormatter,
    )
}

sealed interface TimelineEntry {
    val stableKey: String

    data class DateHeader(
        override val stableKey: String,
        val title: String,
        val itemIds: List<Long>,
        val itemCount: Int,
        val dateEpochDay: Long,
    ) : TimelineEntry

    data class MediaTile(
        override val stableKey: String,
        val media: MediaItem,
        val groupKey: String,
    ) : TimelineEntry
}

data class FastScrollSection(
    val entryIndex: Int,
    val label: String,
    val itemCountInSection: Int,
)

data class TimelineFeed(
    val entries: List<TimelineEntry> = emptyList(),
    val sections: List<FastScrollSection> = emptyList(),
    val totalMediaCount: Int = 0,
    val isMonthlyGrouped: Boolean = false,
    /** `mediaId -> entry index` so scroll-anchor lookups stay O(1) on the main thread. */
    val entryIndexById: Map<Long, Int> = emptyMap(),
) {
    val isEmpty: Boolean get() = totalMediaCount == 0
}

/**
 * Pure Kotlin timeline grouping engine transforming sorted [MediaItem]s into
 * Day-grouped (3/4 col) or Month-grouped (5 col) sections plus fast-scroller anchors.
 */
class TimelineGroupingUseCase {

    fun buildTimeline(
        items: List<MediaItem>,
        densityMode: GridDensityMode,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        formatter: TimelineDateFormatter = DefaultTimelineDateFormatter(
            todayLabel = "Today",
            yesterdayLabel = "Yesterday",
        ),
    ): TimelineFeed {
        if (items.isEmpty()) return TimelineFeed()

        // Repository flows are already `effectiveDateMillis DESC`; only copy + sort when needed.
        val sorted = if (items.isSortedByEffectiveDateDescending()) {
            items
        } else {
            items.sortedByDescending { it.effectiveDateMillis }
        }
        val entries = ArrayList<TimelineEntry>(sorted.size + 32)
        val sections = ArrayList<FastScrollSection>()
        val entryIndexById = HashMap<Long, Int>(sorted.size)

        val groupByMonth = densityMode == GridDensityMode.MONTHLY_5

        var bucketStartMillis = Long.MAX_VALUE
        var bucketEndMillis = Long.MIN_VALUE
        var currentGroupKey = ""
        var currentHeaderTitle = ""
        var currentBubbleLabel = ""
        var currentEpochDay = 0L
        var currentHeaderIndex = -1
        var currentItemIds = ArrayList<Long>()

        fun flushCurrentSection() {
            if (currentHeaderIndex < 0) return
            entries[currentHeaderIndex] = TimelineEntry.DateHeader(
                stableKey = currentGroupKey,
                title = currentHeaderTitle,
                itemIds = currentItemIds,
                itemCount = currentItemIds.size,
                dateEpochDay = currentEpochDay,
            )
            sections += FastScrollSection(
                entryIndex = currentHeaderIndex,
                label = currentBubbleLabel,
                itemCountInSection = currentItemIds.size,
            )
        }

        // Items are already descending by effectiveDateMillis, so checking the active day/month
        // epoch window avoids allocating Instant/ZonedDateTime/LocalDate and a HashMap per item.
        for (item in sorted) {
            val ms = item.effectiveDateMillis
            if (ms < bucketStartMillis || ms >= bucketEndMillis) {
                flushCurrentSection()
                val date = Instant.ofEpochMilli(ms).atZone(zoneId).toLocalDate()
                if (groupByMonth) {
                    val month = YearMonth.from(date)
                    val firstDay = month.atDay(1)
                    bucketStartMillis = firstDay.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    bucketEndMillis = firstDay.plusMonths(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                    currentGroupKey = "month_${month.year}_${month.monthValue}"
                    currentHeaderTitle = formatter.formatMonthHeader(month, today)
                    currentBubbleLabel = currentHeaderTitle
                    currentEpochDay = firstDay.toEpochDay()
                } else {
                    bucketStartMillis = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    bucketEndMillis = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                    currentGroupKey = "day_${date.toEpochDay()}"
                    currentHeaderTitle = formatter.formatDayHeader(date, today)
                    currentBubbleLabel = formatter.formatFastScrollBubble(date, today)
                    currentEpochDay = date.toEpochDay()
                }
                currentItemIds = ArrayList()
                currentHeaderIndex = entries.size
                entries += TimelineEntry.DateHeader(
                    stableKey = currentGroupKey,
                    title = currentHeaderTitle,
                    itemIds = emptyList(),
                    itemCount = 0,
                    dateEpochDay = currentEpochDay,
                )
            }
            currentItemIds += item.id
            entryIndexById[item.id] = entries.size
            entries += TimelineEntry.MediaTile(
                stableKey = "media_${item.id}",
                media = item,
                groupKey = currentGroupKey,
            )
        }
        flushCurrentSection()

        return TimelineFeed(
            entries = entries,
            sections = sections,
            totalMediaCount = sorted.size,
            isMonthlyGrouped = groupByMonth,
            entryIndexById = entryIndexById,
        )
    }

    private fun List<MediaItem>.isSortedByEffectiveDateDescending(): Boolean {
        for (index in 1 until size) {
            if (this[index - 1].effectiveDateMillis < this[index].effectiveDateMillis) return false
        }
        return true
    }

    /**
     * Builds day-anchored fast-scroll sections for a flat, already date-descending grid
     * (for example a collection or album detail page without inline date headers).
     * Each section's [FastScrollSection.entryIndex] is the grid index of that day's first tile.
     */
    fun buildFastScrollSections(
        items: List<MediaItem>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        formatter: TimelineDateFormatter = DefaultTimelineDateFormatter(
            todayLabel = "Today",
            yesterdayLabel = "Yesterday",
        ),
    ): List<FastScrollSection> {
        if (items.size < 2) return emptyList()

        val sections = ArrayList<FastScrollSection>()
        var dayStartMillis = Long.MAX_VALUE
        var dayEndMillis = Long.MIN_VALUE
        var sectionDate: LocalDate? = null
        var sectionStartIndex = 0
        var sectionItemCount = 0

        items.forEachIndexed { index, item ->
            val ms = item.effectiveDateMillis
            if (ms < dayStartMillis || ms >= dayEndMillis) {
                val date = Instant.ofEpochMilli(ms).atZone(zoneId).toLocalDate()
                dayStartMillis = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                dayEndMillis = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                if (date != sectionDate) {
                    val previous = sectionDate
                    if (previous != null) {
                        sections += FastScrollSection(
                            entryIndex = sectionStartIndex,
                            label = formatter.formatFastScrollBubble(previous, today),
                            itemCountInSection = sectionItemCount,
                        )
                    }
                    sectionDate = date
                    sectionStartIndex = index
                    sectionItemCount = 0
                }
            }
            sectionItemCount++
        }

        sectionDate?.let { date ->
            sections += FastScrollSection(
                entryIndex = sectionStartIndex,
                label = formatter.formatFastScrollBubble(date, today),
                itemCountInSection = sectionItemCount,
            )
        }
        return sections
    }
}
