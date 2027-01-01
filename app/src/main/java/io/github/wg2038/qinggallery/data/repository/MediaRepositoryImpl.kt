package io.github.wg2038.qinggallery.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.local.dao.MediaDao
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.mediastore.MediaContentObserver
import io.github.wg2038.qinggallery.data.mediastore.MediaStoreScanner
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaLocationUpdate
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class MediaRepositoryImpl(
    private val mediaDao: MediaDao,
    private val scanner: MediaStoreScanner,
    private val contentObserver: MediaContentObserver,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val canBrowseLibrary: () -> Boolean = { true },
    private val mediaStoreGenerationProvider: (() -> Long?)? = null,
    private val appLocaleProvider: () -> java.util.Locale = { java.util.Locale.getDefault() },
    private val isPartialAccessProvider: () -> Boolean = { false },
    private val onMediaVisibilityChanged: () -> Unit = {},
) : MediaRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val syncMutex = Mutex()

    @Volatile
    private var lastSyncedGeneration: Long? = null

    private val _scanState = MutableStateFlow(MediaScanState())
    override val scanState: StateFlow<MediaScanState> = _scanState.asStateFlow()

    init {
        contentObserver.observeChanges()
            .onEach { syncWithMediaStore(forceFullScan = false) }
            .launchIn(scope)
    }

    private inline fun <T> withHiddenBucketFilter(
        crossinline block: (hasHidden: Int, hiddenBucketIds: List<Long>) -> Flow<T>,
    ): Flow<T> = preferencesRepository.hiddenBucketIds
        .distinctUntilChanged()
        .flatMapLatest { hiddenIds ->
            val hasHidden = if (hiddenIds.isEmpty()) 0 else 1
            val safeHidden = hiddenIds.toList().ifEmpty { listOf(Long.MIN_VALUE) }
            block(hasHidden, safeHidden)
        }

    override fun observeTimelineMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeTimelineMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeAllIndexedMedia(): Flow<List<MediaItem>> =
        mediaDao.observeAllIndexedMedia()
            .map { entities -> entities.map(MediaEntity::toDomain) }
            .flowOn(dispatchers.default)

    override fun observeActiveMedia(): Flow<List<MediaItem>> =
        mediaDao.observeActiveMedia()
            .map { entities -> entities.map(MediaEntity::toDomain) }
            .flowOn(dispatchers.default)

    override fun observeMediaByBucket(bucketId: Long): Flow<List<MediaItem>> =
        mediaDao.observeMediaByBucket(bucketId)
            .map { entities -> entities.map(MediaEntity::toDomain) }
            .flowOn(dispatchers.default)

    override suspend fun getMediaByBucketHead(bucketId: Long, limit: Int): List<MediaItem> =
        withContext(dispatchers.io) {
            mediaDao.getMediaByBucketHead(bucketId, limit).map(MediaEntity::toDomain)
        }

    override fun observeFavoritesMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeFavoritesMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeTrashedMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeTrashedMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeMediaByType(mediaType: MediaType): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeMediaByType(mediaType.name, hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeScreenshotsMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeScreenshotsMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeGifsMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeGifsMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeGeotaggedMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeGeotaggedMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeDownloadsMedia(): Flow<List<MediaItem>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeDownloadsMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }.flowOn(dispatchers.default)

    override fun observeAlbumBucketSummaries(): Flow<List<AlbumBucket>> =
        mediaDao.observeAlbumBucketRows()
            .map { rows ->
                rows.map { row ->
                    AlbumBucket(
                        bucketId = row.bucketId,
                        bucketName = row.bucketName,
                        relativePath = row.relativePath,
                        itemCount = row.itemCount,
                        coverUri = row.coverUri.orEmpty(),
                        latestDateMillis = row.latestDateMillis,
                        isPinned = false,
                        isHidden = false,
                        coverDateModifiedSeconds = row.coverDateModifiedSeconds,
                    )
                }
            }
            .flowOn(dispatchers.default)

    override fun observeQuickCollectionSummaries(): Flow<List<QuickCollectionSummary>> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeQuickCollectionSummary(hasHidden, safeHidden)
                .map { row ->
                    listOf(
                        QuickCollectionSummary(
                            type = QuickCollectionType.FAVORITES,
                            count = row.favoritesCount,
                            coverUri = row.favoritesCover,
                        ),
                        QuickCollectionSummary(
                            type = QuickCollectionType.TRASH,
                            count = row.trashCount,
                            coverUri = row.trashCover,
                        ),
                        QuickCollectionSummary(
                            type = QuickCollectionType.VIDEOS,
                            count = row.videosCount,
                            coverUri = row.videosCover,
                        ),
                        QuickCollectionSummary(
                            type = QuickCollectionType.SCREENSHOTS,
                            count = row.screenshotsCount,
                            coverUri = row.screenshotsCover,
                        ),
                        QuickCollectionSummary(
                            type = QuickCollectionType.GIFS,
                            count = row.gifsCount,
                            coverUri = row.gifsCover,
                        ),
                        QuickCollectionSummary(
                            type = QuickCollectionType.DOWNLOADS,
                            count = row.downloadsCount,
                            coverUri = row.downloadsCover,
                        ),
                    )
                }
        }.flowOn(dispatchers.default)

    override fun observePlacesCount(): Flow<Int> =
        withHiddenBucketFilter { hasHidden, safeHidden ->
            mediaDao.observeGeotagProjections(hasHidden, safeHidden)
                .map { rows ->
                    val keys = HashSet<String>()
                    for (row in rows) {
                        val key = LocationClusterUseCase.resolvePlaceKey(
                            latitude = row.latitude,
                            longitude = row.longitude,
                            locationLabel = row.locationLabel,
                        )
                        if (key != null) {
                            keys.add(key)
                        }
                    }
                    keys.size
                }
        }.flowOn(dispatchers.default)

    override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> {
        val clean = rawQuery.trim()
        if (clean.isEmpty()) return observeTimelineMedia()

        return preferencesRepository.hiddenBucketIds
            .distinctUntilChanged()
            .flatMapLatest { hiddenIds ->
                val spec = buildSearchSqlSpec(
                    rawQuery = clean,
                    ftsReady = QingDatabase.isFtsTableReady,
                    hiddenBucketIds = hiddenIds,
                )
                val ftsFlow = mediaDao.searchFts(
                    SimpleSQLiteQuery(spec.sql, spec.bindArgs.toTypedArray()),
                ).map { entities -> mapSearchEntities(entities, hiddenIds, spec.filterHiddenInMemory) }
                if (!spec.usesFts) {
                    ftsFlow.catch { error ->
                        if (error is CancellationException) throw error
                        emit(emptyList())
                    }
                } else {
                    // Defense in depth: any MATCH syntax the builder failed to anticipate (or a
                    // dropped FTS table) must degrade to the LIKE scan instead of crashing the
                    // collecting ViewModel with an uncaught SQLiteException.
                    val likeSpec = buildLikeSearchSqlSpec(
                        rawQuery = clean,
                        hiddenBucketIds = hiddenIds,
                    )
                    val likeFlow = mediaDao.searchFts(
                        SimpleSQLiteQuery(likeSpec.sql, likeSpec.bindArgs.toTypedArray()),
                    ).map { entities -> mapSearchEntities(entities, hiddenIds, likeSpec.filterHiddenInMemory) }
                        .catch { error ->
                            if (error is CancellationException) throw error
                            emit(emptyList())
                        }
                    ftsFlow.catch { error ->
                        if (error is CancellationException) throw error
                        emitAll(likeFlow)
                    }
                }
            }
    }

    override fun invalidateSyncGenerationCache() {
        lastSyncedGeneration = null
    }

    override suspend fun syncWithMediaStore(forceFullScan: Boolean) {
        withContext(dispatchers.io) {
            syncMutex.withLock {
                // Without the media grant a query can return zero rows; diffing
                // that as a full snapshot would wipe the local Room cache.
                if (!canBrowseLibrary()) {
                    lastSyncedGeneration = null
                    _scanState.update { it.copy(isScanning = false) }
                    return@withLock
                }
                val currentGeneration = mediaStoreGenerationProvider?.invoke()
                if (!forceFullScan && currentGeneration != null && currentGeneration == lastSyncedGeneration) {
                    _scanState.update { it.copy(isScanning = false) }
                    return@withLock
                }
                _scanState.update { it.copy(isScanning = true) }
                try {
                    val preservedFields = mediaDao.getAllPreservedLocalFields()
                    val existingStamps = preservedFields.map { it.toSyncStamp() }
                    // Narrow projection pass first; full rows are hydrated only for changed ids.
                    // A failed query must never be diffed as "everything was deleted".
                    val scannedStamps = scanner.scanStamps()
                    if (scannedStamps == null) {
                        _scanState.update {
                            it.copy(isScanning = false, lastError = "MediaStoreUnavailable")
                        }
                        return@withLock
                    }
                    val partialAccess = isPartialAccessProvider()
                    val delta = MediaSyncDiffCalculator.calculate(
                        scannedStamps = scannedStamps,
                        existingStamps = existingStamps,
                        forceFullReplace = forceFullScan,
                        preserveAlreadyHidden = partialAccess,
                    )
                    if (delta.hasChanges) {
                        val now = System.currentTimeMillis()
                        val upsertItems = scanner.scanItems(delta.upsertIds)
                        if (upsertItems == null) {
                            _scanState.update {
                                it.copy(isScanning = false, lastError = "MediaStoreUnavailable")
                            }
                            return@withLock
                        }
                        // Under partial photo access the MediaStore query only returns the
                        // user-selected subset. Rows outside that grant are hidden instead of
                        // deleted so favorites, trash timestamps and location labels survive
                        // until full access is granted again.
                        val removedIds = if (partialAccess) emptyList() else delta.removedIds
                        val hiddenIds = if (partialAccess) delta.removedIds else emptyList()
                        // Local fields are re-read inside the DAO transaction so a
                        // geocode/trash write that landed while MediaStore was
                        // being scanned is never overwritten by stale values.
                        mediaDao.mergeAndApplySyncDelta(
                            upserts = upsertItems,
                            removedIds = removedIds,
                            nowMillis = now,
                            hiddenIds = hiddenIds,
                        )
                        if (removedIds.isNotEmpty() || hiddenIds.isNotEmpty()) {
                            onMediaVisibilityChanged()
                        }
                    }
                    lastSyncedGeneration = currentGeneration
                    val activeCount = mediaDao.countActiveMedia()
                    _scanState.value = MediaScanState(
                        isScanning = false,
                        lastSyncedAtMillis = System.currentTimeMillis(),
                        indexedCount = activeCount,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    _scanState.update {
                        it.copy(isScanning = false, lastError = t::class.java.simpleName)
                    }
                } finally {
                    _scanState.update { it.copy(isScanning = false) }
                }
            }
        }
    }

    override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {
        if (ids.isEmpty()) return
        withContext(dispatchers.io) {
            ids.chunked(400).forEach { chunk ->
                mediaDao.updateFavoriteByIds(chunk, isFavorite)
            }
        }
    }

    override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {
        if (ids.isEmpty()) return
        val trashedAt = if (isTrashed) System.currentTimeMillis() else null
        withContext(dispatchers.io) {
            try {
                ids.chunked(400).forEach { chunk ->
                    mediaDao.updateTrashedByIds(chunk, isTrashed, trashedAt)
                }
            } finally {
                onMediaVisibilityChanged()
            }
        }
    }

    override suspend fun removeDeletedIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        withContext(dispatchers.io) {
            try {
                ids.chunked(400).forEach { chunk ->
                    mediaDao.deleteByIds(chunk)
                }
            } finally {
                onMediaVisibilityChanged()
            }
        }
    }

    override suspend fun updateLocationMetadata(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
    ) {
        val resolvedLocale = if (!locationLabel.isNullOrBlank()) {
            io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer.localeTag(appLocaleProvider())
        } else {
            null
        }
        withContext(dispatchers.io) {
            mediaDao.updateLocationMetadata(
                id = id,
                latitude = latitude,
                longitude = longitude,
                locationLabel = locationLabel,
                locationLocale = resolvedLocale,
            )
        }
    }

    override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> =
        withContext(dispatchers.io) {
            mediaDao.getMediaNeedingLocationScan(limit).map(MediaEntity::toDomain)
        }

    override suspend fun updateLocationScanResult(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
        geocodeStatus: Int,
    ) {
        withContext(dispatchers.io) {
            mediaDao.updateLocationScanResult(
                id = id,
                latitude = latitude,
                longitude = longitude,
                locationLabel = locationLabel,
                geocodeStatus = geocodeStatus,
            )
        }
    }

    override suspend fun updateLocationScanResults(updates: List<MediaLocationUpdate>) {
        if (updates.isEmpty()) return
        withContext(dispatchers.io) {
            mediaDao.updateLocationScanResultsBatch(updates)
        }
    }

    override suspend fun markLocationLabelsStale() {
        withContext(dispatchers.io) { mediaDao.markLocationLabelsStale() }
    }

    override suspend fun markLocationLabelsStaleForLocale(localeTag: String) {
        withContext(dispatchers.io) { mediaDao.markLocationLabelsStaleForLocale(localeTag) }
    }

    override suspend fun resetMissingLocationFlags() {
        withContext(dispatchers.io) {
            mediaDao.resetMissingLocationFlags()
        }
    }

    override suspend fun getTrashedMedia(): List<MediaItem> =
        withContext(dispatchers.io) {
            mediaDao.getTrashedMedia().map(MediaEntity::toDomain)
        }

    override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        return withContext(dispatchers.io) {
            ids.chunked(400).flatMap { chunk ->
                mediaDao.getMediaByIds(chunk).map(MediaEntity::toDomain)
            }
        }
    }

    internal data class MediaSearchSqlSpec(
        val sql: String,
        val bindArgs: List<Any>,
        val usesFts: Boolean = false,
        val filterHiddenInMemory: Boolean = false,
    )

    companion object {
        internal const val MAX_SQL_HIDDEN_BUCKET_BIND_ARGS = 500
        private val asciiSearchToken = Regex("[A-Za-z0-9]+")

        private fun mapSearchEntities(
            entities: List<MediaEntity>,
            hiddenIds: Set<Long>,
            filterHiddenInMemory: Boolean,
        ): List<MediaItem> = entities.asSequence()
            .let { seq ->
                if (filterHiddenInMemory) seq.filterNot { it.bucketId in hiddenIds } else seq
            }
            .map(MediaEntity::toDomain)
            .toList()

        /**
         * Bare uppercase `AND`/`OR`/`NOT`/`NEAR` are FTS4/FTS5 operators: unquoted
         * `AND*` is a syntax error, while quoted `"AND"*` silently returns zero rows
         * on FTS4. Lowercasing the token turns it into a plain prefix term accepted
         * by both FTS4 and FTS5.
         */
        private val ftsOperatorTokens = setOf("AND", "OR", "NOT", "NEAR")

        /**
         * Escapes SQL `LIKE` metacharacters so a query such as `%` or `_` searches for that
         * literal character instead of matching every row.
         */
        internal fun escapeLikePattern(raw: String): String = buildString(raw.length) {
            for (char in raw) {
                when (char) {
                    '\\', '%', '_' -> {
                        append('\\')
                        append(char)
                    }

                    else -> append(char)
                }
            }
        }

        /** True when every FTS token is a plain ASCII word, so prefix MATCH is exact enough. */
        internal fun isFtsIndexFriendlyQuery(sanitizedTokens: List<String>): Boolean =
            sanitizedTokens.isNotEmpty() && sanitizedTokens.all { it.matches(asciiSearchToken) }

        /**
         * CJK scripts are not segmented by the `unicode61` tokenizer into searchable substrings,
         * so they must keep the `LIKE` path to preserve substring semantics.
         */
        internal fun containsCjkText(text: String): Boolean =
            // Code points, not Chars: characters outside the BMP (CJK extension
            // blocks at U+20000+) are stored as UTF-16 surrogate pairs, so a
            // per-Char `code` can never reach the 0x20000..0x2FA1F range and
            // extension-block characters were misclassified as non-CJK.
            text.codePoints().anyMatch { code ->
                code in 0x2E80..0x9FFF ||
                    code in 0xF900..0xFAFF ||
                    code in 0x3040..0x30FF ||
                    code in 0xAC00..0xD7AF ||
                    code in 0x20000..0x2FA1F
            }

        /**
         * Literal substring scan used for CJK queries, punctuation-heavy names, when
         * no FTS table is available, and as the runtime fallback if a MATCH query
         * ever fails to prepare.
         */
        internal fun buildLikeSearchSqlSpec(
            rawQuery: String,
            hiddenBucketIds: Set<Long> = emptySet(),
        ): MediaSearchSqlSpec {
            // One parenthesised OR-group per whitespace token, ANDed together: a
            // multi-word query (CJK, accented, ...) then matches when every word
            // appears in some field, instead of demanding the whole phrase verbatim
            // inside a single field.
            val tokens = rawQuery.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            // Cap bound variables: each token binds 5 LIKE patterns, and an
            // unbounded token list can exceed SQLite variable/expression limits.
            val effectiveTokens = tokens.ifEmpty { listOf(rawQuery.trim()) }.distinct().take(16)
            val fields = listOf(
                "m.displayName",
                "m.bucketName",
                "m.relativePath",
                "COALESCE(m.locationLabel, '')",
                "m.mimeType",
            )
            val tokenConditions = effectiveTokens.joinToString(" AND ") { _ ->
                fields.joinToString(" OR ", prefix = "(", postfix = ")") { field ->
                    "$field LIKE ? ESCAPE '\\'"
                }
            }
            val sortedHidden = hiddenBucketIds.sorted()
            val filterHiddenInMemory = sortedHidden.size > MAX_SQL_HIDDEN_BUCKET_BIND_ARGS
            val sqlHidden = if (filterHiddenInMemory) emptyList() else sortedHidden
            val hiddenClause = if (sqlHidden.isEmpty()) {
                ""
            } else {
                val placeholders = sqlHidden.joinToString(", ") { "?" }
                " AND m.bucketId NOT IN ($placeholders)"
            }
            return MediaSearchSqlSpec(
                sql = """
                SELECT m.* FROM media_items m
                WHERE m.isTrashed = 0 AND m.partialHidden = 0$hiddenClause AND $tokenConditions
                ORDER BY m.effectiveDateMillis DESC, m.id DESC
                """.trimIndent(),
                bindArgs = sqlHidden + effectiveTokens.flatMap { token ->
                    val likePattern = "%${escapeLikePattern(token)}%"
                    listOf(likePattern, likePattern, likePattern, likePattern, likePattern)
                },
                filterHiddenInMemory = filterHiddenInMemory,
            )
        }

        internal fun buildSearchSqlSpec(
            rawQuery: String,
            ftsReady: Boolean,
            hiddenBucketIds: Set<Long> = emptySet(),
        ): MediaSearchSqlSpec {
            val clean = rawQuery.trim()
            // Split on FTS-special punctuation instead of deleting it: the index
            // tokenizes `hello-world` as `hello` + `world`, so deleting the hyphen
            // merged the query into a token (`helloworld`) that can never match.
            val sanitizedTokens = clean
                .split(Regex("\\s+"))
                .flatMap { token -> token.split(Regex("[\"'*():^-]+")) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val ftsTokens = sanitizedTokens.joinToString(" AND ") { token ->
                val normalized = if (token in ftsOperatorTokens) token.lowercase() else token
                "$normalized*"
            }

            val useFts = ftsReady &&
                ftsTokens.isNotEmpty() &&
                isFtsIndexFriendlyQuery(sanitizedTokens) &&
                !containsCjkText(clean)
            return if (useFts) {
                val sortedHidden = hiddenBucketIds.sorted()
                val filterHiddenInMemory = sortedHidden.size > MAX_SQL_HIDDEN_BUCKET_BIND_ARGS
                val sqlHidden = if (filterHiddenInMemory) emptyList() else sortedHidden
                val hiddenClause = if (sqlHidden.isEmpty()) {
                    ""
                } else {
                    val placeholders = sqlHidden.joinToString(", ") { "?" }
                    " AND m.bucketId NOT IN ($placeholders)"
                }
                // Plain ASCII words are fully served by the FTS index; adding OR LIKE here forced
                // SQLite to scan every media row, defeating the index for the common search path.
                MediaSearchSqlSpec(
                    sql = """
                    SELECT m.* FROM media_items m
                    WHERE m.isTrashed = 0 AND m.partialHidden = 0$hiddenClause AND
                        m.id IN (SELECT rowid FROM media_fts WHERE media_fts MATCH ?)
                    ORDER BY m.effectiveDateMillis DESC, m.id DESC
                    """.trimIndent(),
                    bindArgs = sqlHidden + listOf(ftsTokens),
                    usesFts = true,
                    filterHiddenInMemory = filterHiddenInMemory,
                )
            } else {
                buildLikeSearchSqlSpec(clean, hiddenBucketIds = hiddenBucketIds)
            }
        }
    }
}
