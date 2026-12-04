package io.github.wg2038.qinggallery.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.local.dao.MediaDao
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.mediastore.MediaContentObserver
import io.github.wg2038.qinggallery.data.mediastore.MediaStoreScanner
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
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
) : MediaRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val syncMutex = Mutex()

    private val _scanState = MutableStateFlow(MediaScanState())
    override val scanState: StateFlow<MediaScanState> = _scanState.asStateFlow()

    init {
        contentObserver.observeChanges()
            .onEach { syncWithMediaStore(forceFullScan = false) }
            .launchIn(scope)
    }

    override fun observeTimelineMedia(): Flow<List<MediaItem>> =
        preferencesRepository.hiddenBucketIds.flatMapLatest { hiddenIds ->
            val hasHidden = if (hiddenIds.isEmpty()) 0 else 1
            val safeHidden = hiddenIds.toList().ifEmpty { listOf(Long.MIN_VALUE) }
            mediaDao.observeTimelineMedia(hasHidden, safeHidden)
                .map { entities -> entities.map(MediaEntity::toDomain) }
        }

    override fun observeAllIndexedMedia(): Flow<List<MediaItem>> =
        mediaDao.observeAllIndexedMedia()
            .map { entities -> entities.map(MediaEntity::toDomain) }

    override fun observePagedTimelineMedia(): Flow<PagingData<MediaItem>> =
        preferencesRepository.hiddenBucketIds.flatMapLatest { hiddenIds ->
            val hasHidden = if (hiddenIds.isEmpty()) 0 else 1
            val safeHidden = hiddenIds.toList().ifEmpty { listOf(Long.MIN_VALUE) }
            Pager(
                config = PagingConfig(
                    pageSize = 60,
                    prefetchDistance = 30,
                    enablePlaceholders = false,
                ),
                pagingSourceFactory = {
                    mediaDao.pagingSourceTimeline(hasHidden, safeHidden)
                },
            ).flow.map { pagingData -> pagingData.map(MediaEntity::toDomain) }
        }

    override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> {
        val clean = rawQuery.trim()
        if (clean.isEmpty()) return observeAllIndexedMedia().map { items -> items.filter { !it.isTrashed } }

        val spec = buildSearchSqlSpec(
            rawQuery = clean,
            ftsReady = QingDatabase.isFtsTableReady,
        )
        return mediaDao.searchFts(
            SimpleSQLiteQuery(spec.sql, spec.bindArgs.toTypedArray()),
        ).map { entities -> entities.map(MediaEntity::toDomain) }
    }

    override suspend fun syncWithMediaStore(forceFullScan: Boolean) {
        withContext(dispatchers.io) {
            syncMutex.withLock {
                _scanState.update { it.copy(isScanning = true) }
                try {
                    val scanned = scanner.scanAll()
                    val preservedFields = mediaDao.getAllPreservedLocalFields()
                    val preservedById = preservedFields.associateBy { it.id }
                    val existingStamps = preservedFields.map { it.toSyncStamp() }
                    val delta = MediaSyncDiffCalculator.calculate(
                        scanned = scanned,
                        existingStamps = existingStamps,
                        forceFullReplace = forceFullScan,
                    )
                    if (delta.hasChanges) {
                        val now = System.currentTimeMillis()
                        val enrichedUpserts = delta.upserts.map { item ->
                            val prev = preservedById[item.id]
                            val resolvedTrashedAt = when {
                                !item.isTrashed -> null
                                prev?.trashedAtMillis != null -> prev.trashedAtMillis
                                item.dateModifiedSeconds > 0L -> item.dateModifiedSeconds * 1000L
                                else -> now
                            }
                            MediaEntity.fromDomain(
                                item.copy(
                                    latitude = item.latitude ?: prev?.latitude,
                                    longitude = item.longitude ?: prev?.longitude,
                                    locationLabel = item.locationLabel ?: prev?.locationLabel,
                                    trashedAtMillis = resolvedTrashedAt,
                                    dHash = item.dHash ?: prev?.dHash,
                                    geocodeStatus = prev?.geocodeStatus ?: item.geocodeStatus,
                                ),
                            )
                        }
                        mediaDao.applySyncDelta(
                            upserts = enrichedUpserts,
                            removedIds = delta.removedIds,
                        )
                    }
                    val activeCount = mediaDao.countActiveMedia()
                    _scanState.value = MediaScanState(
                        isScanning = false,
                        lastSyncedAtMillis = System.currentTimeMillis(),
                        indexedCount = activeCount,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    _scanState.update { it.copy(isScanning = false) }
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
            ids.chunked(400).forEach { chunk ->
                mediaDao.updateTrashedByIds(chunk, isTrashed, trashedAt)
            }
        }
    }

    override suspend fun removeDeletedIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        withContext(dispatchers.io) {
            ids.chunked(400).forEach { chunk ->
                mediaDao.deleteByIds(chunk)
            }
        }
    }

    override suspend fun updateLocationMetadata(
        id: Long,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
    ) {
        withContext(dispatchers.io) {
            mediaDao.updateLocationMetadata(
                id = id,
                latitude = latitude,
                longitude = longitude,
                locationLabel = locationLabel,
            )
        }
    }

    override suspend fun updateDHash(id: Long, dHash: Long) {
        withContext(dispatchers.io) {
            mediaDao.updateDHash(id, dHash)
        }
    }

    override suspend fun getImagesMissingDHash(limit: Int): List<MediaItem> =
        withContext(dispatchers.io) {
            mediaDao.getImagesMissingDHash(limit).map(MediaEntity::toDomain)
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
        val bindArgs: List<String>,
    )

    companion object {
        internal fun buildSearchSqlSpec(
            rawQuery: String,
            ftsReady: Boolean,
        ): MediaSearchSqlSpec {
            val clean = rawQuery.trim()
            val ftsTokens = clean
                .split(Regex("\\s+"))
                .mapNotNull { token ->
                    val sanitized = token.replace(Regex("[\"'*():^-]"), "").trim()
                    if (sanitized.isEmpty()) null else "$sanitized*"
                }
                .joinToString(" AND ")

            val likePattern = "%$clean%"
            val useFts = ftsReady && ftsTokens.isNotEmpty()
            return if (useFts) {
                MediaSearchSqlSpec(
                    sql = """
                    SELECT m.* FROM media_items m
                    WHERE m.isTrashed = 0 AND (
                        m.id IN (SELECT rowid FROM media_fts WHERE media_fts MATCH ?)
                        OR m.displayName LIKE ?
                        OR m.bucketName LIKE ?
                        OR m.relativePath LIKE ?
                        OR COALESCE(m.locationLabel, '') LIKE ?
                        OR m.mimeType LIKE ?
                    )
                    ORDER BY m.effectiveDateMillis DESC, m.id DESC
                    """.trimIndent(),
                    bindArgs = listOf(ftsTokens, likePattern, likePattern, likePattern, likePattern, likePattern),
                )
            } else {
                MediaSearchSqlSpec(
                    sql = """
                    SELECT m.* FROM media_items m
                    WHERE m.isTrashed = 0 AND (
                        m.displayName LIKE ?
                        OR m.bucketName LIKE ?
                        OR m.relativePath LIKE ?
                        OR COALESCE(m.locationLabel, '') LIKE ?
                        OR m.mimeType LIKE ?
                    )
                    ORDER BY m.effectiveDateMillis DESC, m.id DESC
                    """.trimIndent(),
                    bindArgs = listOf(likePattern, likePattern, likePattern, likePattern, likePattern),
                )
            }
        }
    }
}
