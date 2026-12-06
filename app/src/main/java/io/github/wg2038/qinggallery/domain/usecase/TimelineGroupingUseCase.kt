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
 */
class DefaultTimelineDateFormatter(
    private val todayLabel: String,
    private val yesterdayLabel: String,
    private val locale: Locale = Locale.getDefault(),
) : TimelineDateFormatter {

    private val isChinese: Boolean
        get() = locale.language.startsWith("zh", ignoreCase = true)

    override fun formatDayHeader(date: LocalDate, today: LocalDate): String = when (date) {
        today -> todayLabel
        today.minusDays(1) -> yesterdayLabel
        else -> {
            val pattern = if (date.year == today.year) {
                if (isChinese) "M月d日 EEEE" else "EEE, MMM d"
            } else {
                if (isChinese) "yyyy年M月d日" else "MMM d, yyyy"
            }
            date.format(DateTimeFormatter.ofPattern(pattern, locale))
        }
    }

    override fun formatMonthHeader(yearMonth: YearMonth, today: LocalDate): String {
        val pattern = if (yearMonth.year == today.year) {
            if (isChinese) "M月" else "MMMM"
        } else {
            if (isChinese) "yyyy年M月" else "MMMM yyyy"
        }
        return yearMonth.format(DateTimeFormatter.ofPattern(pattern, locale))
    }

    override fun formatFastScrollBubble(date: LocalDate, today: LocalDate): String {
        val pattern = if (date.year == today.year) {
            if (isChinese) "M月d日" else "MMM d"
        } else {
            if (isChinese) "yyyy年M月" else "MMM yyyy"
        }
        return date.format(DateTimeFormatter.ofPattern(pattern, locale))
    }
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
        val stackItems: List<MediaItem> = emptyList(),
    ) : TimelineEntry {
        val stackCount: Int get() = stackItems.size.coerceAtLeast(1)
    }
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
        collapseStacks: Boolean = false,
        photoStackUseCase: PhotoStackUseCase = PhotoStackUseCase(),
    ): TimelineFeed {
        if (items.isEmpty()) return TimelineFeed()

        val sorted = items.sortedByDescending { it.effectiveDateMillis }
        val stacks = if (collapseStacks) {
            photoStackUseCase.groupStacks(sorted)
        } else {
            sorted.map { MediaStack(representative = it, items = listOf(it)) }
        }

        val entries = ArrayList<TimelineEntry>(stacks.size + 32)
        val sections = ArrayList<FastScrollSection>()

        val groupByMonth = densityMode == GridDensityMode.MONTHLY_5

        if (groupByMonth) {
            val grouped = stacks.groupBy { stack ->
                val date = Instant.ofEpochMilli(stack.representative.effectiveDateMillis)
                    .atZone(zoneId)
                    .toLocalDate()
                YearMonth.from(date)
            }
            for ((month, groupStacks) in grouped) {
                val groupKey = "month_${month.year}_${month.monthValue}"
                val title = formatter.formatMonthHeader(month, today)
                val firstDate = month.atDay(1)
                val headerIndex = entries.size
                val allIds = groupStacks.flatMap { stack -> stack.items.map { it.id } }
                entries += TimelineEntry.DateHeader(
                    stableKey = groupKey,
                    title = title,
                    itemIds = allIds,
                    itemCount = groupStacks.sumOf { it.size },
                    dateEpochDay = firstDate.toEpochDay(),
                )
                sections += FastScrollSection(
                    entryIndex = headerIndex,
                    label = title,
                    itemCountInSection = groupStacks.sumOf { it.size },
                )
                for (stack in groupStacks) {
                    entries += TimelineEntry.MediaTile(
                        stableKey = "media_${stack.representative.id}",
                        media = stack.representative,
                        groupKey = groupKey,
                        stackItems = if (stack.isStack) stack.items else emptyList(),
                    )
                }
            }
        } else {
            val grouped = stacks.groupBy { stack ->
                Instant.ofEpochMilli(stack.representative.effectiveDateMillis)
                    .atZone(zoneId)
                    .toLocalDate()
            }
            for ((date, groupStacks) in grouped) {
                val groupKey = "day_${date.toEpochDay()}"
                val headerIndex = entries.size
                val allIds = groupStacks.flatMap { stack -> stack.items.map { it.id } }
                entries += TimelineEntry.DateHeader(
                    stableKey = groupKey,
                    title = formatter.formatDayHeader(date, today),
                    itemIds = allIds,
                    itemCount = groupStacks.sumOf { it.size },
                    dateEpochDay = date.toEpochDay(),
                )
                sections += FastScrollSection(
                    entryIndex = headerIndex,
                    label = formatter.formatFastScrollBubble(date, today),
                    itemCountInSection = groupStacks.sumOf { it.size },
                )
                for (stack in groupStacks) {
                    entries += TimelineEntry.MediaTile(
                        stableKey = "media_${stack.representative.id}",
                        media = stack.representative,
                        groupKey = groupKey,
                        stackItems = if (stack.isStack) stack.items else emptyList(),
                    )
                }
            }
        }

        return TimelineFeed(
            entries = entries,
            sections = sections,
            totalMediaCount = sorted.size,
            isMonthlyGrouped = groupByMonth,
        )
    }
}
