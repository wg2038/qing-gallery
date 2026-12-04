package io.github.wg2038.qinggallery.ui.search

import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import io.github.wg2038.qinggallery.domain.usecase.SearchMediaMatcher
import io.github.wg2038.qinggallery.domain.usecase.SearchQueryParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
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
    private val dispatchers: DispatcherProvider,
    private val aggregationUseCase: AlbumAggregationUseCase = AlbumAggregationUseCase(),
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
            mediaRepository.observeAllIndexedMedia()
                .flowOn(dispatchers.default)
                .collect { allItems ->
                    val active = allItems.filter { !it.isTrashed }
                    val locations = SearchMediaMatcher.extractLocationClusters(active)
                    val categories = listOf(
                        QuickCollectionType.SCREENSHOTS,
                        QuickCollectionType.DOCUMENTS,
                        QuickCollectionType.VIDEOS,
                        QuickCollectionType.GIFS,
                        QuickCollectionType.FAVORITES,
                    ).map { type ->
                        val matched = aggregationUseCase.filterForQuickCollection(active, type)
                        QuickCollectionSummary(
                            type = type,
                            count = matched.size,
                            coverUri = matched.firstOrNull()?.contentUri,
                        )
                    }
                    val dateChips = buildQuickDateChips(active)
                    val albums = aggregationUseCase.aggregate(
                        allItems = active,
                        sortOrder = AlbumSortOrder.COUNT_DESC,
                        pinnedBucketIds = emptySet(),
                        hiddenBucketIds = emptySet(),
                    ).visibleAlbums.take(10)

                    setState {
                        copy(
                            locations = locations,
                            categorySummaries = categories,
                            quickDateChips = dateChips,
                            folderChips = albums,
                            suggestions = computeSuggestions(query, locations.map { it.label }, albums.map { it.bucketName }, dateChips),
                        )
                    }
                }
        }
    }

    private fun observeLiveSearchResults() {
        viewModelScope.launch {
            val debouncedQuery = rawQueryFlow.debounce(120L)
            debouncedQuery.flatMapLatest { q ->
                val parsed = SearchQueryParser.parse(q)
                if (parsed.isEmpty) {
                    flowOf(emptyList())
                } else if (parsed.textTerms.isNotEmpty()) {
                    mediaRepository.searchFtsText(parsed.textTerms.joinToString(" "))
                        .combine(flowOf(parsed)) { candidates, queryModel ->
                            SearchMediaMatcher.filter(candidates, queryModel)
                        }
                } else {
                    mediaRepository.observeAllIndexedMedia()
                        .combine(flowOf(parsed)) { allItems, queryModel ->
                            SearchMediaMatcher.filter(allItems, queryModel)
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
        val locale = Locale.getDefault()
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
        val pool = (locationNames + albumNames + dateChips + listOf("mp4", "gif", "png", "截图", "视频", "收藏"))
            .distinct()
        if (trimmed.isEmpty()) return pool.take(8)
        return pool.filter { it.contains(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true) }
            .take(8)
    }
}
