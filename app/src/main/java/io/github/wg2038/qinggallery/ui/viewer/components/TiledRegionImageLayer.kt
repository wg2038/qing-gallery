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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max
import kotlin.math.roundToInt

/** Single serial lane for every `BitmapRegionDecoder` creation, decode and recycle. */
private val REGION_DECODER_DISPATCHER = Dispatchers.IO.limitedParallelism(1)

private const val TILE_ZOOM_THRESHOLD = 1.35f

private data class DecodedTileState(
    val spec: RegionRequestSpec,
    val imageBitmap: ImageBitmap,
    val rawBitmap: Bitmap,
)

private data class OpenedRegionDecoder(
    val rotationDegrees: Int,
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
    private var decoder: BitmapRegionDecoder? = null

    val isOpen: Boolean get() = decoder != null

    suspend fun open(uri: Uri): OpenedRegionDecoder? = mutex.withLock {
        if (released) return@withLock null
        decoder?.let { existing ->
            return@withLock OpenedRegionDecoder(rotationDegrees, existing.width, existing.height)
        }

        val rotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).rotationDegrees
            } ?: 0
        }.getOrDefault(0)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
        }

        val created = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapRegionDecoder.newInstance(stream)
            }
        }.getOrNull()

        if (released) {
            runCatching { created?.recycle() }
            return@withLock null
        }

        rotationDegrees = rotation
        decoder = created
        OpenedRegionDecoder(
            rotationDegrees = rotation,
            width = created?.width ?: bounds.outWidth,
            height = created?.height ?: bounds.outHeight,
        )
    }

    suspend fun decode(
        displayedSpec: RegionRequestSpec,
        rawWidth: Int,
        rawHeight: Int,
        rotationDegrees: Int,
    ): DecodedTileState? = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (released) return@withLock null
        val activeDecoder = decoder ?: return@withLock null

        val rawSpec = TileRegionCalculator.mapDisplayedRectToRaw(
            displayed = displayedSpec,
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            rotationDegrees = rotationDegrees,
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

        val orientedBmp = if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(
                rawBmp,
                0,
                0,
                rawBmp.width,
                rawBmp.height,
                matrix,
                true,
            )
            if (rotated !== rawBmp) rawBmp.recycle()
            rotated
        } else {
            rawBmp
        }
        DecodedTileState(
            spec = displayedSpec,
            imageBitmap = orientedBmp.asImageBitmap(),
            rawBitmap = orientedBmp,
        )
    }

    fun release() {
        released = true
        scope.launch {
            mutex.withLock {
                decoder?.let { runCatching { it.recycle() } }
                decoder = null
            }
        }
    }
}

/**
 * Viewport-driven `BitmapRegionDecoder` overlay rendering sharp high-resolution image tiles
 * when zoomed into large/panoramic images without triggering OOM.
 */
@Composable
fun TiledRegionImageLayer(
    media: MediaItem,
    transform: ViewerTransform,
    viewportWidth: Int,
    viewportHeight: Int,
    modifier: Modifier = Modifier,
) {
    if (media.mediaType != MediaType.IMAGE || media.isAnimatedOrGif || media.isRaw) return
    if (max(media.width, media.height) <= 2048) return
    if (viewportWidth <= 1 || viewportHeight <= 1) return

    val context = LocalContext.current
    val decoderSession = remember(media.id, context) { SerialRegionDecoder(context) }

    var rawWidth by remember(media.id) { mutableIntStateOf(0) }
    var rawHeight by remember(media.id) { mutableIntStateOf(0) }
    var rotationDegrees by remember(media.id) { mutableIntStateOf(0) }
    var isDecoderReady by remember(media.id) { mutableStateOf(false) }
    var activeTile by remember(media.id) { mutableStateOf<DecodedTileState?>(null) }

    // Zooming out must not tear down the decoder: it stays alive (and serialized) until the page
    // or media changes, so crossing the threshold no longer rebuilds the native decoder repeatedly.
    val isTileZoomActive = transform.scale > TILE_ZOOM_THRESHOLD

    DisposableEffect(decoderSession) {
        onDispose {
            activeTile = null
            decoderSession.release()
        }
    }

    LaunchedEffect(decoderSession, isTileZoomActive) {
        if (!isTileZoomActive || decoderSession.isOpen) return@LaunchedEffect
        val opened = decoderSession.open(media.contentUri.toUri()) ?: return@LaunchedEffect
        rotationDegrees = opened.rotationDegrees
        rawWidth = opened.width
        rawHeight = opened.height
        isDecoderReady = true
    }

    val swapAxes = rotationDegrees == 90 || rotationDegrees == 270
    val displayW = if (swapAxes) rawHeight else rawWidth
    val displayH = if (swapAxes) rawWidth else rawHeight

    val requestedDisplayedSpec = remember(
        isTileZoomActive,
        isDecoderReady,
        transform,
        viewportWidth,
        viewportHeight,
        displayW,
        displayH,
    ) {
        if (!isTileZoomActive || !isDecoderReady || displayW <= 0 || displayH <= 0) {
            null
        } else {
            TileRegionCalculator.computeDisplayedRegion(
                transform = transform,
                viewportWidth = viewportWidth.toFloat(),
                viewportHeight = viewportHeight.toFloat(),
                displayImageWidth = displayW,
                displayImageHeight = displayH,
            )
        }
    }

    LaunchedEffect(decoderSession, requestedDisplayedSpec, rawWidth, rawHeight, rotationDegrees) {
        val displayedSpec = requestedDisplayedSpec ?: return@LaunchedEffect
        delay(28L)
        val decoded = decoderSession.decode(
            displayedSpec = displayedSpec,
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            rotationDegrees = rotationDegrees,
        ) ?: return@LaunchedEffect

        if (currentCoroutineContext().isActive) {
            // Release old tile reference for GC rather than synchronously recycling while RenderThread may still draw it.
            activeTile = decoded
        } else {
            decoded.rawBitmap.recycle()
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
