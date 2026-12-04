package io.github.wg2038.qinggallery.domain.repository

import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.CustomAlbum
import io.github.wg2038.qinggallery.domain.model.MediaItem
import kotlinx.coroutines.flow.Flow

/**
 * Repository for user-created virtual albums stored independently of physical MediaStore directories.
 */
interface CustomAlbumRepository {
    fun observeCustomAlbums(): Flow<List<CustomAlbum>>

    fun observeCustomAlbum(albumId: Long): Flow<CustomAlbum?>

    fun observeAlbumMedia(albumId: Long): Flow<List<MediaItem>>

    fun observeAlbumIdsForMedia(mediaId: Long): Flow<List<Long>>

    suspend fun createAlbum(
        name: String,
        shapeStyle: AlbumCoverShape = AlbumCoverShape.ROUNDED_RECT,
        initialMediaIds: List<Long> = emptyList(),
    ): Long

    suspend fun renameAlbum(albumId: Long, newName: String)

    suspend fun deleteAlbum(albumId: Long)

    suspend fun addMediaToAlbum(albumId: Long, mediaIds: List<Long>)

    suspend fun removeMediaFromAlbum(albumId: Long, mediaIds: List<Long>)

    suspend fun updateCoverMedia(albumId: Long, mediaId: Long?)

    suspend fun updateCoverShape(albumId: Long, shape: AlbumCoverShape)

    suspend fun setAlbumPinned(albumId: Long, pinned: Boolean)

    suspend fun reorderAlbums(orderedIds: List<Long>)
}
