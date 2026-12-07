package io.github.wg2038.qinggallery.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.CancellationSignal
import android.util.Size
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Immutable Coil model targeting hardware-accelerated system thumbnail cache lookups
 * for grid cards, isolated from full-resolution viewer loads.
 */
data class MediaThumbnailModel(
    val mediaId: Long,
    val contentUri: String,
    val mediaType: MediaType,
    val dateModifiedSeconds: Long,
    val targetPx: Int,
    val width: Int = 0,
    val height: Int = 0,
)

class MediaThumbnailKeyer : Keyer<MediaThumbnailModel> {
    override fun key(data: MediaThumbnailModel, options: Options): String =
        "ms_thumb_${data.mediaId}_${data.dateModifiedSeconds}_${data.targetPx}"
}

/**
 * High-throughput Coil 3 [Fetcher] that leverages [android.content.ContentResolver.loadThumbnail]
 * with cancellation propagation, bounded concurrency semaphores, and fling-scroll throttling.
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: MediaThumbnailModel,
    private val options: Options,
    private val throttleController: ScrollThrottleController,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val delayMs = throttleController.currentDelayMillis()
        if (delayMs > 0L) {
            delay(delayMs)
        }

        val reqW = options.size.width.pxOrElse { data.targetPx }
        val reqH = options.size.height.pxOrElse { data.targetPx }
        val dim = max(reqW, reqH).coerceIn(128, 720)
        val uri = data.contentUri.toUri()

        val bitmap = imageSemaphore.withPermit {
            loadSystemThumbnailWithFallback(uri, dim)
        } ?: return null

        return ImageFetchResult(
            image = bitmap.asImage(),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    private suspend fun loadSystemThumbnailWithFallback(
        uri: Uri,
        dim: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val signal = CancellationSignal()
        val handle = coroutineContext.job.invokeOnCompletion { cause ->
            if (cause != null) {
                signal.cancel()
            }
        }
        try {
            val isExtremeAspectImage = data.mediaType == MediaType.IMAGE &&
                data.width > 0 &&
                data.height > 0 &&
                (max(data.width, data.height).toFloat() / min(data.width, data.height).toFloat()) >= 2.0f

            if (isExtremeAspectImage) {
                val cropped = decodeExtremeAspectCenterCrop(uri, dim, signal)
                if (cropped != null || signal.isCanceled) {
                    return@withContext cropped
                }
            }

            val osThumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(dim, dim), signal)
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                null
            }
            if (osThumb != null || signal.isCanceled) {
                return@withContext osThumb
            }

            if (data.mediaType == MediaType.VIDEO) {
                videoFallbackSemaphore.withPermit {
                    if (signal.isCanceled) return@withPermit null
                    extractVideoFrameFallback(uri, dim, signal)
                }
            } else {
                decodeImageFallback(uri, dim, signal)
            }
        } finally {
            handle.dispose()
        }
    }

    private fun extractVideoFrameFallback(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val retriever = MediaMetadataRetriever()
        return runCatching {
            retriever.setDataSource(context, uri)
            if (signal.isCanceled) return@runCatching null
            retriever.getScaledFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                dim,
                dim,
            )
        }.getOrNull().also {
            runCatching { retriever.release() }
        }
    }

    private fun decodeExtremeAspectCenterCrop(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val srcW = info.size.width.coerceAtLeast(1)
                val srcH = info.size.height.coerceAtLeast(1)
                val minEdge = min(srcW, srcH)
                val targetShort = min(dim, minEdge).coerceAtLeast(1)
                val scale = targetShort.toFloat() / minEdge.toFloat()
                val scaledW = (srcW * scale).roundToInt().coerceAtLeast(targetShort)
                val scaledH = (srcH * scale).roundToInt().coerceAtLeast(targetShort)
                decoder.setTargetSize(scaledW, scaledH)
                val cropSize = min(scaledW, scaledH).coerceAtLeast(1)
                val left = ((scaledW - cropSize) / 2).coerceAtLeast(0)
                val top = ((scaledH - cropSize) / 2).coerceAtLeast(0)
                decoder.crop = Rect(left, top, left + cropSize, top + cropSize)
            }
        }.getOrNull()
    }

    private fun decodeImageFallback(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val srcW = info.size.width.coerceAtLeast(1)
                val srcH = info.size.height.coerceAtLeast(1)
                val minEdge = min(srcW, srcH)
                val maxEdge = max(srcW, srcH)
                if (maxEdge.toFloat() / minEdge.toFloat() >= 2.0f) {
                    val targetShort = min(dim, minEdge).coerceAtLeast(1)
                    val scale = targetShort.toFloat() / minEdge.toFloat()
                    val scaledW = (srcW * scale).roundToInt().coerceAtLeast(targetShort)
                    val scaledH = (srcH * scale).roundToInt().coerceAtLeast(targetShort)
                    decoder.setTargetSize(scaledW, scaledH)
                    val cropSize = min(scaledW, scaledH).coerceAtLeast(1)
                    val left = ((scaledW - cropSize) / 2).coerceAtLeast(0)
                    val top = ((scaledH - cropSize) / 2).coerceAtLeast(0)
                    decoder.crop = Rect(left, top, left + cropSize, top + cropSize)
                } else if (maxEdge > dim) {
                    val scale = dim.toFloat() / maxEdge.toFloat()
                    decoder.setTargetSize(
                        (srcW * scale).roundToInt().coerceAtLeast(1),
                        (srcH * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        }.getOrNull()
    }

    class Factory(
        private val context: Context,
        private val throttleController: ScrollThrottleController,
    ) : Fetcher.Factory<MediaThumbnailModel> {
        override fun create(
            data: MediaThumbnailModel,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = MediaStoreThumbnailFetcher(
            context = context.applicationContext,
            data = data,
            options = options,
            throttleController = throttleController,
        )
    }

    private companion object {
        val imageSemaphore = Semaphore(permits = 5)
        val videoFallbackSemaphore = Semaphore(permits = 2)
    }
}
