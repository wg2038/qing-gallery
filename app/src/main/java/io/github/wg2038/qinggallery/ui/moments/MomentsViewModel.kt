package io.github.wg2038.qinggallery.ui.moments

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * Curated, fully offline discovery feed: On this day, recent memories, daily deterministic
 * rediscovery shuffle, and city places. No search or model dependency.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MomentsViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    @param:StringRes private val fallbackCityLabelRes: Int,
) : MviViewModel<MomentsUiState, MomentsIntent, MomentsEffect>(MomentsUiState()) {

    private val todayFlow = MutableStateFlow(currentToday())
    private var activated = false

    /** Lazily starts the library scan only when the Moments page is actually opened. */
    fun activate() {
        if (activated) return
        activated = true
        viewModelScope.launch {
            combine(
                mediaRepository.observeActiveMedia(),
                preferencesRepository.hiddenBucketIds,
                todayFlow,
            ) { activeItems, hiddenBucketIds, today ->
                val visible = activeItems
                    .filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                    .sortedByDescending { it.effectiveDateMillis }
                val zone = ZoneId.systemDefault()
                val onThisDay = visible.filter { item ->
                    val date = Instant.ofEpochMilli(item.effectiveDateMillis).atZone(zone).toLocalDate()
                    date.year < today.year &&
                        date.monthValue == today.monthValue &&
                        date.dayOfMonth == today.dayOfMonth
                }
                val hero = when {
                    onThisDay.isNotEmpty() -> MomentsHero(
                        kind = MomentsHeroKind.ON_THIS_DAY,
                        items = onThisDay.take(HERO_MAX_ITEMS),
                    )
                    visible.isNotEmpty() -> MomentsHero(
                        kind = MomentsHeroKind.RECENT,
                        items = visible.take(HERO_MAX_ITEMS),
                    )
                    else -> null
                }
                val heroIds = hero?.items?.mapTo(HashSet()) { it.id } ?: emptySet()
                val places = LocationClusterUseCase.buildCityPlaces(
                    items = visible,
                    coordinateFallbackTitle = appContext.getString(fallbackCityLabelRes),
                ).take(PLACES_MAX_ITEMS)
                val rediscover = buildRediscoverSelection(
                    items = visible,
                    excludeIds = heroIds,
                    seed = rediscoverSeed(today.toEpochDay(), visible.size),
                    limit = REDISCOVER_LIMIT,
                )
                MomentsUiState(
                    isLoading = false,
                    hero = hero,
                    rediscover = rediscover,
                    places = places,
                )
            }
                .flowOn(dispatchers.default)
                .collect { nextState ->
                    setState { nextState }
                }
        }
    }

    /** Re-evaluates the daily seed and On-this-day slice when the page returns to foreground. */
    fun onScreenResumed() {
        val today = currentToday()
        if (today != todayFlow.value) {
            todayFlow.value = today
        }
    }

    override fun onIntent(intent: MomentsIntent) {
        // Discovery-only screen: no manual refresh or query intents.
    }

    private fun currentToday(): LocalDate = LocalDate.now(ZoneId.systemDefault())

    private companion object {
        const val HERO_MAX_ITEMS = 6
        const val REDISCOVER_LIMIT = 6
        const val PLACES_MAX_ITEMS = 6
    }
}

internal fun rediscoverSeed(epochDay: Long, itemCount: Int): Long =
    epochDay * 1_000_003L + itemCount

/**
 * Deterministic curated random selection: shuffles the library with [seed] but prevents any single
 * folder from dominating the small mosaic. Falls back to filling the remaining slots when the
 * whole library belongs to one folder.
 */
internal fun buildRediscoverSelection(
    items: List<MediaItem>,
    excludeIds: Set<Long>,
    seed: Long,
    limit: Int,
): List<MediaItem> {
    if (items.isEmpty() || limit <= 0) return emptyList()
    val candidates = items.filterNot { it.id in excludeIds }.ifEmpty { items }
    val shuffled = candidates.shuffled(Random(seed))
    val selected = ArrayList<MediaItem>(limit)
    val perBucket = HashMap<Long, Int>()
    val deferred = ArrayList<MediaItem>()
    for (item in shuffled) {
        if (selected.size >= limit) break
        val count = perBucket[item.bucketId] ?: 0
        if (count < 2) {
            selected += item
            perBucket[item.bucketId] = count + 1
        } else {
            deferred += item
        }
    }
    for (item in deferred) {
        if (selected.size >= limit) break
        selected += item
    }
    return selected
}
