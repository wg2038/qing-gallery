package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.random.Random

enum class MemoryStoryKind {
    ON_THIS_DAY,
    THIS_WEEK_YEARS_AGO,
    LAST_YEAR_THIS_MONTH,
    RECENT_HIGHLIGHT,
    TRIP,
    EVENT_BURST,
    SESSION_BURST,
    FAVORITES,
}

data class MemoryStory(
    val id: String,
    val kind: MemoryStoryKind,
    val cover: MediaItem,
    val items: List<MediaItem>,
    val cityName: String? = null,
    val startMillis: Long = 0L,
    val endMillis: Long = 0L,
    val years: List<Int> = emptyList(),
    val dayCount: Int = 0,
) {
    val count: Int get() = items.size
}

data class YearCapsule(
    val year: Int,
    val count: Int,
    val cover: MediaItem,
    val startMillis: Long,
    val endMillis: Long,
    val items: List<MediaItem>,
)

data class MomentsCuration(
    val stories: List<MemoryStory>,
    val yearCapsules: List<YearCapsule>,
    val candidatePool: List<MediaItem>,
)

/**
 * Pure offline curation pipeline for the Moments page. No Android, Room or network dependencies:
 * every memory story, year capsule and rediscovery deck is derived from the existing media fields.
 */
class MomentsCurationUseCase {

    fun curate(
        visibleItems: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        coordinateFallbackTitle: String,
    ): MomentsCuration {
        val visible = visibleItems
            .filter { !it.isTrashed }
            .sortedWith(newestFirst)
        val candidates = filterMemoryCandidates(visible)
        val stories = buildMemoryStories(
            candidates = candidates,
            today = today,
            zone = zone,
            coordinateFallbackTitle = coordinateFallbackTitle,
        ).take(MAX_STORIES)
        // Time capsules share the same hard filter so screenshots, downloads, low-resolution
        // images and files without explicit camera EXIF never leak into the Moments page.
        val yearCapsules = buildYearCapsules(candidates, zone)
        return MomentsCuration(
            stories = stories,
            yearCapsules = yearCapsules,
            candidatePool = candidates,
        )
    }

    /**
     * Moments requires explicit camera EXIF regardless of folder or resolution: every active
     * image with camera metadata qualifies, including photos saved under Download or other
     * third-party folders. Non-images and files without explicit EXIF never enter.
     */
    fun filterMemoryCandidates(items: List<MediaItem>): List<MediaItem> {
        val active = items.filter { !it.isTrashed }.sortedWith(newestFirst)
        return active.filter { item ->
            item.mediaType == MediaType.IMAGE && item.hasCameraExif
        }
    }

    fun isNoiseItem(item: MediaItem): Boolean =
        AlbumAggregationUseCase.isScreenshot(item) ||
            AlbumAggregationUseCase.isDownload(item) ||
            item.isAnimatedOrGif

    fun isLowResolution(item: MediaItem): Boolean =
        item.width > 0 &&
            item.height > 0 &&
            minOf(item.width, item.height) < MIN_MEMORY_EDGE_PX

    fun buildMemoryStories(
        candidates: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        coordinateFallbackTitle: String = "",
    ): List<MemoryStory> {
        val pool = filterMemoryCandidates(candidates)
        if (pool.isEmpty()) return emptyList()

        val dated = pool.map { item -> item to localDate(item, zone) }
        val stories = ArrayList<MemoryStory>(MAX_STORIES)

        val primary = buildOnThisDayStory(dated, today, zone) ?: buildFallbackRecentStory(dated, today, zone)
        if (primary != null) stories += primary

        val trips = buildTripStories(pool, zone, coordinateFallbackTitle)
        stories += trips

        val tripItemIds = trips.flatMap { story -> story.items.asSequence().map { it.id } }.toHashSet()
        stories += buildBurstStories(
            pool = pool,
            today = today,
            zone = zone,
            homeKey = resolveHomeCityKey(pool),
            tripItemIds = tripItemIds,
        )

        val favorites = pool.filter { it.isFavorite }
        if (favorites.size >= MIN_FAVORITES_SPOTLIGHT) {
            val ordered = favorites.sortedWith(newestFirst)
            val rotatedIndex = Math.floorMod(today.toEpochDay(), ordered.size.toLong()).toInt()
            val rotatedCover = ordered[rotatedIndex]
            stories += createStory(
                id = "favorites_${rotatedCover.id}",
                kind = MemoryStoryKind.FAVORITES,
                items = ordered,
                zone = zone,
                overrideCover = rotatedCover,
            )
        }

        if (stories.size < MIN_STORIES_BEFORE_RECENT &&
            stories.none { it.kind == MemoryStoryKind.RECENT_HIGHLIGHT }
        ) {
            buildFallbackRecentStory(dated, today, zone)?.let { recent ->
                if (stories.none { it.id == recent.id }) stories += recent
            }
        }

        return assignDistinctCovers(
            stories.distinctBy { it.id }.take(MAX_STORIES),
        )
    }

    private fun buildOnThisDayStory(
        dated: List<Pair<MediaItem, LocalDate>>,
        today: LocalDate,
        zone: ZoneId,
    ): MemoryStory? {
        val exact = dated.filter { (_, date) ->
            date.year < today.year &&
                date.monthValue == today.monthValue &&
                date.dayOfMonth == today.dayOfMonth
        }.map { it.first }
        if (exact.isNotEmpty()) {
            return createStory(
                id = "on_this_day_${today.monthValue}_${today.dayOfMonth}",
                kind = MemoryStoryKind.ON_THIS_DAY,
                items = exact,
                zone = zone,
            )
        }

        val sameWeek = dated.filter { (_, date) ->
            val daysAgo = ChronoUnit.DAYS.between(date, today)
            if (daysAgo < 300L) return@filter false
            val approxYearsAgo = ((daysAgo + 182L) / 365L).coerceAtLeast(1L)
            val anchor = today.minusYears(approxYearsAgo)
            abs(ChronoUnit.DAYS.between(date, anchor)) <= 3L
        }.map { it.first }
        if (sameWeek.isNotEmpty()) {
            return createStory(
                id = "this_week_years_ago_${today.monthValue}_${today.dayOfMonth}",
                kind = MemoryStoryKind.THIS_WEEK_YEARS_AGO,
                items = sameWeek,
                zone = zone,
            )
        }

        val lastYearMonth = dated.filter { (_, date) ->
            date.year == today.year - 1 && date.monthValue == today.monthValue
        }.map { it.first }
        if (lastYearMonth.isNotEmpty()) {
            return createStory(
                id = "last_year_${today.year - 1}_${today.monthValue}",
                kind = MemoryStoryKind.LAST_YEAR_THIS_MONTH,
                items = lastYearMonth,
                zone = zone,
            )
        }
        return null
    }

    private fun buildFallbackRecentStory(
        dated: List<Pair<MediaItem, LocalDate>>,
        today: LocalDate,
        zone: ZoneId,
    ): MemoryStory? {
        val windowStart = today.minusDays(RECENT_WINDOW_DAYS)
        val recent = dated.filter { (_, date) ->
            !date.isBefore(windowStart) && !date.isAfter(today)
        }.map { it.first }
        val chosen = if (recent.isNotEmpty()) {
            recent.sortedWith(
                compareByDescending<MediaItem> { memoryPriorityScore(it) }
                    .thenByDescending { it.effectiveDateMillis }
                    .thenByDescending { it.id },
            ).take(RECENT_HIGHLIGHT_MAX_ITEMS)
        } else {
            dated.map { it.first }.sortedWith(newestFirst).take(RECENT_HIGHLIGHT_MAX_ITEMS)
        }
        if (chosen.isEmpty()) return null
        return createStory(
            id = "recent_${today.toEpochDay()}",
            kind = MemoryStoryKind.RECENT_HIGHLIGHT,
            items = chosen,
            zone = zone,
        )
    }

    private data class GeotaggedEntry(
        val item: MediaItem,
        val placeKey: String,
        val title: String,
    )

    private fun resolveHomeCityKey(pool: List<MediaItem>): String? {
        val counts = HashMap<String, Int>()
        for (item in pool) {
            val key = LocationClusterUseCase.resolvePlaceKey(item) ?: continue
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts.entries.maxWithOrNull(
            compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key },
        )?.key
    }

    private fun buildTripStories(
        pool: List<MediaItem>,
        zone: ZoneId,
        coordinateFallbackTitle: String,
    ): List<MemoryStory> {
        val entries = pool.mapNotNull { item ->
            val key = LocationClusterUseCase.resolvePlaceKey(item) ?: return@mapNotNull null
            GeotaggedEntry(
                item = item,
                placeKey = key,
                title = placeTitle(item, coordinateFallbackTitle),
            )
        }
        val homeKey = resolveHomeCityKey(pool) ?: return emptyList()
        val away = entries
            .filter { it.placeKey != homeKey }
            .sortedWith(compareBy<GeotaggedEntry> { it.item.effectiveDateMillis }.thenBy { it.item.id })
        if (away.size < MIN_TRIP_ITEMS) return emptyList()

        val clusters = ArrayList<List<GeotaggedEntry>>()
        var current = ArrayList<GeotaggedEntry>()
        for (entry in away) {
            if (current.isEmpty()) {
                current.add(entry)
                continue
            }
            val last = current.last()
            val gapMillis = entry.item.effectiveDateMillis - last.item.effectiveDateMillis
            if (gapMillis <= TRIP_MAX_GAP_MILLIS && entry.placeKey == last.placeKey) {
                current.add(entry)
            } else {
                clusters += current
                current = ArrayList<GeotaggedEntry>().apply { add(entry) }
            }
        }
        if (current.isNotEmpty()) clusters += current

        return clusters
            .filter { it.size >= MIN_TRIP_ITEMS }
            .mapNotNull { cluster ->
                val dominantKey = cluster.groupingBy { it.placeKey }.eachCount().entries
                    .maxWithOrNull(
                        compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key },
                    )?.key ?: return@mapNotNull null
                val cityName = cluster.firstOrNull { it.placeKey == dominantKey && it.title.isNotBlank() }
                    ?.title
                    ?: coordinateFallbackTitle.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val items = cluster.map { it.item }.sortedWith(newestFirst)
                val startMillis = items.minOf { it.effectiveDateMillis }
                val endMillis = items.maxOf { it.effectiveDateMillis }
                val startDate = localDate(startMillis, zone)
                val endDate = localDate(endMillis, zone)
                val dayCount = (ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1).coerceAtLeast(1)
                createStory(
                    id = "trip_${dominantKey}_${startMillis}",
                    kind = MemoryStoryKind.TRIP,
                    items = items,
                    zone = zone,
                    cityName = cityName,
                    dayCount = dayCount,
                )
            }
            .sortedWith(
                compareByDescending<MemoryStory> { it.endMillis }.thenByDescending { it.startMillis },
            )
            .take(MAX_TRIP_STORIES)
    }

    private fun buildBurstStories(
        pool: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId,
        homeKey: String?,
        tripItemIds: Set<Long>,
    ): List<MemoryStory> {
        val eventCandidates = buildEventBurstCandidates(pool, today, zone, homeKey, tripItemIds)
        val sessionCandidates = buildSessionBurstCandidates(pool, today, zone, tripItemIds)
        val merged = (eventCandidates + sessionCandidates).sortedWith(
            compareByDescending<BurstCandidate> { it.favoriteCount }
                .thenBy { it.recency }
                .thenByDescending { it.itemCount }
                .thenBy { it.kindOrder }
                .thenByDescending { it.story.startMillis },
        )
        val selected = ArrayList<MemoryStory>()
        val usedItemIds = HashSet<Long>()
        for (candidate in merged) {
            if (selected.size >= MAX_EVENT_STORIES) break
            if (candidate.story.items.any { it.id in usedItemIds }) continue
            selected += candidate.story
            candidate.story.items.forEach { usedItemIds += it.id }
        }
        return selected
    }

    private fun buildEventBurstCandidates(
        pool: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId,
        homeKey: String?,
        tripItemIds: Set<Long>,
    ): List<BurstCandidate> {
        val localItems = pool.filter { item ->
            if (item.id in tripItemIds) return@filter false
            val key = LocationClusterUseCase.resolvePlaceKey(item)
            key == null || key == homeKey
        }
        val todayEpoch = today.toEpochDay()
        return localItems
            .groupBy { item ->
                localDate(item, zone) to LocationClusterUseCase.resolvePlaceKey(item)
            }
            .mapNotNull { (groupKey, groupItems) ->
                val (date, placeKey) = groupKey
                val cameraItems = groupItems.filter { isCameraRealPhoto(it) }
                if (cameraItems.size < MIN_EVENT_BURST_ITEMS) return@mapNotNull null
                val dayItems = groupItems.sortedWith(newestFirst)
                val cityName = if (placeKey != null) {
                    resolveDominantCity(dayItems)
                        ?: dayItems.firstOrNull { !it.locationLabel.isNullOrBlank() }?.let {
                            placeTitle(it, "")
                        }
                } else {
                    null
                }
                BurstCandidate(
                    favoriteCount = cameraItems.count { it.isFavorite },
                    itemCount = dayItems.size,
                    kindOrder = 0,
                    story = createStory(
                        id = "burst_${date.toEpochDay()}_${placeKey?.hashCode() ?: 0}",
                        kind = MemoryStoryKind.EVENT_BURST,
                        items = dayItems,
                        zone = zone,
                        cityName = cityName,
                    ),
                    recency = (todayEpoch - date.toEpochDay()).coerceAtLeast(0L),
                )
            }
    }

    private fun buildSessionBurstCandidates(
        pool: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId,
        tripItemIds: Set<Long>,
    ): List<BurstCandidate> {
        val entries = pool
            .filter { it.id !in tripItemIds }
            .sortedWith(compareBy<MediaItem> { it.effectiveDateMillis }.thenBy { it.id })
        if (entries.isEmpty()) return emptyList()
        val clusters = ArrayList<List<MediaItem>>()
        var current = ArrayList<MediaItem>()
        for (item in entries) {
            if (current.isEmpty()) {
                current.add(item)
                continue
            }
            val last = current.last()
            val gapMillis = item.effectiveDateMillis - last.effectiveDateMillis
            val samePlace = LocationClusterUseCase.resolvePlaceKey(item) ==
                LocationClusterUseCase.resolvePlaceKey(last)
            if (gapMillis <= SESSION_MAX_GAP_MILLIS && samePlace) {
                current.add(item)
            } else {
                clusters += current
                current = ArrayList<MediaItem>().apply { add(item) }
            }
        }
        if (current.isNotEmpty()) clusters += current

        val todayEpoch = today.toEpochDay()
        return clusters.mapNotNull { cluster ->
            if (cluster.size < MIN_SESSION_BURST_ITEMS) return@mapNotNull null
            val items = cluster.sortedWith(newestFirst)
            val startMillis = items.minOf { it.effectiveDateMillis }
            val startDate = localDate(startMillis, zone)
            val placeKey = LocationClusterUseCase.resolvePlaceKey(items.first())
            val cityName = if (placeKey != null) resolveDominantCity(items) else null
            BurstCandidate(
                favoriteCount = items.count { it.isFavorite },
                itemCount = items.size,
                kindOrder = 1,
                story = createStory(
                    id = "session_${startMillis}_${placeKey?.hashCode() ?: 0}",
                    kind = MemoryStoryKind.SESSION_BURST,
                    items = items,
                    zone = zone,
                    cityName = cityName,
                ),
                recency = (todayEpoch - startDate.toEpochDay()).coerceAtLeast(0L),
            )
        }
    }

    private data class BurstCandidate(
        val favoriteCount: Int,
        val itemCount: Int,
        val kindOrder: Int,
        val story: MemoryStory,
        val recency: Long,
    )

    fun buildYearCapsules(
        candidates: List<MediaItem>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<YearCapsule> {
        val active = candidates.filter { !it.isTrashed }
        if (active.isEmpty()) return emptyList()
        return active
            .groupBy { item -> localDate(item, zone).year }
            .entries
            .sortedByDescending { it.key }
            .map { (year, items) ->
                val sorted = items.sortedWith(newestFirst)
                YearCapsule(
                    year = year,
                    count = sorted.size,
                    cover = chooseCover(sorted),
                    startMillis = sorted.minOf { it.effectiveDateMillis },
                    endMillis = sorted.maxOf { it.effectiveDateMillis },
                    items = sorted,
                )
            }
    }

    /**
     * Builds one complete deterministic rediscover round. Every consecutive [limit]-sized chunk is
     * date-diverse and the whole round visits each candidate exactly once before reshuffling.
     * [firstBatchExcludeIds] lets the next round avoid repeating the previous round's last batch.
     */
    fun buildRediscoverDeck(
        candidates: List<MediaItem>,
        seed: Long,
        limit: Int = 6,
        zone: ZoneId = ZoneId.systemDefault(),
        firstBatchExcludeIds: Set<Long> = emptySet(),
        alreadyFiltered: Boolean = false,
    ): List<MediaItem> {
        val pool = if (alreadyFiltered) candidates else filterMemoryCandidates(candidates)
        if (pool.isEmpty() || limit <= 0) return emptyList()
        val ordered = weightedOrder(pool, seed)
        val itemCount = ordered.size
        // Precompute LocalDate once per item to avoid repeated Instant -> ZonedDateTime conversions.
        val dates = Array(itemCount) { index -> localDate(ordered[index], zone) }
        val deck = ArrayList<MediaItem>(itemCount)
        val used = BooleanArray(itemCount)

        if (itemCount > limit && firstBatchExcludeIds.isNotEmpty()) {
            var eligibleCount = 0
            for (i in 0 until itemCount) {
                if (ordered[i].id !in firstBatchExcludeIds) {
                    eligibleCount++
                    if (eligibleCount >= limit) break
                }
            }
            if (eligibleCount >= limit) {
                val usedDates = HashSet<LocalDate>(limit * 2)
                for (i in 0 until itemCount) {
                    if (deck.size >= limit) break
                    val item = ordered[i]
                    if (item.id in firstBatchExcludeIds) continue
                    if (usedDates.add(dates[i])) {
                        deck += item
                        used[i] = true
                    }
                }
                if (deck.size < limit) {
                    for (i in 0 until itemCount) {
                        if (deck.size >= limit) break
                        if (used[i]) continue
                        val item = ordered[i]
                        if (item.id in firstBatchExcludeIds) continue
                        deck += item
                        used[i] = true
                    }
                }
            }
        }

        // Bucket remaining items by LocalDate in weightedOrder and drain round-robin in O(N).
        val bucketsByDate = LinkedHashMap<LocalDate, ArrayDeque<MediaItem>>()
        for (i in 0 until itemCount) {
            if (used[i]) continue
            bucketsByDate.getOrPut(dates[i]) { ArrayDeque() }.addLast(ordered[i])
        }
        val bucketQueue = ArrayDeque<ArrayDeque<MediaItem>>(bucketsByDate.size)
        for (bucket in bucketsByDate.values) {
            bucketQueue.addLast(bucket)
        }
        while (bucketQueue.isNotEmpty()) {
            val bucket = bucketQueue.removeFirst()
            deck += bucket.removeFirst()
            if (bucket.isNotEmpty()) {
                bucketQueue.addLast(bucket)
            }
        }
        return deck
    }

    /**
     * Picks up to [limit] photos from [items] while preferring at most one photo per calendar day.
     * Only when the pool contains fewer distinct dates than [limit] does it relax the cap to fill
     * the remaining slots.
     */
    fun pickDateDiverseBatch(
        items: List<MediaItem>,
        limit: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<MediaItem> {
        if (items.isEmpty() || limit <= 0) return emptyList()
        val selected = ArrayList<MediaItem>(limit)
        val selectedIds = HashSet<Long>()
        val usedDates = HashSet<LocalDate>()
        for (item in items) {
            if (selected.size >= limit) break
            if (usedDates.add(localDate(item, zone))) {
                selected += item
                selectedIds += item.id
            }
        }
        if (selected.size < limit) {
            for (item in items) {
                if (selected.size >= limit) break
                if (selectedIds.add(item.id)) {
                    selected += item
                }
            }
        }
        return selected
    }

    fun rediscoverSeedFor(today: LocalDate, shuffleNonce: Int, itemCount: Int): Long =
        today.toEpochDay() * 1_000_003L + shuffleNonce * 104_729L + itemCount

    /**
     * Efraimidis-Spirakis weighted random ordering: every item gets a deterministic exponential
     * key scaled by its curation weight, so favorites, camera shots and high-resolution photos win
     * more often while every non-noise item remains possible.
     */
    private fun weightedOrder(items: List<MediaItem>, seed: Long): List<MediaItem> {
        val random = Random(seed)
        return items
            .map { item ->
                val weight = memoryWeight(item)
                val u = random.nextDouble().coerceIn(1e-12, 1.0)
                item to (-ln(u) / weight)
            }
            .sortedWith(
                compareBy<Pair<MediaItem, Double>> { it.second }
                    .thenByDescending { it.first.effectiveDateMillis }
                    .thenBy { it.first.id },
            )
            .map { it.first }
    }

    private fun memoryWeight(item: MediaItem): Double {
        var weight = 1.0
        if (item.isFavorite) weight += 3.0
        if (isCameraRealPhoto(item)) weight += 1.5
        val pixels = item.width.toLong() * item.height.toLong()
        if (pixels > 0L) {
            weight += min(pixels / MEGAPIXEL_PIXELS, 24.0) * 0.25
        }
        return weight
    }

    fun memoryPriorityScore(item: MediaItem): Double {
        var score = 0.0
        if (item.isFavorite) score += 4_000.0
        if (isCameraRealPhoto(item)) score += 1_200.0
        val pixels = item.width.toLong() * item.height.toLong()
        if (pixels > 0L) {
            score += min(pixels / MEGAPIXEL_PIXELS, 24.0) * 80.0
        }
        if (item.mediaType == MediaType.IMAGE) score += 50.0
        return score
    }

    private fun isCameraRealPhoto(item: MediaItem): Boolean {
        if (item.mediaType != MediaType.IMAGE) return false
        val path = item.relativePath.lowercase()
        val bucket = item.bucketName.lowercase()
        return bucket == "camera" || path.contains("dcim/camera") || path.endsWith("camera/")
    }

    private fun chooseCover(items: List<MediaItem>): MediaItem =
        items.maxWithOrNull(
            compareBy<MediaItem> { memoryPriorityScore(it) }
                .thenBy { it.effectiveDateMillis }
                .thenBy { it.id },
        ) ?: items.first()

    private fun createStory(
        id: String,
        kind: MemoryStoryKind,
        items: List<MediaItem>,
        zone: ZoneId,
        cityName: String? = null,
        dayCount: Int = 0,
        overrideCover: MediaItem? = null,
    ): MemoryStory {
        val sorted = items.sortedWith(newestFirst)
        val years = sorted
            .map { localDate(it, zone).year }
            .distinct()
            .sorted()
        val startMillis = sorted.minOf { it.effectiveDateMillis }
        val endMillis = sorted.maxOf { it.effectiveDateMillis }
        return MemoryStory(
            id = id,
            kind = kind,
            cover = overrideCover ?: chooseCover(sorted),
            items = sorted,
            cityName = cityName,
            startMillis = startMillis,
            endMillis = endMillis,
            years = years,
            dayCount = dayCount,
        )
    }

    private fun assignDistinctCovers(stories: List<MemoryStory>): List<MemoryStory> {
        val used = HashSet<Long>()
        return stories.map { story ->
            if (used.add(story.cover.id)) {
                story
            } else {
                val alternate = story.items
                    .sortedWith(
                        compareByDescending<MediaItem> { memoryPriorityScore(it) }
                            .thenByDescending { it.effectiveDateMillis }
                            .thenByDescending { it.id },
                    )
                    .firstOrNull { it.id !in used }
                if (alternate != null) {
                    used.add(alternate.id)
                    story.copy(cover = alternate)
                } else {
                    story
                }
            }
        }
    }

    private fun resolveDominantCity(items: List<MediaItem>): String? =
        items.mapNotNull { LocationNormalizer.extractCityTitle(it.locationLabel) }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key })
            ?.key

    private fun placeTitle(item: MediaItem, coordinateFallbackTitle: String): String {
        val label = item.locationLabel
        val city = LocationNormalizer.extractCityTitle(label)
        if (!city.isNullOrBlank()) return city
        if (!label.isNullOrBlank()) return label.trim()
        return coordinateFallbackTitle
    }

    private fun localDate(item: MediaItem, zone: ZoneId): LocalDate =
        localDate(item.effectiveDateMillis, zone)

    private fun localDate(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private companion object {
        val newestFirst: Comparator<MediaItem> =
            compareByDescending<MediaItem> { it.effectiveDateMillis }.thenByDescending { it.id }

        const val MAX_STORIES = 6
        const val MAX_TRIP_STORIES = 2
        const val MAX_EVENT_STORIES = 2
        const val MIN_TRIP_ITEMS = 3
        const val MIN_EVENT_BURST_ITEMS = 12
        const val MIN_SESSION_BURST_ITEMS = 10
        const val SESSION_MAX_GAP_MILLIS = 30L * 60L * 1_000L
        const val MIN_STORIES_BEFORE_RECENT = 3
        const val MIN_FAVORITES_SPOTLIGHT = 4
        const val MIN_MEMORY_EDGE_PX = 512
        const val RECENT_WINDOW_DAYS = 30L
        const val RECENT_HIGHLIGHT_MAX_ITEMS = 24
        const val TRIP_MAX_GAP_MILLIS = 48L * 60L * 60L * 1_000L
        const val MEGAPIXEL_PIXELS = 1_000_000.0
    }
}
