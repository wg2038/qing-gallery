package io.github.wg2038.qinggallery.ui.moments

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.MomentsCurationUseCase
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * Process-wide rediscover session shared across Moments page instances. Keeps the shuffled deck,
 * cursor and last shown batch so reopening the page advances to a fresh batch instead of
 * restarting from the daily seed's first slice.
 */
class MomentsRediscoverSession(
    private val curationUseCase: MomentsCurationUseCase = MomentsCurationUseCase(),
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
) {
    private val lock = Any()
    private var deck: List<Long> = emptyList()
    private var cursor: Int = 0
    private var lastShownIds: Set<Long> = emptySet()
    private var seedCounter: Int = 0
    private var deckCandidateIds: List<Long> = emptyList()
    private var deckDay: LocalDate? = null

    fun nextBatch(
        candidates: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Long> = synchronized(lock) {
        val pool = curationUseCase.filterMemoryCandidates(candidates)
        if (pool.isEmpty() || batchSize <= 0) return emptyList()

        val candidateIds = pool.map { it.id }
        val needsRebuild = deck.isEmpty() ||
            candidateIds != deckCandidateIds ||
            deckDay != today ||
            cursor >= deck.size
        if (needsRebuild) {
            if (deck.isNotEmpty()) seedCounter += 1
            deck = curationUseCase.buildRediscoverDeck(
                candidates = pool,
                seed = curationUseCase.rediscoverSeedFor(today, seedCounter, pool.size),
                limit = batchSize,
                zone = zone,
                firstBatchExcludeIds = lastShownIds,
            ).map { it.id }
            deckCandidateIds = candidateIds
            deckDay = today
            cursor = 0
        }

        val nextCursor = (cursor + batchSize).coerceAtMost(deck.size)
        val batch = deck.subList(cursor, nextCursor).toList()
        cursor = nextCursor
        lastShownIds = batch.toSet()
        batch
    }

    private companion object {
        const val DEFAULT_BATCH_SIZE = 6
    }
}

/**
 * Curated, fully offline discovery feed: memory stories, a persistent rediscover deck and year
 * capsules. No search, network or model dependency.
 */
@OptIn(FlowPreview::class)
class MomentsViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    @param:StringRes private val fallbackCityLabelRes: Int,
    private val curationUseCase: MomentsCurationUseCase = MomentsCurationUseCase(),
    private val rediscoverSession: MomentsRediscoverSession = MomentsRediscoverSession(),
) : MviViewModel<MomentsUiState, MomentsIntent, MomentsEffect>(MomentsUiState()) {

    private val todayFlow = MutableStateFlow(currentToday())
    private var activated = false
    private var currentBatchIds: List<Long>? = null

    /** Lazily starts the library scan only when the Moments page is actually opened. */
    fun activate() {
        if (activated) return
        activated = true
        viewModelScope.launch {
            val libraryFlow = combine(
                mediaRepository.observeActiveMedia(),
                preferencesRepository.hiddenBucketIds,
            ) { activeItems, hiddenBucketIds ->
                val visible = activeItems
                    .filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                    .sortedWith(
                        compareByDescending<MediaItem> { it.effectiveDateMillis }
                            .thenByDescending { it.id },
                    )
                LibrarySnapshot(
                    items = visible,
                    fingerprint = fingerprint(visible, hiddenBucketIds),
                )
            }
                // ReverseGeocodeWorker can emit many location-label updates in quick succession.
                // Hash only the fields that affect curation and debounce bursts so a 10k library is
                // never re-curated for identical projections or one geocode write at a time.
                .distinctUntilChangedBy { it.fingerprint }
                .debounce(GEOCODE_SETTLE_MS)

            combine(libraryFlow, todayFlow) { library, today ->
                val curation = curationUseCase.curate(
                    visibleItems = library.items,
                    today = today,
                    coordinateFallbackTitle = appContext.getString(fallbackCityLabelRes),
                )
                if (currentBatchIds == null && curation.candidatePool.isNotEmpty()) {
                    currentBatchIds = rediscoverSession.nextBatch(curation.candidatePool, today)
                }
                val candidateById = curation.candidatePool.associateBy { it.id }
                MomentsUiState(
                    isLoading = false,
                    stories = curation.stories,
                    rediscover = currentBatchIds.orEmpty().mapNotNull { candidateById[it] },
                    yearCapsules = curation.yearCapsules,
                )
            }
                .flowOn(dispatchers.default)
                .collect { nextState ->
                    setState { if (this == nextState) this else nextState }
                }
        }
    }

    /**
     * Kept for the route lifecycle hook. A single ViewModel instance keeps its fixed batch while
     * mounted; reopening the page creates a new instance that advances the shared session.
     */
    fun onPageEntered() = Unit

    /** Re-evaluates the daily seed and On-this-day slice when the page returns to foreground. */
    fun onScreenResumed() {
        val today = currentToday()
        if (today != todayFlow.value) {
            todayFlow.value = today
        }
    }

    override fun onIntent(intent: MomentsIntent) = Unit

    private fun currentToday(): LocalDate = LocalDate.now(ZoneId.systemDefault())

    private fun fingerprint(items: List<MediaItem>, hiddenBucketIds: Set<Long>): Long {
        var hash = FNV_OFFSET_BASIS
        hash = mix(hash, items.size.toLong())
        hash = mix(hash, hiddenBucketIds.size.toLong())
        for (id in hiddenBucketIds) hash = mix(hash, id)
        for (item in items) {
            hash = mix(hash, item.id)
            hash = mix(hash, item.effectiveDateMillis)
            hash = mix(hash, item.bucketId)
            hash = mix(hash, item.bucketName.hashCode().toLong())
            hash = mix(hash, item.relativePath.hashCode().toLong())
            hash = mix(hash, item.displayName.hashCode().toLong())
            hash = mix(hash, item.mimeType.hashCode().toLong())
            hash = mix(hash, item.mediaType.ordinal.toLong())
            hash = mix(hash, item.width.toLong())
            hash = mix(hash, item.height.toLong())
            hash = mix(hash, item.durationMillis)
            hash = mix(hash, if (item.isFavorite) 1L else 0L)
            hash = mix(hash, item.latitude?.toRawBits() ?: 0L)
            hash = mix(hash, item.longitude?.toRawBits() ?: 0L)
            hash = mix(hash, item.locationLabel.hashCode().toLong())
            hash = mix(hash, item.locationLocale.hashCode().toLong())
        }
        return hash
    }

    private fun mix(hash: Long, value: Long): Long = hash * FNV_PRIME xor value

    private data class LibrarySnapshot(
        val items: List<MediaItem>,
        val fingerprint: Long,
    )

    private companion object {
        const val GEOCODE_SETTLE_MS = 160L
        const val FNV_OFFSET_BASIS = -3750763034362895579L
        const val FNV_PRIME = 1099511628211L
    }
}
