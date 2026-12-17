package io.github.wg2038.qinggallery.ui.viewer

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.MemoryScopeRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MediaViewerMemoryScopeTest {

    private fun item(id: Long, bucketId: Long) = MediaItem(
        id = id,
        contentUri = "content://media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = 1_700_000_000_000L + id * 1000L,
        dateAddedSeconds = 1_700_000_000L,
        dateModifiedSeconds = 1_700_000_000L,
        sizeBytes = 1000L,
        width = 100,
        height = 100,
        durationMillis = 0L,
        bucketId = bucketId,
        bucketName = "Bucket-$bucketId",
        relativePath = "DCIM/Bucket-$bucketId/",
        isFavorite = false,
        isTrashed = false,
    )

    private class FakeMediaRepo(items: List<MediaItem>) : MediaRepository {
        val active = MutableStateFlow(items)

        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = active
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = active
        override fun observeActiveMedia(): Flow<List<MediaItem>> = active
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
        override suspend fun removeDeletedIds(ids: List<Long>) {}
        override suspend fun updateLocationMetadata(
            id: Long,
            latitude: Double?,
            longitude: Double?,
            locationLabel: String?,
        ) {}
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(
            id: Long,
            latitude: Double?,
            longitude: Double?,
            locationLabel: String?,
            geocodeStatus: Int,
        ) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun markLocationLabelsStale() {}
        override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
        override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
    }

    @Test
    fun `ids scope preserves curated order and excludes hidden buckets`() = runTest {
        val repo = FakeMediaRepo(
            listOf(
                item(1L, 10L),
                item(2L, 99L),
                item(3L, 20L),
                item(4L, 30L),
            ),
        )
        val hiddenFlow = flowOf(setOf(99L))

        val resolved = resolveViewerScopeFlow(
            sourceScope = "ids_3,2,1,999",
            mediaRepository = repo,
            hiddenBucketIds = hiddenFlow,
        ).first()

        assertEquals(listOf(3L, 1L), resolved.map { it.id })
    }

    @Test
    fun `registry scope resolves scope key and excludes hidden buckets and trashed items`() = runTest {
        val repo = FakeMediaRepo(
            listOf(
                item(1L, 10L),
                item(2L, 99L),
                item(3L, 20L),
                item(4L, 10L).copy(isTrashed = true),
            ),
        )
        val registry = MemoryScopeRegistry()
        val key = registry.register(listOf(4L, 3L, 2L, 1L))

        val resolved = resolveViewerScopeFlow(
            sourceScope = "scope_$key",
            mediaRepository = repo,
            hiddenBucketIds = flowOf(setOf(99L)),
            memoryScopeRegistry = registry,
        ).first()

        assertEquals(listOf(3L, 1L), resolved.map { it.id })
    }

    @Test
    fun `missing registry key yields empty memory scope instead of global timeline`() = runTest {
        val repo = FakeMediaRepo(listOf(item(1L, 10L)))
        val registry = MemoryScopeRegistry()

        val resolved = resolveViewerScopeFlow(
            sourceScope = "scope_missing",
            mediaRepository = repo,
            memoryScopeRegistry = registry,
        ).first()

        assertEquals(emptyList<Long>(), resolved.map { it.id })
    }
}
