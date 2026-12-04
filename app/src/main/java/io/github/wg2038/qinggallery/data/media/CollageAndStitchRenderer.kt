package io.github.wg2038.qinggallery.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.CollageAspectRatio
import io.github.wg2038.qinggallery.domain.usecase.CollageLayoutEngine
import io.github.wg2038.qinggallery.domain.usecase.CollageSlot
import io.github.wg2038.qinggallery.domain.usecase.StitchOrientation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders high-resolution multi-photo M3E collages and seamless vertical/horizontal
 * long-stitched images with OOM-safe downscaling.
 */
object CollageAndStitchRenderer {

    suspend fun renderCollageBitmap(
        context: Context,
        items: List<MediaItem>,
        slots: List<CollageSlot>,
        aspectRatio: CollageAspectRatio,
        spacingPx: Int,
        cornerRadiusPx: Float,
        backgroundColorArgb: Int,
        canvasWidthPx: Int = 1600,
    ): Bitmap = withContext(Dispatchers.IO) {
        val canvasHeightPx = (canvasWidthPx / aspectRatio.ratio).roundToInt().coerceAtLeast(400)
        val out = Bitmap.createBitmap(canvasWidthPx, canvasHeightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(backgroundColorArgb)

        val pixelRects = CollageLayoutEngine.computePixelRects(
            canvasWidth = canvasWidthPx,
            canvasHeight = canvasHeightPx,
            spacingPx = spacingPx,
            slots = slots,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        pixelRects.forEachIndexed { index, rect ->
            val item = items.getOrNull(index) ?: return@forEachIndexed
            val targetMax = max(rect.width, rect.height).coerceAtLeast(400)
            val bmp = MediaStoreExportHelper.loadOrientedBitmap(
                context = context,
                uri = item.contentUri.toUri(),
                maxEdgePx = targetMax,
            ) ?: return@forEachIndexed

            canvas.save()
            val rf = RectF(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
            val clipPath = Path().apply {
                addRoundRect(rf, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)

            val scale = max(rf.width() / bmp.width.toFloat(), rf.height() / bmp.height.toFloat())
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(rf.left + (rf.width() - drawW) / 2f, rf.top + (rf.height() - drawH) / 2f)
            }
            canvas.drawBitmap(bmp, matrix, paint)
            canvas.restore()
            bmp.recycle()
        }
        out
    }

    suspend fun renderStitchBitmap(
        context: Context,
        items: List<MediaItem>,
        orientation: StitchOrientation,
        spacingPx: Int,
        backgroundColorArgb: Int,
        targetCrossSizePx: Int = 1280,
    ): Bitmap = withContext(Dispatchers.IO) {
        val dimensions = items.map { item ->
            readImageBoundsWithExifSwap(context, item)
        }
        val layout = CollageLayoutEngine.computeStitchLayout(
            sourceDimensions = dimensions,
            orientation = orientation,
            spacingPx = spacingPx,
            targetCrossSizePx = targetCrossSizePx,
            maxTotalMainSizePx = 11500,
        )
        val out = Bitmap.createBitmap(layout.totalWidth, layout.totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(backgroundColorArgb)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        layout.segmentRects.forEachIndexed { index, rect ->
            val item = items.getOrNull(index) ?: return@forEachIndexed
            val bmp = MediaStoreExportHelper.loadOrientedBitmap(
                context = context,
                uri = item.contentUri.toUri(),
                maxEdgePx = max(rect.width, rect.height).coerceAtLeast(320),
            ) ?: return@forEachIndexed

            val dst = RectF(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
            canvas.drawBitmap(bmp, null, dst, paint)
            bmp.recycle()
        }
        out
    }

    private fun readImageBoundsWithExifSwap(context: Context, item: MediaItem): Pair<Int, Int> {
        if (item.width > 0 && item.height > 0) {
            return item.width to item.height
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(item.contentUri.toUri())?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
        }
        val w = bounds.outWidth.coerceAtLeast(100)
        val h = bounds.outHeight.coerceAtLeast(100)
        return w to h
    }
}
