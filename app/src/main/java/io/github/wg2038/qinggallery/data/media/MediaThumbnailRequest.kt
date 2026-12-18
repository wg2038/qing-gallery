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
): ImageRequest = buildMediaThumbnailRequest(
    context = context,
    media = media,
    targetPx = targetPx,
    cacheTier = ThumbnailCacheTier.DEFAULT,
    priority = priority,
)

/**
 * Dedicated high-resolution request for the full-width Moments magazine story cover. It keeps its
 * own memory/disk cache namespace so grid thumbnails and background warm-up stay on the fast
 * 440px pipeline, while only the visible story cover pays for the larger decode.
 */
fun buildMomentStoryThumbnailRequest(
    context: Context,
    media: MediaItem,
    targetPx: Int = MOMENTS_STORY_TARGET_PX,
    priority: ThumbnailRequestPriority = ThumbnailRequestPriority.VISIBLE,
): ImageRequest = buildMediaThumbnailRequest(
    context = context,
    media = media,
    targetPx = targetPx,
    cacheTier = ThumbnailCacheTier.MOMENTS_STORY,
    priority = priority,
)

private fun buildMediaThumbnailRequest(
    context: Context,
    media: MediaItem,
    targetPx: Int,
    cacheTier: ThumbnailCacheTier,
    priority: ThumbnailRequestPriority,
): ImageRequest {
    val cacheKey = mediaThumbnailCacheKey(
        mediaId = media.id,
        dateModifiedSeconds = media.dateModifiedSeconds,
        targetPx = targetPx,
        mediaType = media.mediaType,
        cacheTier = cacheTier,
    )
    val diskKey = mediaThumbnailDiskCacheKey(
        mediaId = media.id,
        dateModifiedSeconds = media.dateModifiedSeconds,
        mediaType = media.mediaType,
        cacheTier = cacheTier,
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
                cacheTier = cacheTier,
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
