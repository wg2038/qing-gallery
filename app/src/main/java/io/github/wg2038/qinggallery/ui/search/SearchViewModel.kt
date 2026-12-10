package io.github.wg2038.qinggallery.ui.search

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationCluster
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.SearchMediaMatcher
import io.github.wg2038.qinggallery.domain.usecase.SearchQueryParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
    /** Application-level locale so quick date chips follow the in-app language, not the OS default. */
    private val appLocaleProvider: () -> Locale = { Locale.getDefault() },
    /** Localized quick-search keywords supplied from string resources by the UI layer. */
    private val quickSuggestionsProvider: () -> List<String> = { emptyList() },
) : MviViewModel<SearchUiState, SearchIntent, SearchEffect>(
    initialState = SearchUiState(),
) {

    private val rawQueryFlow = MutableStateFlow("")

    init {
        observeDiscoveryMetadata()
        observeLiveSearchResults()
    }

    private fun observeDiscoveryMetadata() {
        viewModelScope.launch {
            // The discovery bundle scans the whole library and re-emits a brand new chip set. Giving
            // the route's enter transition the first frames keeps that scan and the resulting
            // recomposition from landing mid-animation.
            delay(DISCOVERY_SETTLE_DELAY_MS)
            combine(
                mediaRepository.observeActiveMedia(),
                preferencesRepository.hiddenBucketIds,
            ) { activeItems, hiddenBucketIds ->
                val visibleActive = activeItems.filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                // Group by canonical city key (see LocationClusterUseCase): labels that differ only
                // in province suffix or Chinese script ("东莞市 · 广东省" vs "东莞市") merge into one
                // card. Coordinate-only groups keep the old exclusion — search cards are label-driven.
                val locations = LocationClusterUseCase.buildCityPlaces(
                    items = visibleActive,
                    coordinateFallbackTitle = "",
                )
                    .filter { it.id.startsWith("city:") }
                    .map { group ->
                        LocationCluster(
                            label = group.cityName,
                            count = group.items.size,
                            coverUri = group.coverItem.contentUri,
                        )
                    }
                val categories = listOf(
                    QuickCollectionType.SCREENSHOTS,
                    QuickCollectionType.VIDEOS,
                    QuickCollectionType.GIFS,
                    QuickCollectionType.FAVORITES,
                ).map { type ->
                    val matched = aggregationUseCase.filterForQuickCollection(visibleActive, type)
                    QuickCollectionSummary(
                        type = type,
                        count = matched.size,
                        coverUri = matched.firstOrNull()?.contentUri,
                    )
                }
                val dateChips = buildQuickDateChips(visibleActive)
                val albums = aggregationUseCase.aggregate(
                    allItems = visibleActive,
                    pinnedBucketIds = emptySet(),
                    hiddenBucketIds = hiddenBucketIds,
                ).visibleAlbums
                    .sortedByDescending { it.itemCount }
                    .take(10)
                DiscoveryMetadataBundle(
                    locations = locations,
                    categorySummaries = categories,
                    quickDateChips = dateChips,
                    folderChips = albums,
                    locationNames = locations.map { it.label },
                    albumNames = albums.map { it.bucketName },
                )
            }
                .flowOn(dispatchers.default)
                .collect { bundle ->
                    setState {
                        copy(
                            locations = bundle.locations,
                            categorySummaries = bundle.categorySummaries,
                            quickDateChips = bundle.quickDateChips,
                            folderChips = bundle.folderChips,
                            suggestions = computeSuggestions(
                                query = query,
                                locationNames = bundle.locationNames,
                                albumNames = bundle.albumNames,
                                dateChips = bundle.quickDateChips,
                            ),
                        )
                    }
                }
        }
    }

    private companion object {
        /** Roughly the length of the secondary-route enter transition. */
        const val DISCOVERY_SETTLE_DELAY_MS = 180L
    }

    private data class DiscoveryMetadataBundle(
        val locations: List<LocationCluster>,
        val categorySummaries: List<QuickCollectionSummary>,
        val quickDateChips: List<String>,
        val folderChips: List<AlbumBucket>,
        val locationNames: List<String>,
        val albumNames: List<String>,
    )

    private fun observeLiveSearchResults() {
        viewModelScope.launch {
            val debouncedQuery = rawQueryFlow.debounce(120L)
            debouncedQuery.flatMapLatest { q ->
                val parsed = SearchQueryParser.parse(q)
                if (parsed.isEmpty) {
                    flowOf(emptyList())
                } else if (parsed.textTerms.isNotEmpty()) {
                    val term = parsed.textTerms.joinToString(" ")
                    combine(
                        mediaRepository.searchFtsText(term),
                        preferencesRepository.hiddenBucketIds,
                    ) { ftsResults, hiddenBucketIds ->
                        val visibleCandidates = ftsResults.filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                        SearchMediaMatcher.filter(visibleCandidates, parsed)
                            .sortedByDescending { it.effectiveDateMillis }
                    }
                } else {
                    combine(
                        mediaRepository.observeActiveMedia(),
                        preferencesRepository.hiddenBucketIds,
                    ) { activeItems, hiddenBucketIds ->
                        val visibleItems = activeItems.filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                        SearchMediaMatcher.filter(visibleItems, parsed)
                    }
                }
            }
                .flowOn(dispatchers.default)
                .collect { matched ->
                    setState { copy(results = matched) }
                }
        }
    }

    override fun onIntent(intent: SearchIntent) {
        when (intent) {
            is SearchIntent.QueryChanged -> updateQuery(intent.query)
            is SearchIntent.QuerySubmitted -> {
                updateQuery(intent.query)
                setState { copy(isSearchActive = false) }
            }

            is SearchIntent.ActiveChanged -> setState { copy(isSearchActive = intent.active) }
            SearchIntent.ClearQuery -> updateQuery("")
            is SearchIntent.ApplyPresetQuery -> {
                updateQuery(intent.query)
                setState { copy(isSearchActive = false) }
            }
        }
    }

    private fun updateQuery(newQuery: String) {
        rawQueryFlow.value = newQuery
        setState {
            copy(
                query = newQuery,
                suggestions = computeSuggestions(
                    query = newQuery,
                    locationNames = locations.map { it.label },
                    albumNames = folderChips.map { it.bucketName },
                    dateChips = quickDateChips,
                ),
            )
        }
    }

    private fun buildQuickDateChips(items: List<MediaItem>): List<String> {
        val zone = ZoneId.systemDefault()
        val locale = appLocaleProvider()
        val isChinese = locale.language.startsWith("zh", ignoreCase = true)
        val formatter = DateTimeFormatter.ofPattern(
            if (isChinese) "yyyy年M月" else "yyyy-MM",
            locale,
        )
        return items
            .asSequence()
            .map { YearMonth.from(Instant.ofEpochMilli(it.effectiveDateMillis).atZone(zone)) }
            .distinct()
            .sortedDescending()
            .take(6)
            .map { it.format(formatter) }
            .toList()
    }

    private fun computeSuggestions(
        query: String,
        locationNames: List<String>,
        albumNames: List<String>,
        dateChips: List<String>,
    ): List<String> {
        val trimmed = query.trim()
        val pool = (locationNames + albumNames + dateChips + quickSuggestionsProvider()).distinct()
        if (trimmed.isEmpty()) return pool.take(8)
        return pool.filter { it.contains(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true) }
            .take(8)
    }
}
