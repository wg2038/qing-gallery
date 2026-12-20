package io.github.wg2038.qinggallery.ui.viewer

import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.data.media.MotionPhotoInfo
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository

internal object MediaViewerHelpers {

    suspend fun resolveExifAndSyncLocation(
        exifResolver: LocalExifResolver,
        mediaRepository: MediaRepository,
        item: MediaItem,
    ): ExifMetadata {
        val resolved = exifResolver.resolve(item)
        if (resolved.latitude != null && resolved.longitude != null &&
            (item.latitude == null || item.locationLabel.isNullOrBlank())
        ) {
            mediaRepository.updateLocationMetadata(
                id = item.id,
                latitude = resolved.latitude,
                longitude = resolved.longitude,
                locationLabel = resolved.resolvedLocation,
            )
        }
        return resolved
    }

    suspend fun resolveLocationAndPersist(
        exifResolver: LocalExifResolver,
        mediaRepository: MediaRepository,
        itemId: Long,
        latitude: Double,
        longitude: Double,
    ): String? {
        val label = exifResolver.reverseGeocodeLocation(latitude, longitude) ?: return null
        mediaRepository.updateLocationMetadata(
            id = itemId,
            latitude = latitude,
            longitude = longitude,
            locationLabel = label,
        )
        return label
    }

    suspend fun applySystemWriteResult(
        action: ViewerWriteAction,
        targetId: Long,
        currentItems: List<MediaItem>,
        mediaRepository: MediaRepository,
        onEmitEffect: (MediaViewerEffect) -> Unit = {},
    ): Long? {
        var nextAnchorId: Long? = null
        when (action) {
            ViewerWriteAction.FAVORITE -> {
                mediaRepository.applyFavoriteState(listOf(targetId), isFavorite = true)
            }

            ViewerWriteAction.UNFAVORITE -> {
                mediaRepository.applyFavoriteState(listOf(targetId), isFavorite = false)
            }

            ViewerWriteAction.TRASH -> {
                val idx = currentItems.indexOfFirst { it.id == targetId }
                val targetItem = currentItems.getOrNull(idx)
                val nextAnchor = currentItems.getOrNull(idx + 1) ?: currentItems.getOrNull(idx - 1)
                nextAnchorId = nextAnchor?.id
                if (targetItem != null) {
                    onEmitEffect(MediaViewerEffect.ShowTrashUndoSnackbar(listOf(targetItem)))
                }
                mediaRepository.applyTrashedState(listOf(targetId), isTrashed = true)
                if (nextAnchor == null) {
                    onEmitEffect(MediaViewerEffect.CloseViewer)
                }
            }

            ViewerWriteAction.RESTORE -> {
                val idx = currentItems.indexOfFirst { it.id == targetId }
                if (idx >= 0) {
                    val nextAnchor = currentItems.getOrNull(idx + 1) ?: currentItems.getOrNull(idx - 1)
                    nextAnchorId = nextAnchor?.id
                }
                mediaRepository.applyTrashedState(listOf(targetId), isTrashed = false)
            }

            ViewerWriteAction.DELETE_FOREVER -> {
                val idx = currentItems.indexOfFirst { it.id == targetId }
                val nextAnchor = currentItems.getOrNull(idx + 1) ?: currentItems.getOrNull(idx - 1)
                nextAnchorId = nextAnchor?.id
                mediaRepository.removeDeletedIds(listOf(targetId))
            }
        }
        mediaRepository.syncWithMediaStore(forceFullScan = false)
        return nextAnchorId
    }

    suspend fun exportMotionAsset(
        extractor: MotionPhotoExtractor,
        mediaRepository: MediaRepository,
        item: MediaItem,
        info: MotionPhotoInfo,
        extractStillOnly: Boolean,
    ): Int? {
        val exported = if (extractStillOnly) {
            extractor.extractStillFrameToGallery(item, info)
        } else {
            extractor.exportVideoToGallery(item, info)
        }
        return if (exported != null) {
            mediaRepository.syncWithMediaStore(forceFullScan = false)
            null
        } else {
            R.string.motion_export_failed
        }
    }
}
