package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.local.dao.CustomAlbumDao
import io.github.wg2038.qinggallery.data.local.entity.AlbumEntity
import io.github.wg2038.qinggallery.data.local.entity.CustomAlbumSummaryRow
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.CustomAlbumRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class CustomAlbumRepositoryImpl(
    private val customAlbumDao: CustomAlbumDao,
    private val dispatchers: DispatcherProvider,
) : CustomAlbumRepository {

    override fun observeCustomAlbums(): Flow<List<CustomAlbum>> =
        customAlbumDao.observeCustomAlbums()
            .map { rows -> rows.map(CustomAlbumSummaryRow::toDomain) }

    override fun observeCustomAlbum(albumId: Long): Flow<CustomAlbum?> =
        customAlbumDao.observeCustomAlbumById(albumId)
            .map { it?.toDomain() }

    override fun observeAlbumMedia(albumId: Long): Flow<List<MediaItem>> =
        customAlbumDao.observeAlbumMedia(albumId)
            .map { entities -> entities.map(MediaEntity::toDomain) }

    override fun observeAlbumIdsForMedia(mediaId: Long): Flow<List<Long>> =
        customAlbumDao.observeAlbumIdsForMedia(mediaId)

    override suspend fun createAlbum(
        name: String,
        shapeStyle: AlbumCoverShape,
        initialMediaIds: List<Long>,
    ): Long = withContext(dispatchers.io) {
        val cleanName = name.trim().ifEmpty { "Album" }
        val now = System.currentTimeMillis()
        val sortOrder = customAlbumDao.nextSortOrder()
        val albumId = customAlbumDao.insertAlbum(
            AlbumEntity(
                name = cleanName,
                customCoverMediaId = initialMediaIds.firstOrNull(),
                shapeStyle = shapeStyle.name,
                isPinned = false,
                sortOrder = sortOrder,
                createdAtMillis = now,
                updatedAtMillis = now,
            ),
        )
        if (initialMediaIds.isNotEmpty()) {
            customAlbumDao.addMediaToAlbum(albumId, initialMediaIds, now)
        }
        albumId
    }

    override suspend fun renameAlbum(albumId: Long, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return
        withContext(dispatchers.io) {
            customAlbumDao.renameAlbum(albumId, cleanName, System.currentTimeMillis())
        }
    }

    override suspend fun deleteAlbum(albumId: Long) {
        withContext(dispatchers.io) {
            customAlbumDao.deleteAlbumById(albumId)
        }
    }

    override suspend fun addMediaToAlbum(albumId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        withContext(dispatchers.io) {
            customAlbumDao.addMediaToAlbum(albumId, mediaIds, System.currentTimeMillis())
        }
    }

    override suspend fun removeMediaFromAlbum(albumId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        withContext(dispatchers.io) {
            customAlbumDao.removeMediaFromAlbum(albumId, mediaIds, System.currentTimeMillis())
        }
    }

    override suspend fun updateCoverMedia(albumId: Long, mediaId: Long?) {
        withContext(dispatchers.io) {
            customAlbumDao.updateCoverMedia(albumId, mediaId, System.currentTimeMillis())
        }
    }

    override suspend fun updateCoverShape(albumId: Long, shape: AlbumCoverShape) {
        withContext(dispatchers.io) {
            customAlbumDao.updateCoverShape(albumId, shape.name, System.currentTimeMillis())
        }
    }

    override suspend fun setAlbumPinned(albumId: Long, pinned: Boolean) {
        withContext(dispatchers.io) {
            customAlbumDao.updatePinned(albumId, pinned, System.currentTimeMillis())
        }
    }

    override suspend fun reorderAlbums(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        withContext(dispatchers.io) {
            customAlbumDao.reorderAlbums(orderedIds)
        }
    }
}
