package io.github.wg2038.qinggallery.ui.viewer.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

private data class DecodedTileState(
    val spec: RegionRequestSpec,
    val imageBitmap: ImageBitmap,
    val rawBitmap: Bitmap,
)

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
    if (transform.scale <= 1.35f || viewportWidth <= 1 || viewportHeight <= 1) return

    val context = LocalContext.current
    var rawWidth by remember(media.id) { mutableIntStateOf(0) }
    var rawHeight by remember(media.id) { mutableIntStateOf(0) }
    var rotationDegrees by remember(media.id) { mutableIntStateOf(0) }
    var regionDecoder by remember(media.id) { mutableStateOf<BitmapRegionDecoder?>(null) }
    var activeTile by remember(media.id) { mutableStateOf<DecodedTileState?>(null) }

    DisposableEffect(media.id) {
        onDispose {
            activeTile?.rawBitmap?.recycle()
            activeTile = null
            runCatching { regionDecoder?.recycle() }
            regionDecoder = null
        }
    }

    LaunchedEffect(media.id) {
        withContext(Dispatchers.IO) {
            val uri = media.contentUri.toUri()
            val rot = runCatching {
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
            val decoder = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapRegionDecoder.newInstance(stream)
                }
            }.getOrNull()

            if (!isActive) {
                runCatching { decoder?.recycle() }
                return@withContext
            }
            rotationDegrees = rot
            rawWidth = decoder?.width ?: bounds.outWidth
            rawHeight = decoder?.height ?: bounds.outHeight
            regionDecoder = decoder
        }
    }

    val decoder = regionDecoder ?: return
    if (rawWidth <= 0 || rawHeight <= 0) return

    val swapAxes = rotationDegrees == 90 || rotationDegrees == 270
    val displayW = if (swapAxes) rawHeight else rawWidth
    val displayH = if (swapAxes) rawWidth else rawHeight

    val requestedDisplayedSpec = remember(
        transform,
        viewportWidth,
        viewportHeight,
        displayW,
        displayH,
    ) {
        TileRegionCalculator.computeDisplayedRegion(
            transform = transform,
            viewportWidth = viewportWidth.toFloat(),
            viewportHeight = viewportHeight.toFloat(),
            displayImageWidth = displayW,
            displayImageHeight = displayH,
        )
    }

    LaunchedEffect(decoder, requestedDisplayedSpec, rotationDegrees) {
        val displayedSpec = requestedDisplayedSpec ?: return@LaunchedEffect
        delay(28L)
        val decoded = withContext(Dispatchers.IO) {
            val rawSpec = TileRegionCalculator.mapDisplayedRectToRaw(
                displayed = displayedSpec,
                rawWidth = rawWidth,
                rawHeight = rawHeight,
                rotationDegrees = rotationDegrees,
            )
            if (!rawSpec.isValid) return@withContext null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = rawSpec.sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rect = Rect(rawSpec.left, rawSpec.top, rawSpec.right, rawSpec.bottom)
            val rawBmp = runCatching { decoder.decodeRegion(rect, opts) }.getOrNull()
                ?: return@withContext null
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
        } ?: return@LaunchedEffect

        if (isActive) {
            val prev = activeTile
            activeTile = decoded
            if (prev != null && prev.rawBitmap !== decoded.rawBitmap) {
                prev.rawBitmap.recycle()
            }
        } else {
            decoded.rawBitmap.recycle()
        }
    }

    val tile = activeTile ?: return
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
