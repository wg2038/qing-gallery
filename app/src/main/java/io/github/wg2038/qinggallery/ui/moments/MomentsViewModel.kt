package io.github.wg2038.qinggallery.ui.moments

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.MomentsCurationUseCase
import io.github.wg2038.qinggallery.domain.usecase.YearCapsule
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/** Last curated Moments content cached for the current day to allow an instant page reopen. */
internal data class MomentsCachedCuration(
    val fingerprint: Long,
    val today: LocalDate,
    val stories: List<MemoryStory>,
    val yearCapsules: List<YearCapsule>,
    val candidatePool: List<MediaItem>,
    val candidateById: Map<Long, MediaItem>,
    val hiddenBucketIds: Set<Long> = emptySet(),
    val version: Long = 0L,
)

/**
 * Process-wide rediscover session shared across Moments page instances. Keeps the shuffled deck,
 * cursor and last shown batch so reopening the page advances to a fresh batch instead of
 * restarting from the daily seed's first slice. It also holds the latest curation snapshot so a
 * page reopen can render immediately before the library flow catches up.
 */
class MomentsRediscoverSession(
    private val curationUseCase: MomentsCurationUseCase = MomentsCurationUseCase(),
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val snapshotStore: MomentsSnapshotStore? = null,
) {
    private data class DeckSnapshot(
        val deck: List<Long> = emptyList(),
        val cursor: Int = 0,
        val lastShownIds: Set<Long> = emptySet(),
        val seedCounter: Int = 0,
        val deckCandidateIds: List<Long> = emptyList(),
        val deckCandidatePool: List<MediaItem>? = null,
        val deckDay: LocalDate? = null,
    )

    internal data class CachedInitialState(
        val curation: MomentsCachedCuration,
        val batchIds: List<Long>,
    )

    private val lock = Any()
    private var state: DeckSnapshot = DeckSnapshot()
    private var cachedCuration: MomentsCachedCuration? = null
    private var persistedSnapshot: MomentsPersistedSnapshot? = null
    private var version: Long = 0L
    private var knownHiddenBucketIds: Set<Long>? = null

    /**
     * Clears the cached curation snapshot and resets the rediscover deck, bumping the internal
     * version so any in-flight curation computed before this call cannot repopulate stale items.
     */
    fun invalidate() {
        synchronized(lock) {
            version += 1L
            cachedCuration = null
            persistedSnapshot = null
            state = DeckSnapshot()
        }
        snapshotStore?.delete()
    }

    /**
     * Records the latest known `hiddenBucketIds` snapshot and invalidates the cache whenever the
     * set changes or disagrees with the cached curation.
     */
    fun syncHiddenBucketIds(hiddenBucketIds: Set<Long>) {
        val snapshot = hiddenBucketIds.toSet()
        var clearedPersisted = false
        synchronized(lock) {
            val previous = knownHiddenBucketIds
            knownHiddenBucketIds = snapshot
            val cached = cachedCuration
            val persisted = persistedSnapshot
            val hiddenChanged = previous != null && previous != snapshot
            val cachedMismatch = cached != null && cached.hiddenBucketIds != snapshot
            val persistedMismatch = persisted != null && persisted.hiddenBucketIds != snapshot
            if (hiddenChanged || cachedMismatch || persistedMismatch) {
                version += 1L
                cachedCuration = null
                persistedSnapshot = null
                state = DeckSnapshot()
                clearedPersisted = persisted != null && (hiddenChanged || persistedMismatch)
            }
        }
        if (clearedPersisted) snapshotStore?.delete()
    }

    /** Clears the known hidden-bucket snapshot so subsequent opens fail closed to loading. */
    fun clearKnownHiddenBucketIds() {
        synchronized(lock) {
            knownHiddenBucketIds = null
            version += 1L
            cachedCuration = null
            persistedSnapshot = null
            state = DeckSnapshot()
        }
        snapshotStore?.delete()
    }

    internal fun currentVersion(): Long = synchronized(lock) { version }

    /**
     * Reads the last persisted projection on a background dispatcher during cold start. A snapshot
     * whose hidden-bucket set already disagrees with live preferences is discarded immediately.
     */
    fun restoreFromDisk() {
        val store = snapshotStore ?: return
        val loaded = store.load() ?: return
        var discard = false
        synchronized(lock) {
            if (cachedCuration != null) return
            val knownHidden = knownHiddenBucketIds
            if (knownHidden != null && loaded.hiddenBucketIds != knownHidden) {
                discard = true
            } else {
                persistedSnapshot = loaded
            }
        }
        if (discard) store.delete()
    }

    internal fun takePersistedInitialState(
        today: LocalDate,
        currentHiddenBucketIds: Set<Long>? = null,
    ): MomentsUiState? = synchronized(lock) {
        val snapshot = persistedSnapshot ?: return null
        if (snapshot.todayEpochDay != today.toEpochDay()) return null
        val expectedHidden = currentHiddenBucketIds ?: knownHiddenBucketIds ?: return null
        if (snapshot.hiddenBucketIds != expectedHidden) return null
        if (knownHiddenBucketIds != null && snapshot.hiddenBucketIds != knownHiddenBucketIds) {
            return null
        }
        snapshot.toUiState()
    }

    internal fun persistUiState(
        today: LocalDate,
        hiddenBucketIds: Set<Long>,
        state: MomentsUiState,
        version: Long,
    ): Boolean {
        val snapshot = MomentsPersistedSnapshot.fromUiState(
            state = state,
            today = today,
            hiddenBucketIds = hiddenBucketIds,
        )
        synchronized(lock) {
            if (version != this.version) return false
            val knownHidden = knownHiddenBucketIds
            if (knownHidden != null && knownHidden != hiddenBucketIds) return false
            // The live in-memory curation cache already serves same-process reopens; keep the
            // persisted copy for the next cold start only so an exhausted deck still rebuilds a
            // fresh batch instead of replaying the last persisted one.
            persistedSnapshot = if (cachedCuration == null) snapshot else null
        }
        val store = snapshotStore ?: return true
        if (snapshot != null) {
            store.save(snapshot)
        } else {
            store.delete()
        }
        return true
    }

    /**
     * Keeps the displayed batch when the process restarts from a persisted snapshot: seeds the
     * in-memory deck with the visible ids first so a later reopen advances to the next batch instead
     * of falling back to loading.
     */
    internal fun ensureDeckSeeded(
        candidates: List<MediaItem>,
        today: LocalDate,
        currentBatchIds: List<Long>,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        if (batchSize <= 0 || currentBatchIds.isEmpty()) return
        val (snap, cachedPool) = synchronized(lock) { state to cachedCuration?.candidatePool }
        val pool = resolvePool(candidates, cachedPool)
        if (pool.isEmpty()) return
        val validIds = pool.asSequence().map { it.id }.toHashSet()
        val validCurrent = currentBatchIds.filter { it in validIds }
        if (validCurrent.isEmpty()) return
        val candidateIds = pool.map { it.id }
        val alreadySeeded = synchronized(lock) {
            val current = state
            current.deck.isNotEmpty() &&
                current.cursor > 0 &&
                current.deckDay == today &&
                (current.deckCandidatePool === pool || current.deckCandidateIds == candidateIds)
        }
        if (alreadySeeded) return

        val builtDeck = buildDeckIds(
            pool = pool,
            today = today,
            seedCounter = snap.seedCounter,
            zone = zone,
            firstBatchExcludeIds = emptySet(),
        )
        val currentSet = validCurrent.toSet()
        val orderedDeck = ArrayList<Long>(builtDeck.size)
        orderedDeck += validCurrent
        for (id in builtDeck) {
            if (id !in currentSet) orderedDeck += id
        }

        synchronized(lock) {
            val current = state
            val sameDeck = current.deck.isNotEmpty() &&
                current.cursor > 0 &&
                current.deckDay == today &&
                (current.deckCandidatePool === pool || current.deckCandidateIds == candidateIds)
            if (sameDeck) return
            state = DeckSnapshot(
                deck = orderedDeck,
                cursor = validCurrent.size.coerceAtMost(orderedDeck.size),
                lastShownIds = currentSet,
                seedCounter = current.seedCounter,
                deckCandidateIds = candidateIds,
                deckCandidatePool = cachedCuration?.candidatePool?.takeIf { it === pool },
                deckDay = today,
            )
        }
    }

    internal fun cachedCurationFor(
        today: LocalDate,
        currentHiddenBucketIds: Set<Long>? = null,
    ): MomentsCachedCuration? = synchronized(lock) {
        cachedCurationMatchingLocked(today, currentHiddenBucketIds)
    }

    private fun cachedCurationMatchingLocked(
        today: LocalDate,
        currentHiddenBucketIds: Set<Long>?,
    ): MomentsCachedCuration? {
        val cached = cachedCuration ?: return null
        if (cached.today != today || cached.candidatePool.isEmpty()) return null
        val expectedHidden = currentHiddenBucketIds ?: knownHiddenBucketIds ?: return null
        if (cached.hiddenBucketIds != expectedHidden) return null
        if (knownHiddenBucketIds != null && cached.hiddenBucketIds != knownHiddenBucketIds) {
            return null
        }
        return cached
    }

    internal fun cacheCuration(curation: MomentsCachedCuration): Boolean = synchronized(lock) {
        if (curation.version != version) return false
        val knownHidden = knownHiddenBucketIds
        if (knownHidden != null && knownHidden != curation.hiddenBucketIds) return false
        cachedCuration = curation.copy(hiddenBucketIds = curation.hiddenBucketIds.toSet())
        true
    }

    /**
     * Atomically verifies that the cache is valid for [today] and the known hidden-bucket set,
     * then advances the persistent deck by one batch without rebuilding the full shuffle.
     */
    internal fun takeInitialCachedState(
        today: LocalDate,
        currentHiddenBucketIds: Set<Long>? = null,
    ): CachedInitialState? = synchronized(lock) {
        val cached = cachedCurationMatchingLocked(today, currentHiddenBucketIds) ?: return null
        val batchIds = takeCachedBatchLocked(cached, today) ?: return null
        CachedInitialState(curation = cached, batchIds = batchIds)
    }

    /**
     * Advances the persistent deck by one batch without ever rebuilding the full shuffle. Returns
     * null when the cached pool/day no longer matches or the current round is exhausted so the
     * caller can perform the rebuild on a background dispatcher.
     */
    internal fun tryTakeCachedBatch(today: LocalDate): List<Long>? = synchronized(lock) {
        val cached = cachedCuration ?: return null
        takeCachedBatchLocked(cached, today)
    }

    private fun takeCachedBatchLocked(
        cached: MomentsCachedCuration,
        today: LocalDate,
    ): List<Long>? {
        val snap = state
        if (cached.today != today || cached.candidatePool.isEmpty() || batchSize <= 0) return null
        if (snap.deckCandidatePool !== cached.candidatePool) return null
        if (snap.deckDay != today || snap.deck.isEmpty() || snap.cursor >= snap.deck.size) return null

        val nextCursor = (snap.cursor + batchSize).coerceAtMost(snap.deck.size)
        val batch = snap.deck.subList(snap.cursor, nextCursor).toList()
        state = snap.copy(
            cursor = nextCursor,
            lastShownIds = batch.toSet(),
        )
        return batch
    }

    fun nextBatch(
        candidates: List<MediaItem>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Long> {
        if (batchSize <= 0) return emptyList()
        val (snap, cachedPool) = synchronized(lock) { state to cachedCuration?.candidatePool }
        val pool = resolvePool(candidates, cachedPool)
        if (pool.isEmpty()) return emptyList()

        val candidateIds = pool.map { it.id }
        val sameCandidates = snap.deckCandidatePool === pool || snap.deckCandidateIds == candidateIds
        val needsRebuild = snap.deck.isEmpty() ||
            !sameCandidates ||
            snap.deckDay != today ||
            snap.cursor >= snap.deck.size

        if (!needsRebuild) {
            val fastBatch = synchronized(lock) {
                val current = state
                if (current === snap && current.cursor < current.deck.size) {
                    val nextCursor = (current.cursor + batchSize).coerceAtMost(current.deck.size)
                    val batch = current.deck.subList(current.cursor, nextCursor).toList()
                    state = current.copy(
                        cursor = nextCursor,
                        lastShownIds = batch.toSet(),
                        deckCandidatePool = cachedCuration?.candidatePool?.takeIf { it === pool },
                    )
                    batch
                } else {
                    null
                }
            }
            if (fastBatch != null) return fastBatch
        }

        // Heavy shuffle runs outside `lock` so main-thread initial state reads never block on it.
        val nextSeedCounter = if (snap.deck.isNotEmpty()) snap.seedCounter + 1 else snap.seedCounter
        val newDeck = buildDeckIds(
            pool = pool,
            today = today,
            seedCounter = nextSeedCounter,
            zone = zone,
            firstBatchExcludeIds = snap.lastShownIds,
        )
        val nextCursor = batchSize.coerceAtMost(newDeck.size)
        val batch = newDeck.subList(0, nextCursor).toList()
        val batchSet = batch.toSet()

        synchronized(lock) {
            state = DeckSnapshot(
                deck = newDeck,
                cursor = nextCursor,
                lastShownIds = batchSet,
                seedCounter = nextSeedCounter,
                deckCandidateIds = candidateIds,
                deckCandidatePool = cachedCuration?.candidatePool?.takeIf { it === pool },
                deckDay = today,
            )
        }
        return batch
    }

    /**
     * Keeps the still-valid items of the current batch and fills any missing slots from the
     * persistent deck, never returning duplicate ids. Missing slots are drawn from a freshly
     * rebuilt round only when the current deck can no longer supply them.
     */
    internal fun refillBatch(
        candidates: List<MediaItem>,
        today: LocalDate,
        existingIds: List<Long>,
        targetSize: Int = batchSize,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Long> {
        if (targetSize <= 0 || batchSize <= 0) return emptyList()
        val (snap, cachedPool) = synchronized(lock) { state to cachedCuration?.candidatePool }
        val pool = resolvePool(candidates, cachedPool)
        if (pool.isEmpty()) return emptyList()

        val candidateIds = pool.map { it.id }
        val validIds = candidateIds.toHashSet()
        val result = ArrayList<Long>(targetSize)
        val resultIds = HashSet<Long>(targetSize.coerceAtLeast(16))
        for (id in existingIds) {
            if (id in validIds && resultIds.add(id)) {
                result += id
                if (result.size == targetSize) break
            }
        }

        var curDeck = snap.deck
        var curCursor = snap.cursor
        var curSeedCounter = snap.seedCounter
        var curDeckCandidateIds = snap.deckCandidateIds
        var curDeckDay = snap.deckDay

        if (result.size < targetSize && result.size < validIds.size) {
            val sameCandidates = snap.deckCandidatePool === pool || curDeckCandidateIds == candidateIds
            val needsRebuild = curDeck.isEmpty() ||
                !sameCandidates ||
                curDeckDay != today ||
                curCursor >= curDeck.size
            if (needsRebuild) {
                if (curDeck.isNotEmpty()) curSeedCounter += 1
                curDeck = buildDeckIds(
                    pool = pool,
                    today = today,
                    seedCounter = curSeedCounter,
                    zone = zone,
                    firstBatchExcludeIds = if (result.isNotEmpty()) resultIds else snap.lastShownIds,
                )
                curDeckCandidateIds = candidateIds
                curDeckDay = today
                curCursor = 0
            }

            var rebuilds = 0
            while (result.size < targetSize && result.size < validIds.size) {
                if (curCursor >= curDeck.size) {
                    if (rebuilds >= MAX_REFILL_REBUILDS) break
                    rebuilds += 1
                    if (curDeck.isNotEmpty()) curSeedCounter += 1
                    curDeck = buildDeckIds(
                        pool = pool,
                        today = today,
                        seedCounter = curSeedCounter,
                        zone = zone,
                        firstBatchExcludeIds = resultIds,
                    )
                    curDeckCandidateIds = candidateIds
                    curDeckDay = today
                    curCursor = 0
                }
                while (curCursor < curDeck.size && result.size < targetSize && result.size < validIds.size) {
                    val id = curDeck[curCursor++]
                    if (id in validIds && resultIds.add(id)) {
                        result += id
                    }
                }
            }
        }

        val updatedLastShown = if (result.isNotEmpty()) {
            if (curCursor < curDeck.size && resultIds.isNotEmpty()) {
                val remaining = curDeck.subList(curCursor, curDeck.size)
                val filtered = remaining.filterNot { it in resultIds }
                if (filtered.size != remaining.size) {
                    curDeck = curDeck.subList(0, curCursor) + filtered
                }
            }
            result.toSet()
        } else {
            snap.lastShownIds
        }

        synchronized(lock) {
            state = DeckSnapshot(
                deck = curDeck,
                cursor = curCursor,
                lastShownIds = updatedLastShown,
                seedCounter = curSeedCounter,
                deckCandidateIds = curDeckCandidateIds,
                deckCandidatePool = cachedCuration?.candidatePool?.takeIf { it === pool },
                deckDay = curDeckDay,
            )
        }
        return result
    }

    private fun resolvePool(
        candidates: List<MediaItem>,
        cachedPool: List<MediaItem>?,
    ): List<MediaItem> = if (cachedPool === candidates) {
        candidates
    } else {
        curationUseCase.filterMemoryCandidates(candidates)
    }

    private fun buildDeckIds(
        pool: List<MediaItem>,
        today: LocalDate,
        seedCounter: Int,
        zone: ZoneId,
        firstBatchExcludeIds: Set<Long>,
    ): List<Long> = curationUseCase.buildRediscoverDeck(
        candidates = pool,
        seed = curationUseCase.rediscoverSeedFor(today, seedCounter, pool.size),
        limit = batchSize,
        zone = zone,
        firstBatchExcludeIds = firstBatchExcludeIds,
        alreadyFiltered = true,
    ).map { it.id }

    private companion object {
        const val DEFAULT_BATCH_SIZE = 6
        const val MAX_REFILL_REBUILDS = 2
    }
}

/**
 * Curated, fully offline discovery feed: memory stories, a persistent rediscover deck and year
 * capsules. No search, network or model dependency.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MomentsViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    @param:StringRes private val fallbackCityLabelRes: Int,
    private val curationUseCase: MomentsCurationUseCase = MomentsCurationUseCase(),
    private val rediscoverSession: MomentsRediscoverSession = MomentsRediscoverSession(),
) : MviViewModel<MomentsUiState, MomentsIntent, MomentsEffect>(
    initialState = initialMomentsUiState(rediscoverSession, preferencesRepository),
) {

    private val todayFlow = MutableStateFlow(currentLocalDate())
    private var activated = false
    @Volatile
    private var currentBatchIds: List<Long>? = null
    @Volatile
    private var lastCurationFingerprint: Long? = null
    @Volatile
    private var lastCurationToday: LocalDate? = null

    init {
        val initial = uiState.value
        if (!initial.isLoading) {
            currentBatchIds = initial.rediscover.map { it.id }
            val cached = rediscoverSession.cachedCurationFor(
                today = todayFlow.value,
                currentHiddenBucketIds = readCurrentHiddenBucketIds(preferencesRepository),
            )
            lastCurationFingerprint = cached?.fingerprint
            lastCurationToday = cached?.today
        }
    }

    /** Lazily starts the library scan only when the Moments page is actually opened. */
    fun activate() {
        if (activated) return
        activated = true
        viewModelScope.launch {
            // Converge MediaStore before publishing the first live snapshot. A persisted snapshot
            // (if any) is already on screen, so waiting avoids rendering a stale intermediate
            // curation that would visibly jump once the cold-start sync writes back.
            mediaRepository.syncWithMediaStore(forceFullScan = false)
            var hasEmittedFirst = false
            val libraryFlow = combine(
                mediaRepository.observeActiveMedia(),
                preferencesRepository.hiddenBucketIds,
            ) { activeItems, hiddenBucketIds ->
                // The ActiveMedia query is already ordered by effectiveDateMillis DESC, id DESC.
                val visible = activeItems.filter { !it.isTrashed && it.bucketId !in hiddenBucketIds }
                LibrarySnapshot(
                    items = visible,
                    hiddenBucketIds = hiddenBucketIds.toSet(),
                    fingerprint = fingerprint(visible, hiddenBucketIds),
                )
            }
                // ReverseGeocodeWorker can emit many location-label updates in quick succession.
                // Hash only the fields that affect curation and debounce bursts so a 10k library is
                // never re-curated for identical projections or one geocode write at a time. The
                // first snapshot must be emitted immediately so the page has no artificial 160ms wait.
                .distinctUntilChangedBy { it.fingerprint }
                .transformLatest { snapshot ->
                    if (hasEmittedFirst) {
                        delay(GEOCODE_SETTLE_MS)
                    } else {
                        hasEmittedFirst = true
                    }
                    emit(snapshot)
                }

            combine(libraryFlow, todayFlow) { library, today ->
                val cacheVersion = rediscoverSession.currentVersion()
                if (lastCurationFingerprint == library.fingerprint && lastCurationToday == today) {
                    val cached = rediscoverSession.cachedCurationFor(
                        today = today,
                        currentHiddenBucketIds = library.hiddenBucketIds,
                    )
                    val existingBatch = currentBatchIds
                    if (cached != null && existingBatch != null) {
                        val currentState = MomentsUiState(
                            isLoading = false,
                            stories = cached.stories,
                            rediscover = existingBatch.mapNotNull { cached.candidateById[it] },
                            yearCapsules = cached.yearCapsules,
                        )
                        rediscoverSession.persistUiState(
                            today = today,
                            hiddenBucketIds = library.hiddenBucketIds,
                            state = currentState,
                            version = cacheVersion,
                        )
                    }
                    return@combine null
                }
                val curation = curationUseCase.curate(
                    visibleItems = library.items,
                    today = today,
                    coordinateFallbackTitle = appContext.getString(fallbackCityLabelRes),
                )
                lastCurationFingerprint = library.fingerprint
                lastCurationToday = today
                val candidateById = curation.candidatePool.associateBy { it.id }
                val cached = rediscoverSession.cacheCuration(
                    MomentsCachedCuration(
                        fingerprint = library.fingerprint,
                        today = today,
                        stories = curation.stories,
                        yearCapsules = curation.yearCapsules,
                        candidatePool = curation.candidatePool,
                        candidateById = candidateById,
                        hiddenBucketIds = library.hiddenBucketIds,
                        version = cacheVersion,
                    ),
                )
                if (!cached) {
                    lastCurationFingerprint = null
                    lastCurationToday = null
                }
                val existingBatch = currentBatchIds
                if (existingBatch == null) {
                    if (curation.candidatePool.isNotEmpty()) {
                        currentBatchIds = rediscoverSession.nextBatch(curation.candidatePool, today)
                    }
                } else {
                    val validExisting = existingBatch.filter { it in candidateById }
                    currentBatchIds = if (
                        validExisting.size < REDISCOVER_BATCH_SIZE &&
                        curation.candidatePool.isNotEmpty()
                    ) {
                        rediscoverSession.refillBatch(
                            candidates = curation.candidatePool,
                            today = today,
                            existingIds = validExisting,
                            targetSize = REDISCOVER_BATCH_SIZE,
                        )
                    } else {
                        validExisting
                    }
                }
                if (curation.candidatePool.isNotEmpty()) {
                    rediscoverSession.ensureDeckSeeded(
                        candidates = curation.candidatePool,
                        today = today,
                        currentBatchIds = currentBatchIds.orEmpty(),
                    )
                }
                val nextState = MomentsUiState(
                    isLoading = false,
                    stories = curation.stories,
                    rediscover = currentBatchIds.orEmpty().mapNotNull { candidateById[it] },
                    yearCapsules = curation.yearCapsules,
                )
                rediscoverSession.persistUiState(
                    today = today,
                    hiddenBucketIds = library.hiddenBucketIds,
                    state = nextState,
                    version = cacheVersion,
                )
                nextState
            }
                .filterNotNull()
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
        val today = currentLocalDate()
        if (today != todayFlow.value) {
            todayFlow.value = today
        }
    }

    override fun onIntent(intent: MomentsIntent) = Unit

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
            hash = mix(hash, if (item.hasCameraExif) 1L else 0L)
        }
        return hash
    }

    private fun mix(hash: Long, value: Long): Long = hash * FNV_PRIME xor value

    private data class LibrarySnapshot(
        val items: List<MediaItem>,
        val hiddenBucketIds: Set<Long>,
        val fingerprint: Long,
    )

    private companion object {
        const val GEOCODE_SETTLE_MS = 160L
        const val REDISCOVER_BATCH_SIZE = 6
        const val FNV_OFFSET_BASIS = -3750763034362895579L
        const val FNV_PRIME = 1099511628211L
    }
}

private fun currentLocalDate(): LocalDate = LocalDate.now(ZoneId.systemDefault())

private fun readCurrentHiddenBucketIds(preferencesRepository: PreferencesRepository): Set<Long>? {
    val flow = preferencesRepository.hiddenBucketIds as? StateFlow<*> ?: return null
    val value = flow.value as? Set<*> ?: return null
    val result = HashSet<Long>(value.size)
    for (entry in value) {
        if (entry !is Long) return null
        result.add(entry)
    }
    return result
}

private fun initialMomentsUiState(
    session: MomentsRediscoverSession,
    preferencesRepository: PreferencesRepository,
): MomentsUiState {
    val today = currentLocalDate()
    val currentHidden = readCurrentHiddenBucketIds(preferencesRepository)
    val initial = session.takeInitialCachedState(today, currentHidden)
    if (initial != null) {
        return MomentsUiState(
            isLoading = false,
            stories = initial.curation.stories,
            rediscover = initial.batchIds.mapNotNull { initial.curation.candidateById[it] },
            yearCapsules = initial.curation.yearCapsules,
        )
    }
    return session.takePersistedInitialState(today, currentHidden) ?: MomentsUiState()
}
