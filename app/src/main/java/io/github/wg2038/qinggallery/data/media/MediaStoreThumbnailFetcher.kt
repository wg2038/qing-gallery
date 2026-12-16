package io.github.wg2038.qinggallery.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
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
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.size.pxOrElse
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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

const val GRID_THUMBNAIL_TARGET_PX = 440
const val COMPACT_THUMBNAIL_TARGET_PX = 280
const val ALBUM_COVER_TARGET_PX = GRID_THUMBNAIL_TARGET_PX
const val PLACES_COVER_TARGET_PX = 240

private val PLACEHOLDER_TARGET_PX_CANDIDATES = intArrayOf(
    GRID_THUMBNAIL_TARGET_PX,
    COMPACT_THUMBNAIL_TARGET_PX,
    PLACES_COVER_TARGET_PX,
)

/**
 * Single source of truth for thumbnail memory/disk keys across the grid,
 * album covers, and viewer placeholders. Image keys carry the `v3` version
 * marker so legacy long-edge-capped thumbnails in disk cache are bypassed after
 * switching to short-edge-aligned decoding; video keys carry `f1`.
 */
fun mediaThumbnailCacheKey(
    mediaId: Long,
    dateModifiedSeconds: Long,
    targetPx: Int,
    mediaType: MediaType,
): String =
    if (mediaType == MediaType.VIDEO) {
        "ms_vthumb_f1_${mediaId}_${dateModifiedSeconds}_$targetPx"
    } else {
        "ms_thumb_v3_${mediaId}_${dateModifiedSeconds}_$targetPx"
    }

/** Resolves the sharpest cached grid/cover thumbnail key currently resident in [memoryCache]. */
fun findCachedThumbnailKey(
    memoryCache: MemoryCache?,
    mediaId: Long,
    dateModifiedSeconds: Long,
    mediaType: MediaType,
): String? {
    if (memoryCache == null) return null
    for (targetPx in PLACEHOLDER_TARGET_PX_CANDIDATES) {
        val candidate = mediaThumbnailCacheKey(mediaId, dateModifiedSeconds, targetPx, mediaType)
        if (memoryCache[MemoryCache.Key(candidate)] != null) {
            return candidate
        }
    }
    return null
}

/**
 * High-throughput Coil 3 [Fetcher] for gallery thumbnails with cancellation propagation,
 * bounded concurrency semaphores, fling-scroll throttling, and an explicitly managed disk cache
 * (decoded [coil3.fetch.ImageFetchResult]s bypass Coil's own one).
 *
 * Images are decoded directly from the primary stream via [ImageDecoder] (falling back to
 * [android.content.ContentResolver.loadThumbnail] only for unsupported formats) so cropped/edited
 * photos never display mismatched embedded EXIF thumbnails.
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: MediaThumbnailModel,
    private val options: Options,
    private val throttleController: ScrollThrottleController,
    private val diskCache: DiskCache?,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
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
        val coalesceKey = resolveThumbnailCoalesceKey(
            contentUri = data.contentUri,
            dateModifiedSeconds = data.dateModifiedSeconds,
            mediaType = data.mediaType,
            dim = dim,
        )

        var createdEntry = false
        val entry = inFlightRequests[coalesceKey] ?: run {
            val candidate = InFlightRequest()
            val existing = inFlightRequests.putIfAbsent(coalesceKey, candidate)
            if (existing == null) {
                createdEntry = true
                candidate
            } else {
                existing
            }
        }
        entry.waiters.incrementAndGet()
        if (createdEntry) {
            entry.job = sharedFetchScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val shared = loadSharedThumbnail(
                        uri = uri,
                        dim = dim,
                        diskKey = diskKey,
                        canReadDisk = canReadDisk,
                        canWriteDisk = canWriteDisk,
                    )
                    entry.deferred.complete(shared)
                } catch (ce: CancellationException) {
                    entry.deferred.complete(null)
                    throw ce
                } catch (_: Throwable) {
                    entry.deferred.complete(null)
                } finally {
                    inFlightRequests.remove(coalesceKey, entry)
                }
            }
        }
        try {
            val shared = entry.deferred.await() ?: return null
            val bitmap = shared.bitmap
            if (bitmap.isRecycled) return null
            // Each Coil request gets its own Image wrapper around the immutable decoded bitmap.
            return ImageFetchResult(
                image = bitmap.asImage(),
                isSampled = true,
                dataSource = shared.dataSource,
            )
        } finally {
            if (entry.waiters.decrementAndGet() == 0) {
                if (inFlightRequests.remove(coalesceKey, entry)) {
                    entry.job?.cancel()
                }
            }
        }
    }

    private suspend fun loadSharedThumbnail(
        uri: Uri,
        dim: Int,
        diskKey: String?,
        canReadDisk: Boolean,
        canWriteDisk: Boolean,
    ): SharedThumbnail? {
        // Warm disk reads must never wait behind fling throttling: only the slow decode path is
        // debounced, so already-cached thumbnails appear immediately while scrolling.
        if (canReadDisk) {
            readThumbnailFromDiskCache(diskKey!!)?.let { cached ->
                return SharedThumbnail(bitmap = cached, dataSource = DataSource.DISK)
            }
        }

        val delayMs = throttleController.currentDelayMillis()
        if (delayMs > 0L) {
            delay(delayMs)
        }

        val bitmap = imageSemaphore.withPermit {
            loadSystemThumbnailWithFallback(uri, dim)
        } ?: return null

        if (canWriteDisk) {
            writeThumbnailToDiskCache(diskKey!!, bitmap)
        }

        return SharedThumbnail(bitmap = bitmap, dataSource = DataSource.DISK)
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
     * Enqueues a decoded thumbnail onto a bounded IO channel so grid decode latency never waits on
     * disk serialization, while retaining recent bursts under fast flings instead of dropping
     * writes whenever two lanes are occupied.
     */
    private fun writeThumbnailToDiskCache(key: String, bitmap: Bitmap) {
        val cache = diskCache ?: return
        if (bitmap.isRecycled) return
        diskWriteChannel.trySend(DiskWriteRequest(key = key, diskCache = cache, bitmap = bitmap))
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
            } else if (data.mediaType == MediaType.IMAGE) {
                // Decode directly from the primary image stream via ImageDecoder so cropped,
                // digitally zoomed, or lens-corrected JPEG files never surface a wider/blurred
                // embedded IFD1 EXIF thumbnail. Falls back to loadThumbnail only when ImageDecoder
                // cannot handle the format (e.g., certain RAW files).
                val primary = decodeImageFallback(uri, dim, signal)
                if (signal.isCanceled) {
                    primary?.recycle()
                    return@withContext null
                }
                if (primary != null) {
                    return@withContext primary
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
            finishDecodedBitmapOrRecycle(osThumb, signal)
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
        val scaledBox = resolveVideoScaledDecodeBox(
            dim = dim,
            srcWidth = data.width,
            srcHeight = data.height,
            extremeAspectRatio = EXTREME_ASPECT_RATIO,
        )
        val frame = try {
            retriever.setDataSource(context, uri)
            resolveVideoFirstFrame(
                dim = dim,
                signal = signal,
                decodeScaled = {
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        scaledBox,
                        scaledBox,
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

    /**
     * Decodes a grid thumbnail directly from the primary image stream via [ImageDecoder] rather
     * than EXIF IFD1 thumbnails, honoring [signal]. Prefers the hardware allocator so decode and
     * display upload stay off the CPU path, falling back to software when a format cannot decode
     * into a hardware bitmap. Disk persistence still copies hardware bitmaps on its own worker.
     */
    private fun decodeImageFallback(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
    ): Bitmap? {
        if (signal.isCanceled) return null
        val hardware = decodePrimaryImage(
            uri = uri,
            dim = dim,
            signal = signal,
            allocator = ImageDecoder.ALLOCATOR_HARDWARE,
        )
        if (signal.isCanceled) {
            hardware?.recycle()
            return null
        }
        val decoded = hardware ?: decodePrimaryImage(
            uri = uri,
            dim = dim,
            signal = signal,
            allocator = ImageDecoder.ALLOCATOR_SOFTWARE,
        )
        return finishDecodedBitmapOrRecycle(decoded, signal)
    }

    private fun decodePrimaryImage(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
        allocator: Int,
    ): Bitmap? = try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            if (signal.isCanceled) throw OperationCanceledException()
            decoder.allocator = allocator
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            when (
                val plan = resolvePrimaryImageDecodePlan(
                    srcWidth = info.size.width,
                    srcHeight = info.size.height,
                    dim = dim,
                    extremeAspectRatio = EXTREME_ASPECT_RATIO,
                )
            ) {
                PrimaryImageDecodePlan.Original -> Unit
                is PrimaryImageDecodePlan.SampleSize -> {
                    decoder.setTargetSampleSize(plan.sampleSize)
                }
                is PrimaryImageDecodePlan.TargetSize -> {
                    decoder.setTargetSize(plan.width, plan.height)
                    plan.crop?.let { decoder.crop = it }
                }
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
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

    private data class DiskWriteRequest(
        val key: String,
        val diskCache: DiskCache,
        val bitmap: Bitmap,
    )

    private data class SharedThumbnail(
        val bitmap: Bitmap,
        val dataSource: DataSource,
    )

    private class InFlightRequest {
        val deferred = CompletableDeferred<SharedThumbnail?>()
        val waiters = AtomicInteger(0)
        var job: Job? = null
    }

    private companion object {
        /**
         * Coalesces concurrent requests for the same media/size so a thumbnail is only read from
         * disk or decoded once, regardless of which grid/card composition asks for it first.
         */
        val inFlightRequests = ConcurrentHashMap<String, InFlightRequest>()
        val sharedFetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val imageSemaphore = Semaphore(
            permits = Runtime.getRuntime().availableProcessors().coerceIn(4, 6),
        )
        val videoFallbackSemaphore = Semaphore(permits = 2)

        private const val DISK_WRITE_QUEUE_CAPACITY = 64
        private const val DISK_WRITE_WORKERS = 3

        /**
         * Thumbnails above this aspect ratio (true panoramas / long screenshots) are center-cropped
         * during [ImageDecoder] downsampling; regular 19.5:9–20:9 phone screenshots (~2.16–2.22)
         * preserve their full aspect ratio.
         */
        const val EXTREME_ASPECT_RATIO = 2.6f

        /** Unstructured IO scope + bounded buffer so queued disk writes never stall callers or leak bitmaps. */
        val diskWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val diskWriteChannel = Channel<DiskWriteRequest>(
            capacity = DISK_WRITE_QUEUE_CAPACITY,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

        init {
            repeat(DISK_WRITE_WORKERS) {
                diskWriteScope.launch {
                    for (request in diskWriteChannel) {
                        persistThumbnailToDiskCache(request)
                    }
                }
            }
        }

        private fun persistThumbnailToDiskCache(request: DiskWriteRequest) {
            val sourceBitmap = request.bitmap
            if (sourceBitmap.isRecycled) return
            // Hardware bitmaps cannot be compressed directly; copy only on the consuming worker
            // and recycle that temporary copy so dropped queue items never leak or touch Coil's bitmap.
            val compressible = if (sourceBitmap.config == Bitmap.Config.HARDWARE) {
                try {
                    sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
                } catch (_: RuntimeException) {
                    null
                }
            } else {
                sourceBitmap
            } ?: return

            var committed = false
            var editor: DiskCache.Editor? = null
            try {
                if (compressible.isRecycled) return
                val (format, quality) = resolveThumbnailCompressSpec(compressible)
                editor = try {
                    request.diskCache.openEditor(request.key)
                } catch (_: IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                } ?: return
                val written = FileOutputStream(editor.data.toFile()).use { out ->
                    compressible.compress(format, quality, out)
                }
                if (written) {
                    editor.commit()
                    committed = true
                }
            } catch (_: IOException) {
                // Fall through to abort so a partially written entry never poisons the cache.
            } catch (_: RuntimeException) {
                // Corrupt/closed editor or recycled bitmap state; abort below.
            } finally {
                if (!committed && editor != null) {
                    try {
                        editor.abort()
                    } catch (_: RuntimeException) {
                        // Editor already closed.
                    }
                }
                if (compressible !== sourceBitmap && !compressible.isRecycled) {
                    compressible.recycle()
                }
            }
        }
    }
}

internal fun resolveThumbnailCoalesceKey(
    contentUri: String,
    dateModifiedSeconds: Long,
    mediaType: MediaType,
    dim: Int,
): String = "${mediaType.name}:$contentUri:$dateModifiedSeconds:$dim"

internal const val THUMBNAIL_JPEG_QUALITY = 90
internal const val THUMBNAIL_WEBP_QUALITY = 90

/**
 * Selects JPEG (fast libjpeg-turbo SIMD path) for opaque bitmaps and lossless-alpha WebP when
 * transparency is present.
 */
internal fun resolveThumbnailCompressSpec(bitmap: Bitmap): Pair<Bitmap.CompressFormat, Int> =
    if (bitmap.hasAlpha()) {
        Bitmap.CompressFormat.WEBP_LOSSY to THUMBNAIL_WEBP_QUALITY
    } else {
        Bitmap.CompressFormat.JPEG to THUMBNAIL_JPEG_QUALITY
    }

internal sealed interface PrimaryImageDecodePlan {
    data object Original : PrimaryImageDecodePlan
    data class SampleSize(val sampleSize: Int) : PrimaryImageDecodePlan
    data class TargetSize(val width: Int, val height: Int, val crop: Rect? = null) : PrimaryImageDecodePlan
}

/**
 * Picks the fastest [ImageDecoder] downsampling strategy for [srcWidth]x[srcHeight] toward [dim]:
 * extreme aspect ratios center-crop to square, regular high-res images prefer power-of-two DCT
 * [PrimaryImageDecodePlan.SampleSize] (`1/2/4/8`), and oversized multi-megapixel inputs fall
 * back to [PrimaryImageDecodePlan.TargetSize] when `maxEdge / sampleSize > dim * 2`.
 */
internal fun resolvePrimaryImageDecodePlan(
    srcWidth: Int,
    srcHeight: Int,
    dim: Int,
    extremeAspectRatio: Float = 2.6f,
): PrimaryImageDecodePlan {
    val safeW = srcWidth.coerceAtLeast(1)
    val safeH = srcHeight.coerceAtLeast(1)
    val minEdge = min(safeW, safeH)
    val maxEdge = max(safeW, safeH)

    if (maxEdge.toFloat() / minEdge.toFloat() >= extremeAspectRatio) {
        val targetShort = min(dim, minEdge).coerceAtLeast(1)
        val scale = targetShort.toFloat() / minEdge.toFloat()
        val scaledW = (safeW * scale).roundToInt().coerceAtLeast(targetShort)
        val scaledH = (safeH * scale).roundToInt().coerceAtLeast(targetShort)
        val cropSize = min(scaledW, scaledH).coerceAtLeast(1)
        val left = ((scaledW - cropSize) / 2).coerceAtLeast(0)
        val top = ((scaledH - cropSize) / 2).coerceAtLeast(0)
        return PrimaryImageDecodePlan.TargetSize(
            width = scaledW,
            height = scaledH,
            crop = Rect(left, top, left + cropSize, top + cropSize),
        )
    }

    if (minEdge <= dim) {
        return PrimaryImageDecodePlan.Original
    }

    val rawSample = (minEdge / dim).coerceAtLeast(1)
    val sampleSize = Integer.highestOneBit(rawSample).coerceIn(1, 8)
    if (sampleSize > 1 && maxEdge / sampleSize <= dim * 2) {
        return PrimaryImageDecodePlan.SampleSize(sampleSize)
    }

    // Align the short edge to `dim` so tall screenshots and 16:9 images keep crisp horizontal
    // pixels inside 1:1 `ContentScale.Crop` tiles without cropping out their full aspect ratio.
    val scale = dim.toFloat() / minEdge.toFloat()
    return PrimaryImageDecodePlan.TargetSize(
        width = (safeW * scale).roundToInt().coerceAtLeast(1),
        height = (safeH * scale).roundToInt().coerceAtLeast(1),
    )
}

internal fun finishDecodedBitmapOrRecycle(bitmap: Bitmap?, signal: CancellationSignal): Bitmap? {
    if (bitmap == null) return null
    if (signal.isCanceled) {
        if (!bitmap.isRecycled) bitmap.recycle()
        return null
    }
    return bitmap
}

internal fun resolveVideoScaledDecodeBox(
    dim: Int,
    srcWidth: Int,
    srcHeight: Int,
    extremeAspectRatio: Float = 2.6f,
): Int {
    if (srcWidth <= 0 || srcHeight <= 0) return dim
    val minEdge = min(srcWidth, srcHeight)
    val maxEdge = max(srcWidth, srcHeight)
    val aspect = (maxEdge.toFloat() / minEdge.toFloat()).coerceIn(1f, extremeAspectRatio)
    return (dim * aspect).roundToInt().coerceAtLeast(dim)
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
    val minEdge = min(raw.width, raw.height).coerceAtLeast(1)
    val maxEdge = max(raw.width, raw.height).coerceAtLeast(1)
    val cappedLongScale = (dim * 2.6f) / maxEdge.toFloat()
    val scaleFactor = min(dim.toFloat() / minEdge.toFloat(), cappedLongScale)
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
