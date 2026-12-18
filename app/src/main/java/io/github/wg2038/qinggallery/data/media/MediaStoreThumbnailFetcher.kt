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
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.size.pxOrElse
import io.github.wg2038.qinggallery.domain.model.MediaType
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/** Request urgency used to keep visible tiles ahead of prefetch and background warm-up work. */
enum class ThumbnailRequestPriority(val rank: Int) {
    VISIBLE(0),
    PREFETCH(1),
    BACKGROUND(2),
}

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
    val priority: ThumbnailRequestPriority = ThumbnailRequestPriority.VISIBLE,
    val cacheTier: ThumbnailCacheTier = ThumbnailCacheTier.DEFAULT,
)

class MediaThumbnailKeyer : Keyer<MediaThumbnailModel> {
    override fun key(data: MediaThumbnailModel, options: Options): String =
        mediaThumbnailCacheKey(
            data.mediaId,
            data.dateModifiedSeconds,
            data.targetPx,
            data.mediaType,
            data.cacheTier,
        )
}

const val GRID_THUMBNAIL_TARGET_PX = 440
const val COMPACT_THUMBNAIL_TARGET_PX = 280
const val ALBUM_COVER_TARGET_PX = GRID_THUMBNAIL_TARGET_PX
const val PLACES_COVER_TARGET_PX = 240
const val CANONICAL_THUMBNAIL_TARGET_PX = GRID_THUMBNAIL_TARGET_PX

/**
 * Full-width Moments magazine covers get their own high-resolution request tier and disk master
 * namespace so sharpening them never changes the shared 440px grid cache or decode budget.
 */
const val MOMENTS_STORY_TARGET_PX = 1080

enum class ThumbnailCacheTier(val maxRequestPx: Int) {
    DEFAULT(maxRequestPx = 720),
    MOMENTS_STORY(maxRequestPx = MOMENTS_STORY_TARGET_PX),
}

internal fun clampThumbnailRequestDim(rawDim: Int, cacheTier: ThumbnailCacheTier): Int =
    rawDim.coerceIn(128, cacheTier.maxRequestPx)

private val PLACEHOLDER_TARGET_PX_CANDIDATES = intArrayOf(
    GRID_THUMBNAIL_TARGET_PX,
    COMPACT_THUMBNAIL_TARGET_PX,
    PLACES_COVER_TARGET_PX,
)

/**
 * Single source of truth for thumbnail memory cache keys. Keys carry the `v4` version marker so
 * stale decoded entries from the old per-size lossy pipeline are bypassed.
 */
fun mediaThumbnailCacheKey(
    mediaId: Long,
    dateModifiedSeconds: Long,
    targetPx: Int,
    mediaType: MediaType,
    cacheTier: ThumbnailCacheTier = ThumbnailCacheTier.DEFAULT,
): String {
    val tierSuffix = if (cacheTier == ThumbnailCacheTier.MOMENTS_STORY) "_moments" else ""
    return if (mediaType == MediaType.VIDEO) {
        "ms_vthumb_f2_${mediaId}_${dateModifiedSeconds}_$targetPx$tierSuffix"
    } else {
        "ms_thumb_v4_${mediaId}_${dateModifiedSeconds}_$targetPx$tierSuffix"
    }
}

/**
 * Canonical durable-cache key for a media item: one lossless master per media/size-independent
 * entry, shared by every display size so 440px, 280px and 240px grids never decode the source
 * multiple times.
 */
fun mediaThumbnailDiskCacheKey(
    mediaId: Long,
    dateModifiedSeconds: Long,
    mediaType: MediaType,
    cacheTier: ThumbnailCacheTier = ThumbnailCacheTier.DEFAULT,
): String = when (cacheTier) {
    ThumbnailCacheTier.DEFAULT -> if (mediaType == MediaType.VIDEO) {
        "ms_vthumb_master_f2_${mediaId}_${dateModifiedSeconds}"
    } else {
        "ms_thumb_master_v4_${mediaId}_${dateModifiedSeconds}"
    }
    ThumbnailCacheTier.MOMENTS_STORY -> if (mediaType == MediaType.VIDEO) {
        "ms_moments_vcover_master_v1_${mediaId}_${dateModifiedSeconds}"
    } else {
        "ms_moments_cover_master_v1_${mediaId}_${dateModifiedSeconds}"
    }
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
 * priority-separated decode lanes, canonical high-quality lossy master persistence, and fling throttling.
 *
 * A cold cache miss decodes the primary image once at the canonical 440px master size (never a
 * degraded embedded EXIF preview), persists it as high-quality lossy WebP, and returns a downscaled view for
 * smaller tiles. Subsequent requests of any display size read that master directly from the
 * durable store and decode only the requested output dimensions.
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: MediaThumbnailModel,
    private val options: Options,
    private val throttleController: ScrollThrottleController,
    private val diskStore: ThumbnailDiskStore?,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val reqW = options.size.width.pxOrElse { data.targetPx }
        val reqH = options.size.height.pxOrElse { data.targetPx }
        val requestedDim = clampThumbnailRequestDim(max(reqW, reqH), data.cacheTier)
        val masterDim = max(CANONICAL_THUMBNAIL_TARGET_PX, requestedDim)
        val uri = data.contentUri.toUri()
        val storeKey = diskStore?.let {
            mediaThumbnailDiskCacheKey(
                mediaId = data.mediaId,
                dateModifiedSeconds = data.dateModifiedSeconds,
                mediaType = data.mediaType,
                cacheTier = data.cacheTier,
            )
        }
        val canReadDisk = diskStore != null &&
            !storeKey.isNullOrEmpty() &&
            options.diskCachePolicy.readEnabled
        val canWriteDisk = diskStore != null &&
            !storeKey.isNullOrEmpty() &&
            options.diskCachePolicy.writeEnabled
        val coalesceKey = resolveThumbnailCoalesceKey(
            contentUri = data.contentUri,
            dateModifiedSeconds = data.dateModifiedSeconds,
            mediaType = data.mediaType,
            dim = requestedDim,
        )

        val acquisition = inFlightRequests.acquire(coalesceKey, data.priority)
        val entry = acquisition.entry
        val isVisible = data.priority == ThumbnailRequestPriority.VISIBLE
        if (isVisible) {
            activeVisibleRequests.incrementAndGet()
        }
        try {
            if (acquisition.created) {
                val job = try {
                    sharedFetchScope.launch(start = CoroutineStart.LAZY) {
                        try {
                            val shared = loadSharedThumbnail(
                                uri = uri,
                                requestedDim = requestedDim,
                                masterDim = masterDim,
                                diskStore = diskStore,
                                storeKey = storeKey,
                                canReadDisk = canReadDisk,
                                canWriteDisk = canWriteDisk,
                                entry = entry,
                            )
                            entry.deferred.complete(shared)
                        } catch (ce: CancellationException) {
                            entry.deferred.complete(null)
                            throw ce
                        } catch (_: Throwable) {
                            entry.deferred.complete(null)
                        }
                    }
                } catch (t: Throwable) {
                    entry.deferred.complete(null)
                    throw t
                }
                entry.job = job
                job.start()
            }
            val shared = entry.deferred.await() ?: return null
            val bitmap = shared.bitmap
            if (bitmap.isRecycled) return null
            return ImageFetchResult(
                image = bitmap.asImage(),
                isSampled = true,
                dataSource = shared.dataSource,
            )
        } finally {
            if (isVisible) {
                activeVisibleRequests.decrementAndGet()
            }
            if (inFlightRequests.release(coalesceKey, entry)) {
                entry.job?.cancel()
            }
        }
    }

    private suspend fun loadSharedThumbnail(
        uri: Uri,
        requestedDim: Int,
        masterDim: Int,
        diskStore: ThumbnailDiskStore?,
        storeKey: String?,
        canReadDisk: Boolean,
        canWriteDisk: Boolean,
        entry: InFlightRequest,
    ): SharedThumbnail? {
        if (canReadDisk && diskStore != null && storeKey != null) {
            readThumbnailFromDiskCache(diskStore, storeKey, requestedDim)?.let { cached ->
                return SharedThumbnail(bitmap = cached, dataSource = DataSource.DISK)
            }
        }

        val delayMs = throttleController.currentDelayMillis()
        if (delayMs > 0L) {
            delay(delayMs)
        }
        // Background warm-up yields entirely while visible thumbnails or scrolling are active.
        while (
            entry.currentPriority() == ThumbnailRequestPriority.BACKGROUND &&
            (activeVisibleRequests.get() > 0 || throttleController.isScrolling())
        ) {
            delay(BACKGROUND_RETRY_DELAY_MS)
        }

        val preferSoftwareDecode = canWriteDisk || requestedDim < masterDim
        val decodedRaw = decodeWithPriority(entry) {
            loadSystemThumbnailWithFallback(uri, masterDim, preferSoftwareDecode)
        } ?: return null
        val decoded = if (
            data.cacheTier == ThumbnailCacheTier.MOMENTS_STORY &&
            min(decodedRaw.width, decodedRaw.height) > masterDim
        ) {
            val downscaled = scaleBitmapForRequest(decodedRaw, masterDim)
            if (downscaled != null) {
                if (!decodedRaw.isRecycled) decodedRaw.recycle()
                downscaled
            } else {
                decodedRaw
            }
        } else {
            decodedRaw
        }

        val scaled = if (requestedDim < masterDim) {
            scaleBitmapForRequest(decoded, requestedDim)
        } else {
            null
        }
        val output = scaled ?: decoded
        val masterForWrite = if (scaled != null) decoded else null

        if (canWriteDisk && diskStore != null && storeKey != null) {
            if (masterForWrite != null) {
                enqueueThumbnailDiskWrite(
                    key = storeKey,
                    bitmap = masterForWrite,
                    store = diskStore,
                    recycleAfterWrite = true,
                )
            } else {
                enqueueThumbnailDiskWrite(
                    key = storeKey,
                    bitmap = decoded,
                    store = diskStore,
                    recycleAfterWrite = false,
                )
            }
        } else if (masterForWrite != null) {
            if (!masterForWrite.isRecycled) masterForWrite.recycle()
        }

        return SharedThumbnail(bitmap = output, dataSource = DataSource.DISK)
    }

    private suspend fun decodeWithPriority(
        entry: InFlightRequest,
        block: suspend () -> Bitmap?,
    ): Bitmap? = when (entry.currentPriority()) {
        ThumbnailRequestPriority.VISIBLE -> visibleDecodeSemaphore.withPermit { block() }
        ThumbnailRequestPriority.PREFETCH -> prefetchDecodeSemaphore.withPermit { block() }
        ThumbnailRequestPriority.BACKGROUND -> backgroundDecodeSemaphore.withPermit { block() }
    }

    private fun scaleBitmapForRequest(source: Bitmap, targetDim: Int): Bitmap? {
        val (targetW, targetH) = resolveScaledThumbnailDecodeSize(
            sourceWidth = source.width,
            sourceHeight = source.height,
            targetDim = targetDim,
        )
        if (targetW == source.width && targetH == source.height) return null
        val software = if (source.config == Bitmap.Config.HARDWARE) {
            try {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } catch (_: RuntimeException) {
                null
            }
        } else {
            source
        } ?: return null
        return try {
            software.scale(targetW, targetH, filter = true)
        } catch (_: RuntimeException) {
            null
        } finally {
            if (software !== source && !software.isRecycled) {
                software.recycle()
            }
        }
    }

    /**
     * Decodes the durable master directly from its file to [requestedDim] so cached reads never
     * copy the WebP through a JVM byte array or allocate the full 440px master first. Falls back
     * to BitmapFactory for unsupported decoders (e.g. Robolectric native tests).
     */
    private suspend fun readThumbnailFromDiskCache(
        store: ThumbnailDiskStore,
        key: String,
        requestedDim: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        store.readFile(key) { file -> decodeCachedThumbnail(file, requestedDim) }
    }

    private fun decodeCachedThumbnail(file: File, requestedDim: Int): Bitmap? {
        decodeCachedBitmap(file, requestedDim, ImageDecoder.ALLOCATOR_HARDWARE)?.let { return it }
        decodeCachedBitmap(file, requestedDim, ImageDecoder.ALLOCATOR_SOFTWARE)?.let { return it }
        return decodeCachedWithBitmapFactory(file, requestedDim)
    }

    private fun decodeCachedBitmap(
        file: File,
        requestedDim: Int,
        allocator: Int,
    ): Bitmap? = try {
        val source = ImageDecoder.createSource(file)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = allocator
            decoder.isMutableRequired = false
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            val (targetW, targetH) = resolveScaledThumbnailDecodeSize(
                sourceWidth = info.size.width,
                sourceHeight = info.size.height,
                targetDim = requestedDim,
            )
            if (targetW != info.size.width || targetH != info.size.height) {
                decoder.setTargetSize(targetW, targetH)
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun decodeCachedWithBitmapFactory(file: File, requestedDim: Int): Bitmap? {
        val decodeOptions = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val decoded = try {
            BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
        } catch (_: RuntimeException) {
            null
        } ?: return null
        val (targetW, targetH) = resolveScaledThumbnailDecodeSize(
            sourceWidth = decoded.width,
            sourceHeight = decoded.height,
            targetDim = requestedDim,
        )
        if (targetW == decoded.width && targetH == decoded.height) return decoded
        return try {
            val scaled = decoded.scale(targetW, targetH, filter = true)
            if (scaled !== decoded && !decoded.isRecycled) decoded.recycle()
            scaled
        } catch (_: RuntimeException) {
            if (!decoded.isRecycled) decoded.recycle()
            null
        }
    }

    private fun enqueueThumbnailDiskWrite(
        key: String,
        bitmap: Bitmap,
        store: ThumbnailDiskStore,
        recycleAfterWrite: Boolean,
    ) {
        val request = DiskWriteRequest(
            key = key,
            bitmap = bitmap,
            store = store,
            recycleAfterWrite = recycleAfterWrite,
        )
        val result = diskWriteChannel.trySend(request)
        if (result.isFailure && recycleAfterWrite && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    private suspend fun loadSystemThumbnailWithFallback(
        uri: Uri,
        dim: Int,
        preferSoftwareDecode: Boolean,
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
                val primary = decodeImageFallback(uri, dim, signal, preferSoftwareDecode)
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
     * than EXIF IFD1 thumbnails, honoring [signal]. When the result must be scaled or written to
     * disk it decodes directly in software once to avoid a costly hardware-to-ARGB copy; otherwise
     * it prefers the hardware allocator so decode and display upload stay off the CPU path and
     * falls back to software when a format cannot decode into a hardware bitmap.
     */
    private fun decodeImageFallback(
        uri: Uri,
        dim: Int,
        signal: CancellationSignal,
        preferSoftwareDecode: Boolean,
    ): Bitmap? {
        if (signal.isCanceled) return null
        if (preferSoftwareDecode) {
            val software = decodePrimaryImage(
                uri = uri,
                dim = dim,
                signal = signal,
                allocator = ImageDecoder.ALLOCATOR_SOFTWARE,
            )
            return finishDecodedBitmapOrRecycle(software, signal)
        }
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
        private val diskStore: ThumbnailDiskStore? = null,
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
            diskStore = diskStore,
        )
    }

    private data class DiskWriteRequest(
        val key: String,
        val bitmap: Bitmap,
        val store: ThumbnailDiskStore,
        val recycleAfterWrite: Boolean,
    )

    internal data class SharedThumbnail(
        val bitmap: Bitmap,
        val dataSource: DataSource,
    )

    internal class InFlightRequest(initialPriority: ThumbnailRequestPriority) {
        val deferred = CompletableDeferred<SharedThumbnail?>()
        val waiters = AtomicInteger(0)
        private val priorityRank = AtomicInteger(initialPriority.rank)
        @Volatile
        var job: Job? = null

        fun promote(priority: ThumbnailRequestPriority) {
            priorityRank.updateAndGet { current -> minOf(current, priority.rank) }
        }

        fun currentPriority(): ThumbnailRequestPriority = when (priorityRank.get()) {
            ThumbnailRequestPriority.VISIBLE.rank -> ThumbnailRequestPriority.VISIBLE
            ThumbnailRequestPriority.PREFETCH.rank -> ThumbnailRequestPriority.PREFETCH
            else -> ThumbnailRequestPriority.BACKGROUND
        }
    }

    internal data class InFlightAcquisition(
        val entry: InFlightRequest,
        val created: Boolean,
    )

    internal class InFlightRequestRegistry {
        private val requests = ConcurrentHashMap<String, InFlightRequest>()

        fun acquire(key: String, priority: ThumbnailRequestPriority): InFlightAcquisition {
            var created = false
            val entry = requests.compute(key) { _, existing ->
                val target = existing ?: InFlightRequest(priority).also { created = true }
                target.promote(priority)
                target.waiters.incrementAndGet()
                target
            } ?: error("In-flight request compute returned null")
            return InFlightAcquisition(entry = entry, created = created)
        }

        fun release(key: String, entry: InFlightRequest): Boolean {
            var shouldCancel = false
            requests.computeIfPresent(key) { _, current ->
                if (current !== entry) {
                    return@computeIfPresent current
                }
                val remaining = current.waiters.decrementAndGet()
                if (remaining <= 0) {
                    shouldCancel = true
                    null
                } else {
                    current
                }
            }
            return shouldCancel
        }

        internal fun size(): Int = requests.size
    }

    internal companion object {
        /**
         * Coalesces concurrent requests for the same media/size so a thumbnail is only read from
         * disk or decoded once, regardless of which grid/card composition asks for it first.
         */
        private val inFlightRequests = InFlightRequestRegistry()
        private val sharedFetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val availableProcessors: Int = Runtime.getRuntime().availableProcessors()
        private val visibleDecodeSemaphore = Semaphore(
            permits = availableProcessors.coerceIn(4, 8),
        )
        private val prefetchDecodeSemaphore = Semaphore(
            permits = if (availableProcessors >= 8) 2 else 1,
        )
        private val backgroundDecodeSemaphore = Semaphore(permits = 1)
        private val videoFallbackSemaphore = Semaphore(permits = 2)
        private val activeVisibleRequests = AtomicInteger(0)

        private const val BACKGROUND_RETRY_DELAY_MS = 150L

        internal fun hasVisibleRequests(): Boolean = activeVisibleRequests.get() > 0

        private const val DISK_WRITE_QUEUE_CAPACITY = 128
        private const val DISK_WRITE_WORKERS = 2

        /**
         * Thumbnails above this aspect ratio (true panoramas / long screenshots) are center-cropped
         * during [ImageDecoder] downsampling; regular 19.5:9–20:9 phone screenshots (~2.16–2.22)
         * preserve their full aspect ratio.
         */
        private const val EXTREME_ASPECT_RATIO = 2.6f

        /** Unstructured IO scope + bounded buffer so queued disk writes never stall callers or leak bitmaps. */
        private val diskWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val diskWriteChannel = Channel<DiskWriteRequest>(
            capacity = DISK_WRITE_QUEUE_CAPACITY,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            onUndeliveredElement = { request ->
                if (request.recycleAfterWrite && !request.bitmap.isRecycled) {
                    request.bitmap.recycle()
                }
            },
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
            // Hardware bitmaps cannot be compressed directly; copy only on the consuming worker.
            val compressible = if (sourceBitmap.config == Bitmap.Config.HARDWARE) {
                try {
                    sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
                } catch (_: RuntimeException) {
                    null
                }
            } else {
                sourceBitmap
            }
            try {
                if (compressible != null && !compressible.isRecycled) {
                    request.store.write(request.key, compressible)
                }
            } catch (_: RuntimeException) {
                // Best-effort cache persistence; never touch the visible bitmap.
            } finally {
                if (compressible !== sourceBitmap && compressible != null && !compressible.isRecycled) {
                    compressible.recycle()
                }
                if (request.recycleAfterWrite && !sourceBitmap.isRecycled) {
                    sourceBitmap.recycle()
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

internal const val THUMBNAIL_WEBP_LOSSY_QUALITY = 82

/**
 * Persists every thumbnail as high-quality lossy WebP, keeping the canonical `.webp` cache
 * format while cutting encode time and disk footprint substantially versus lossless WebP.
 */
@Suppress("UNUSED_PARAMETER")
internal fun resolveThumbnailCompressSpec(bitmap: Bitmap): Pair<Bitmap.CompressFormat, Int> =
    Bitmap.CompressFormat.WEBP_LOSSY to THUMBNAIL_WEBP_LOSSY_QUALITY

/**
 * Computes the decode size for a cached canonical master thumbnail: shorter images stay untouched
 * (never upscaled), larger masters are scaled down to [targetDim] on their short edge while
 * preserving aspect ratio so grid tiles keep crisp pixels without decoding more than needed.
 */
internal fun resolveScaledThumbnailDecodeSize(
    sourceWidth: Int,
    sourceHeight: Int,
    targetDim: Int,
): Pair<Int, Int> {
    val safeW = sourceWidth.coerceAtLeast(1)
    val safeH = sourceHeight.coerceAtLeast(1)
    val minEdge = min(safeW, safeH)
    if (targetDim <= 0 || minEdge <= targetDim) return safeW to safeH
    val scale = targetDim.toFloat() / minEdge.toFloat()
    val scaledW = (safeW * scale).roundToInt().coerceIn(1, safeW)
    val scaledH = (safeH * scale).roundToInt().coerceIn(1, safeH)
    return scaledW to scaledH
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
