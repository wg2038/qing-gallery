package io.github.wg2038.qinggallery.ui.viewer

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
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
class MediaViewerScopeTest {

    private fun item(id: Long, bucketName: String = "Camera") = MediaItem(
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
        bucketId = 10L,
        bucketName = bucketName,
        relativePath = "Download/",
        isFavorite = false,
        isTrashed = false,
    )

    private class FakeMediaRepo : MediaRepository {
        val active = MutableStateFlow(listOf<MediaItem>())
        val downloads = MutableStateFlow(listOf<MediaItem>())

        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = active
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = active
        override fun observeActiveMedia(): Flow<List<MediaItem>> = active
        override fun observeDownloadsMedia(): Flow<List<MediaItem>> = downloads
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
        override suspend fun removeDeletedIds(ids: List<Long>) {}
        override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun markLocationLabelsStale() {}
        override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
        override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
    }

    @Test
    fun `downloads viewer scope keeps its own stream instead of the whole gallery`() = runTest {
        val repo = FakeMediaRepo()
        repo.active.value = listOf(item(1L, "Camera"), item(2L, "Screenshots"))
        repo.downloads.value = listOf(item(3L, "Download"))

        val resolved = resolveViewerScopeFlow("QUICK_DOWNLOADS", repo).first()

        assertEquals(listOf(3L), resolved.map { it.id })
    }

    @Test
    fun `timeline and all scopes keep their existing streams`() = runTest {
        val repo = FakeMediaRepo()
        repo.active.value = listOf(item(1L))
        repo.downloads.value = listOf(item(3L))

        assertEquals(listOf(1L), resolveViewerScopeFlow("timeline", repo).first().map { it.id })
        assertEquals(listOf(1L), resolveViewerScopeFlow("all", repo).first().map { it.id })
        assertEquals(listOf(1L), resolveViewerScopeFlow("unknown_scope", repo).first().map { it.id })
    }

    @Test
    fun `resolveViewerScopeFlow filters hidden buckets for active, quick, and trash scopes but keeps explicit bucket scope`() = runTest {
        val visible = item(1L, "Camera").copy(bucketId = 10L, isFavorite = true, locationLabel = "Shanghai")
        val hidden = item(2L, "Secret").copy(bucketId = 99L, isFavorite = true, locationLabel = "Tokyo")
        val trashedHidden = item(3L, "Secret").copy(bucketId = 99L, isTrashed = true)
        val repo = object : MediaRepository {
            private val all = MutableStateFlow(listOf(visible, hidden, trashedHidden))
            override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
            override fun observeTimelineMedia(): Flow<List<MediaItem>> = flowOf(listOf(visible))
            override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = all
            override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
            override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
            override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
            override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
            override suspend fun removeDeletedIds(ids: List<Long>) {}
            override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
            override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
            override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
            override suspend fun resetMissingLocationFlags() {}
            override suspend fun markLocationLabelsStale() {}
            override suspend fun getTrashedMedia(): List<MediaItem> = listOf(trashedHidden)
            override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
        }
        val hiddenFlow = flowOf(setOf(99L))

        assertEquals(listOf(1L), resolveViewerScopeFlow("all", repo, hiddenFlow).first().map { it.id })
        assertEquals(listOf(1L), resolveViewerScopeFlow("QUICK_FAVORITES", repo, hiddenFlow).first().map { it.id })
        assertEquals(emptyList<Long>(), resolveViewerScopeFlow("place_city:tokyo", repo, hiddenFlow).first().map { it.id })
        assertEquals(listOf(2L), resolveViewerScopeFlow("bucket_99", repo, hiddenFlow).first().map { it.id })
        assertEquals(emptyList<Long>(), resolveViewerScopeFlow("QUICK_TRASH", repo, hiddenFlow).first().map { it.id })
    }
}
