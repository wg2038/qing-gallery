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
import io.github.wg2038.qinggallery.domain.usecase.SearchMediaMatcher
import io.github.wg2038.qinggallery.domain.usecase.SearchQueryParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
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
            combine(
                mediaRepository.observeAllIndexedMedia(),
                preferencesRepository.hiddenBucketIds,
            ) { allItems, hiddenBucketIds ->
                val visibleActive = allItems.filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                val locations = SearchMediaMatcher.extractLocationClusters(visibleActive)
                val categories = listOf(
                    QuickCollectionType.SCREENSHOTS,
                    QuickCollectionType.DOCUMENTS,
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
                    combine(
                        mediaRepository.observeAllIndexedMedia(),
                        preferencesRepository.hiddenBucketIds,
                    ) { _, hiddenBucketIds ->
                        val term = parsed.textTerms.joinToString(" ")
                        val ftsCandidates = mediaRepository.searchFtsText(term)
                            .first()
                            .filter { it.bucketId !in hiddenBucketIds }
                        SearchMediaMatcher.filter(ftsCandidates, parsed)
                            .sortedByDescending { it.effectiveDateMillis }
                    }
                } else {
                    combine(
                        mediaRepository.observeAllIndexedMedia(),
                        preferencesRepository.hiddenBucketIds,
                    ) { allItems, hiddenBucketIds ->
                        val visibleItems = allItems.filter { it.bucketId !in hiddenBucketIds }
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
        val pool = (
            locationNames + albumNames + dateChips +
                listOf("截图", "视频", "收藏", "文档", "mp4", "gif")
            ).distinct()
        if (trimmed.isEmpty()) return pool.take(8)
        return pool.filter { it.contains(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true) }
            .take(8)
    }
}
