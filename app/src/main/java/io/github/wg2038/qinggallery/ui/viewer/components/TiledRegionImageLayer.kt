package io.github.wg2038.qinggallery.ui.viewer.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.RegionRequestSpec
import io.github.wg2038.qinggallery.domain.usecase.TileRegionCalculator
import io.github.wg2038.qinggallery.domain.usecase.ViewerTransform
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Single serial lane for every `BitmapRegionDecoder` creation, decode and recycle. */
private val REGION_DECODER_DISPATCHER = Dispatchers.IO.limitedParallelism(1)

private const val TILE_ZOOM_THRESHOLD = 1.35f

/**
 * Delay before the decoder is opened for an active page, so fast paging does not waste IO.
 *
 * Deliberately well past the shared-element entrance (~250ms) and the chrome springs: opening a
 * `BitmapRegionDecoder` parses the full JPEG header and allocates native memory, and landing that on
 * the last frames of the thumbnail-to-viewer expansion is visible as a stutter.
 */
private const val DECODER_PREWARM_DELAY_MS = 700L

/** Coalescing window for pinch-driven decode requests; keeps one decode in flight per gesture. */
private const val TILE_DECODE_THROTTLE_MS = 64L

/** Grace period after leaving the active page before releasing the native `BitmapRegionDecoder`. */
private const val INACTIVE_DECODER_RELEASE_DELAY_MS = 400L

private data class DecodedTileState(
    val spec: RegionRequestSpec,
    val imageBitmap: ImageBitmap,
    val rawBitmap: Bitmap,
)

private data class OpenedRegionDecoder(
    val rotationDegrees: Int,
    val isFlipped: Boolean,
    val width: Int,
    val height: Int,
)

/**
 * Owns one `BitmapRegionDecoder` and serializes decoding against disposal on a single thread.
 *
 * The decoder is native memory: a main-thread `recycle()` racing an IO-thread `decodeRegion()`
 * can crash the process with a use-after-recycle, so both run under the same [Mutex] on
 * [REGION_DECODER_DISPATCHER]. A release request first flips [released] so queued decodes bail out
 * before touching the native handle, then waits its turn to recycle it.
 */
private class SerialRegionDecoder(private val context: Context) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(REGION_DECODER_DISPATCHER + SupervisorJob())

    @Volatile
    private var released = false

    @Volatile
    private var rotationDegrees = 0

    @Volatile
    private var isFlipped = false

    @Volatile
    private var decoder: BitmapRegionDecoder? = null

    suspend fun open(uri: Uri): OpenedRegionDecoder? = mutex.withLock {
        if (released) return@withLock null
        decoder?.let { existing ->
            return@withLock OpenedRegionDecoder(
                rotationDegrees = rotationDegrees,
                isFlipped = isFlipped,
                width = existing.width,
                height = existing.height,
            )
        }

        val resolver = context.contentResolver
        // One stream for the EXIF orientation, one for the decoder. The probe pass with
        // `inJustDecodeBounds` is gone: the region decoder already reports the full image size.
        val (rotation, flipped) = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.rotationDegrees to exif.isFlipped
            } ?: (0 to false)
        }.getOrDefault(0 to false)

        val created = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                BitmapRegionDecoder.newInstance(stream)
            }
        }.getOrNull()

        if (released) {
            try {
                created?.recycle()
            } catch (_: Throwable) {
            }
            return@withLock null
        }
        if (created == null) return@withLock null

        rotationDegrees = rotation
        isFlipped = flipped
        decoder = created
        OpenedRegionDecoder(
            rotationDegrees = rotation,
            isFlipped = flipped,
            width = created.width,
            height = created.height,
        )
    }

    suspend fun decode(
        displayedSpec: RegionRequestSpec,
        rawWidth: Int,
        rawHeight: Int,
        rotationDegrees: Int,
        isFlipped: Boolean,
    ): DecodedTileState? = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (released) return@withLock null
        val activeDecoder = decoder ?: return@withLock null

        val rawSpec = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = displayedSpec,
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            rotationDegrees = rotationDegrees,
            isFlipped = isFlipped,
        )
        if (!rawSpec.isValid) return@withLock null

        val opts = BitmapFactory.Options().apply {
            inSampleSize = rawSpec.sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rect = Rect(rawSpec.left, rawSpec.top, rawSpec.right, rawSpec.bottom)
        val rawBmp = runCatching { activeDecoder.decodeRegion(rect, opts) }.getOrNull()
            ?: return@withLock null

        if (!currentCoroutineContext().isActive) {
            rawBmp.recycle()
            return@withLock null
        }

        val coroutineContext = currentCoroutineContext()
        val orientedBmp = orientAndPrepareTileBitmap(
            rawBmp = rawBmp,
            rotationDegrees = rotationDegrees,
            isFlipped = isFlipped,
            isCoroutineActive = { coroutineContext.isActive },
        ) ?: return@withLock null

        if (!currentCoroutineContext().isActive) {
            if (!orientedBmp.isRecycled) orientedBmp.recycle()
            return@withLock null
        }
        DecodedTileState(
            spec = displayedSpec,
            imageBitmap = orientedBmp.asImageBitmap(),
            rawBitmap = orientedBmp,
        )
    }

    suspend fun closeDecoder() {
        mutex.withLock {
            decoder?.let {
                try {
                    it.recycle()
                } catch (_: Throwable) {
                }
            }
            decoder = null
        }
    }

    fun release() {
        released = true
        scope.launch {
            mutex.withLock {
                decoder?.let {
                    try {
                        it.recycle()
                    } catch (_: Throwable) {
                    }
                }
                decoder = null
            }
        }
    }
}

/**
 * Viewport-driven `BitmapRegionDecoder` overlay rendering sharp high-resolution image tiles
 * when zoomed into large/panoramic images without triggering OOM.
 *
 * The layer stays mounted for as long as its page is active so the native decoder is opened once
 * (pre-warmed in the background) and survives zooming back out. Zoom and pan are supplied as
 * lambdas rather than a `ViewerTransform` snapshot: pinch gestures are read through
 * [snapshotFlow] inside this composable, so a moving gesture no longer recomposes the layer (and
 * restarts its decode coroutines) on every touch frame.
 */
@Composable
fun TiledRegionImageLayer(
    media: MediaItem,
    scaleProvider: () -> Float,
    offsetProvider: () -> Offset,
    viewportWidth: Int,
    viewportHeight: Int,
    modifier: Modifier = Modifier,
    isActivePage: Boolean = true,
) {
    if (media.mediaType != MediaType.IMAGE || media.isAnimatedOrGif || media.isRaw) return
    if (max(media.width, media.height) <= 2048) return
    if (viewportWidth <= 1 || viewportHeight <= 1) return

    val context = LocalContext.current
    val decoderSession = remember(media.id, media.dateModifiedSeconds, media.contentUri, context) {
        SerialRegionDecoder(context)
    }
    val currentScaleProvider by rememberUpdatedState(scaleProvider)
    val currentOffsetProvider by rememberUpdatedState(offsetProvider)

    var rawWidth by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableIntStateOf(0) }
    var rawHeight by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableIntStateOf(0) }
    var rotationDegrees by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableIntStateOf(0) }
    var isFlipped by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableStateOf(false) }
    var isDecoderReady by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableStateOf(false) }
    var activeTile by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableStateOf<DecodedTileState?>(null) }
    var isTileZoomActive by remember(media.id, media.dateModifiedSeconds, media.contentUri) { mutableStateOf(false) }

    DisposableEffect(decoderSession) {
        onDispose {
            activeTile = null
            decoderSession.release()
        }
    }

    // Release the active tile immediately when the page becomes inactive, and free the native
    // BitmapRegionDecoder once the page stays inactive past the grace period so paging back and
    // forth does not hold multiple native decoders in memory.
    LaunchedEffect(decoderSession, isActivePage) {
        if (!isActivePage) {
            activeTile = null
            delay(INACTIVE_DECODER_RELEASE_DELAY_MS)
            isDecoderReady = false
            withContext(REGION_DECODER_DISPATCHER) {
                decoderSession.closeDecoder()
            }
        }
    }

    // Pre-warm off the main thread once the page has fully settled: by the time the user starts a
    // pinch the decoder is already open, so crossing the zoom threshold never opens it on the
    // gesture path. The delay is long enough to stay clear of the entrance animation.
    // A failed open is retried the next time the zoom threshold is crossed.
    LaunchedEffect(decoderSession, isActivePage, isTileZoomActive) {
        if (!isActivePage || isDecoderReady) return@LaunchedEffect
        // Only wait out the settle delay while the page is still at rest; a pinch opens immediately.
        // SerialRegionDecoder.open() caches an already-open
        // decoder, so re-entering this effect after a cancellation safely reuses
        // it and still completes the isDecoderReady assignment below.
        if (!isTileZoomActive) delay(DECODER_PREWARM_DELAY_MS)
        val opened = withContext(REGION_DECODER_DISPATCHER) {
            decoderSession.open(media.contentUri.toUri())
        } ?: return@LaunchedEffect
        rotationDegrees = opened.rotationDegrees
        isFlipped = opened.isFlipped
        rawWidth = opened.width
        rawHeight = opened.height
        isDecoderReady = true
    }

    val swapAxes = rotationDegrees == 90 || rotationDegrees == 270
    val displayW = if (swapAxes) rawHeight else rawWidth
    val displayH = if (swapAxes) rawWidth else rawHeight

    LaunchedEffect(media.id, media.dateModifiedSeconds, media.contentUri) {
        snapshotFlow { currentScaleProvider() > TILE_ZOOM_THRESHOLD }
            .distinctUntilChanged()
            .collect { active ->
                isTileZoomActive = active
                if (!active) {
                    activeTile = null
                }
            }
    }

    LaunchedEffect(
        decoderSession,
        isActivePage,
        isDecoderReady,
        viewportWidth,
        viewportHeight,
        displayW,
        displayH,
    ) {
        if (!isActivePage || !isDecoderReady || displayW <= 0 || displayH <= 0) return@LaunchedEffect
        snapshotFlow {
            if (currentScaleProvider() <= TILE_ZOOM_THRESHOLD) {
                null
            } else {
                val offset = currentOffsetProvider()
                ViewerTransform(
                    scale = currentScaleProvider(),
                    offsetX = offset.x,
                    offsetY = offset.y,
                )
            }
        }
            .distinctUntilChanged()
            .collectLatest { transform ->
                if (transform == null) {
                    activeTile = null
                    return@collectLatest
                }
                // Debounce: a still-moving pinch cancels the pending decode instead of queueing one
                // per touch frame. Zooming out only stops drawing; the decoder is left alone.
                delay(TILE_DECODE_THROTTLE_MS)
                val displayedSpec = TileRegionCalculator.computeDisplayedRegion(
                    transform = transform,
                    viewportWidth = viewportWidth.toFloat(),
                    viewportHeight = viewportHeight.toFloat(),
                    displayImageWidth = displayW,
                    displayImageHeight = displayH,
                ) ?: return@collectLatest

                val decoded = withContext(REGION_DECODER_DISPATCHER) {
                    decoderSession.decode(
                        displayedSpec = displayedSpec,
                        rawWidth = rawWidth,
                        rawHeight = rawHeight,
                        rotationDegrees = rotationDegrees,
                        isFlipped = isFlipped,
                    )
                } ?: return@collectLatest

                if (currentCoroutineContext().isActive) {
                    // Release old tile reference for GC rather than synchronously recycling while
                    // RenderThread may still draw it.
                    activeTile = decoded
                } else {
                    decoded.rawBitmap.recycle()
                }
            }
    }

    val tile = activeTile ?: return
    if (!isTileZoomActive || displayW <= 0 || displayH <= 0) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val imageAspect = displayW.toFloat() / displayH.toFloat()
        val viewAspect = size.width / size.height
        val fitW: Float
        val fitH: Float
        if (imageAspect > viewAspect) {
            fitW = size.width
            fitH = size.width / imageAspect
        } else {
            fitH = size.height
            fitW = size.height * imageAspect
        }
        val fitLeft = (size.width - fitW) / 2f
        val fitTop = (size.height - fitH) / 2f

        val dstLeft = (fitLeft + (tile.spec.left.toFloat() / displayW) * fitW).roundToInt()
        val dstTop = (fitTop + (tile.spec.top.toFloat() / displayH) * fitH).roundToInt()
        val dstWidth = (((tile.spec.width.toFloat()) / displayW) * fitW).roundToInt().coerceAtLeast(1)
        val dstHeight = (((tile.spec.height.toFloat()) / displayH) * fitH).roundToInt().coerceAtLeast(1)

        drawImage(
            image = tile.imageBitmap,
            dstOffset = IntOffset(dstLeft, dstTop),
            dstSize = IntSize(dstWidth, dstHeight),
            filterQuality = FilterQuality.High,
        )
    }
}

internal inline fun orientAndPrepareTileBitmap(
    rawBmp: Bitmap,
    rotationDegrees: Int,
    isFlipped: Boolean,
    isCoroutineActive: () -> Boolean,
    transformBitmap: (Bitmap, Matrix) -> Bitmap = { src, matrix ->
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    },
    prepareToDraw: (Bitmap) -> Unit = { it.prepareToDraw() },
): Bitmap? {
    var orientedBmp: Bitmap? = null
    return try {
        orientedBmp = if (isFlipped || rotationDegrees != 0) {
            val matrix = Matrix().apply {
                if (isFlipped) postScale(-1f, 1f)
                if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
            }
            val transformed = transformBitmap(rawBmp, matrix)
            if (transformed !== rawBmp && !rawBmp.isRecycled) {
                rawBmp.recycle()
            }
            transformed
        } else {
            rawBmp
        }
        // Prime the texture upload on this worker thread instead of leaving it to RenderThread,
        // which would otherwise stall the first frame that draws a freshly decoded large tile.
        prepareToDraw(orientedBmp)
        if (!isCoroutineActive()) {
            if (!orientedBmp.isRecycled) orientedBmp.recycle()
            if (!rawBmp.isRecycled) rawBmp.recycle()
            null
        } else {
            orientedBmp
        }
    } catch (t: Throwable) {
        orientedBmp?.let { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        if (!rawBmp.isRecycled) {
            rawBmp.recycle()
        }
        if (t is CancellationException) throw t
        null
    }
}
