package io.github.wg2038.qinggallery.data.media

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.domain.model.MediaItem

/**
 * Builds the shared grid thumbnail request so visible tiles and background prefetching use the
 * exact same model, target size, and memory/disk cache keys.
 */
fun buildMediaGridThumbnailRequest(
    context: Context,
    media: MediaItem,
    targetPx: Int,
    priority: ThumbnailRequestPriority = ThumbnailRequestPriority.VISIBLE,
): ImageRequest {
    val cacheKey = mediaThumbnailCacheKey(
        mediaId = media.id,
        dateModifiedSeconds = media.dateModifiedSeconds,
        targetPx = targetPx,
        mediaType = media.mediaType,
    )
    val diskKey = mediaThumbnailDiskCacheKey(
        mediaId = media.id,
        dateModifiedSeconds = media.dateModifiedSeconds,
        mediaType = media.mediaType,
    )
    val memoryCache = runCatching { SingletonImageLoader.get(context).memoryCache }.getOrNull()
    val placeholderKey = findCachedThumbnailKey(
        memoryCache = memoryCache,
        mediaId = media.id,
        dateModifiedSeconds = media.dateModifiedSeconds,
        mediaType = media.mediaType,
    )
    return ImageRequest.Builder(context)
        .data(
            MediaThumbnailModel(
                mediaId = media.id,
                contentUri = media.contentUri,
                mediaType = media.mediaType,
                dateModifiedSeconds = media.dateModifiedSeconds,
                targetPx = targetPx,
                width = media.width,
                height = media.height,
                priority = priority,
            ),
        )
        .size(targetPx, targetPx)
        .precision(Precision.INEXACT)
        .memoryCacheKey(cacheKey)
        .diskCacheKey(diskKey)
        .apply {
            if (placeholderKey != null) {
                placeholderMemoryCacheKey(placeholderKey)
            }
        }
        .crossfade(false)
        .build()
}
