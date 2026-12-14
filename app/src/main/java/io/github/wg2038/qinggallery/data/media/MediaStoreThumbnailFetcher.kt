package io.github.wg2038.qinggallery.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.CancellationSignal
import android.util.Size
import androidx.core.graphics.scale
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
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
        mediaThumbnailCacheKey(data.mediaId, data.dateModifiedSeconds, data.targetPx, data.mediaType)
}

/**
 * Single source of truth for thumbnail memory/disk keys across the grid,
 * album covers, and viewer placeholders. Video keys carry the `f0` version
 * marker: they hold first-frame extractions, so they must never collide
 * with the legacy system representative-frame thumbnails (`loadThumbnail`
 * picks a mid-stream frame that jumps to frame 0 when playback starts).
 */
fun mediaThumbnailCacheKey(
    mediaId: Long,
    dateModifiedSeconds: Long,
    targetPx: Int,
    mediaType: MediaType,
): String =
    if (mediaType == MediaType.VIDEO) {
        "ms_vthumb_f0_${mediaId}_${dateModifiedSeconds}_$targetPx"
    } else {
        "ms_thumb_${mediaId}_${dateModifiedSeconds}_$targetPx"
    }

/**
 * High-throughput Coil 3 [Fetcher] that leverages [android.content.ContentResolver.loadThumbnail]
 * with cancellation propagation, bounded concurrency semaphores, fling-scroll throttling, and an
 * explicitly managed disk cache (decoded [coil3.fetch.ImageFetchResult]s bypass Coil's own one).
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: MediaThumbnailModel,
    private val options: Options,
    private val throttleController: ScrollThrottleController,
    private val diskCache: DiskCache?,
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
        // The resolved disk key is size-qualified so a 720px viewer placeholder never overwrites a
        // 320px grid thumbnail (and vice versa).
        val diskKey = options.diskCacheKey?.let { baseKey -> "${baseKey}_$dim" }
        val canReadDisk = diskCache != null &&
            !diskKey.isNullOrEmpty() &&
            options.diskCachePolicy.readEnabled
        val canWriteDisk = diskCache != null &&
            !diskKey.isNullOrEmpty() &&
            options.diskCachePolicy.writeEnabled

        // Warm start path: this fetcher hands Coil an already decoded bitmap, which Coil never
        // persists itself, so the thumbnail disk cache is read and written here explicitly.
        if (canReadDisk) {
            readThumbnailFromDiskCache(diskKey)?.let { cached ->
                return ImageFetchResult(
                    image = cached.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK,
                )
            }
        }

        val bitmap = imageSemaphore.withPermit {
            loadSystemThumbnailWithFallback(uri, dim)
        } ?: return null

        if (canWriteDisk) {
            writeThumbnailToDiskCache(diskKey, bitmap)
        }

        return ImageFetchResult(
            image = bitmap.asImage(),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    /**
     * Reads a previously persisted thumbnail without touching MediaStore or the image decoder.
     * The disk key already encodes the exact target size, so no resampling is required.
     */
    private suspend fun readThumbnailFromDiskCache(key: String): Bitmap? = withContext(Dispatchers.IO) {
        val cache = diskCache ?: return@withContext null
        val snapshot = try {
            cache.openSnapshot(key)
        } catch (_: IOException) {
            return@withContext null
        } catch (_: RuntimeException) {
            return@withContext null
        } ?: return@withContext null
        try {
            val file = snapshot.data.toFile()
            if (file.length() <= 0L) return@withContext null
            // Decode directly to a hardware buffer on device to skip the software-to-GPU upload;
            // cached bitmaps are read-only at this point so pixel mutability is unnecessary.
            // Fall back to BitmapFactory if hardware decoding fails (e.g., Robolectric/unsupported formats).
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
                    decoder.isMutableRequired = false
                }
            } catch (_: Throwable) {
                val decodeOptions = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inScaled = false
                }
                BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } finally {
            try {
                snapshot.close()
            } catch (_: RuntimeException) {
                // Already closing a best-effort cache entry.
            }
        }
    }

    /**
     * Compresses and commits the thumbnail on a bounded IO lane so the fetch result is returned to
     * the main thread immediately; failed writes are rolled back with [DiskCache.Editor.abort].
     * When both disk lanes are busy the cache write is dropped on purpose instead of queuing
     * decoded bitmaps behind a fast fling.
     */
    private fun writeThumbnailToDiskCache(key: String, bitmap: Bitmap) {
        val cache = diskCache ?: return
        if (!diskWriteSemaphore.tryAcquire()) return
        diskWriteScope.launch {
            try {
                // Hardware bitmaps cannot be compressed, so fall back to a software copy for the write.
                val compressible = if (bitmap.config == Bitmap.Config.HARDWARE) {
                    try {
                        bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    } catch (_: RuntimeException) {
                        null
                    }
                } else {
                    bitmap
                } ?: return@launch

                val editor = try {
                    cache.openEditor(key)
                } catch (_: IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                } ?: run {
                    if (compressible !== bitmap) compressible.recycle()
                    return@launch
                }
                var committed = false
                try {
                    val written = FileOutputStream(editor.data.toFile()).use { out ->
                        compressible.compress(THUMBNAIL_COMPRESS_FORMAT, THUMBNAIL_COMPRESS_QUALITY, out)
                    }
                    if (written) {
                        editor.commit()
                        committed = true
                    }
                } catch (_: IOException) {
                    // Fall through to abort so a partially written entry never poisons the cache.
                } catch (_: RuntimeException) {
                    // Corrupt/closed editor or bitmap state; abort below.
                } finally {
                    if (!committed) {
                        try {
                            editor.abort()
                        } catch (_: RuntimeException) {
                            // Editor already closed.
                        }
                    }
                    if (compressible !== bitmap) {
                        compressible.recycle()
                    }
                }
            } finally {
                diskWriteSemaphore.release()
            }
        }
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
                (max(data.width, data.height).toFloat() / min(data.width, data.height).toFloat()) >=
                EXTREME_ASPECT_RATIO

            if (isExtremeAspectImage) {
                val cropped = decodeExtremeAspectCenterCrop(uri, dim, signal)
                if (signal.isCanceled) {
                    cropped?.recycle()
                    return@withContext null
                }
                if (cropped != null) {
                    return@withContext cropped
                }
            }

            // Videos: the system thumbnail is a mid-stream representative
            // frame, which visibly jumps to frame 0 when playback starts.
            // Extract the actual first frame instead and only fall back to
            // the system thumbnail when extraction fails entirely.
            if (data.mediaType == MediaType.VIDEO) {
                val firstFrame = videoFallbackSemaphore.withPermit {
                    if (signal.isCanceled) return@withPermit null
                    extractVideoFirstFrame(uri, dim, signal)
                }
                if (signal.isCanceled) {
                    firstFrame?.recycle()
                    return@withContext null
                }
                if (firstFrame != null) {
                    return@withContext firstFrame
                }
            }

            val osThumb = try {
                context.contentResolver.loadThumbnail(uri, Size(dim, dim), signal)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: RuntimeException) {
                null
            }
            if (signal.isCanceled) {
                osThumb?.recycle()
                return@withContext null
            }
            if (osThumb != null) {
                return@withContext osThumb
            }

            if (data.mediaType == MediaType.VIDEO) {
                null
            } else {
                finishDecodedBitmapOrRecycle(decodeImageFallback(uri, dim, signal), signal)
            }
        } finally {
            handle.dispose()
        }
    }

    /**
     * Extracts the video's actual first frame (time 0) so thumbnails match
     * what playback starts with. Prefers the synchronously scaled decode;
     * falls back to a full-size closest-frame grab scaled down proportionally.
     */
    private fun extractVideoFirstFrame(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val retriever = MediaMetadataRetriever()
        val frame = try {
            retriever.setDataSource(context, uri)
            resolveVideoFirstFrame(
                dim = dim,
                signal = signal,
                decodeScaled = {
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        dim,
                        dim,
                    )
                },
                decodeRaw = {
                    retriever.getFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                    )
                },
            )
        } catch (_: RuntimeException) {
            null
        } catch (_: IOException) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: RuntimeException) {
                // Retriever already released or in an invalid native state.
            }
        }
        return finishDecodedBitmapOrRecycle(frame, signal)
    }

    private fun decodeExtremeAspectCenterCrop(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = try {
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
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        return finishDecodedBitmapOrRecycle(decoded, signal)
    }

    private fun decodeImageFallback(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val srcW = info.size.width.coerceAtLeast(1)
                val srcH = info.size.height.coerceAtLeast(1)
                val minEdge = min(srcW, srcH)
                val maxEdge = max(srcW, srcH)
                if (maxEdge.toFloat() / minEdge.toFloat() >= EXTREME_ASPECT_RATIO) {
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
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        return finishDecodedBitmapOrRecycle(decoded, signal)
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
            diskCache = imageLoader.diskCache,
        )
    }

    private companion object {
        val imageSemaphore = Semaphore(permits = 5)
        val videoFallbackSemaphore = Semaphore(permits = 2)

        /** Caps thumbnail compression writes so a fast fling cannot pile decoded bitmaps on disk IO. */
        val diskWriteSemaphore = Semaphore(permits = 2)

        /**
         * Thumbnails above this aspect ratio (true panoramas / long screenshots) are center-cropped
         * with a software decode; regular 19.5:9–20:9 phone screenshots (~2.16–2.22) stay on the
         * hardware-cached [android.content.ContentResolver.loadThumbnail] path.
         */
        const val EXTREME_ASPECT_RATIO = 2.6f

        const val THUMBNAIL_COMPRESS_QUALITY = 86
        val THUMBNAIL_COMPRESS_FORMAT: Bitmap.CompressFormat = Bitmap.CompressFormat.WEBP_LOSSY

        /** Unstructured IO scope so disk writes never extend the current fetch result latency. */
        val diskWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

internal fun finishDecodedBitmapOrRecycle(bitmap: Bitmap?, signal: CancellationSignal): Bitmap? {
    if (bitmap == null) return null
    if (signal.isCanceled) {
        if (!bitmap.isRecycled) bitmap.recycle()
        return null
    }
    return bitmap
}

internal inline fun resolveVideoFirstFrame(
    dim: Int,
    signal: CancellationSignal,
    decodeScaled: () -> Bitmap?,
    decodeRaw: () -> Bitmap?,
): Bitmap? {
    if (signal.isCanceled) return null
    val scaled = decodeScaled()
    if (scaled != null) {
        return finishDecodedBitmapOrRecycle(scaled, signal)
    }
    if (signal.isCanceled) return null
    val raw = decodeRaw() ?: return null
    if (signal.isCanceled) {
        if (!raw.isRecycled) raw.recycle()
        return null
    }
    val scaleFactor = dim.toFloat() / max(raw.width, raw.height).toFloat()
    if (scaleFactor >= 1f) {
        return raw
    }
    val scaledW = (raw.width * scaleFactor).roundToInt().coerceAtLeast(1)
    val scaledH = (raw.height * scaleFactor).roundToInt().coerceAtLeast(1)
    val scaledDown = raw.scale(scaledW, scaledH)
    if (scaledDown !== raw && !raw.isRecycled) {
        raw.recycle()
    }
    return finishDecodedBitmapOrRecycle(scaledDown, signal)
}
