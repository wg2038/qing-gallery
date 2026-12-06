package io.github.wg2038.qinggallery.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.PerceptualHash

/**
 * Decodes ultra-lightweight thumbnails on-device to compute 64-bit dHash perceptual fingerprints.
 */
object BitmapHashExtractor {

    fun computeDHash(context: Context, item: MediaItem): Long? {
        if (item.mediaType != MediaType.IMAGE) return null
        val uri = item.contentUri.toUri()
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return@runCatching null

            var sample = 1
            while ((srcW / (sample * 2)) >= 64 && (srcH / (sample * 2)) >= 64) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@runCatching null

            val scaled = Bitmap.createScaledBitmap(
                decoded,
                PerceptualHash.GRID_WIDTH,
                PerceptualHash.GRID_HEIGHT,
                true,
            )
            if (scaled !== decoded) decoded.recycle()

            val pixels = IntArray(PerceptualHash.GRID_WIDTH * PerceptualHash.GRID_HEIGHT)
            scaled.getPixels(
                pixels,
                0,
                PerceptualHash.GRID_WIDTH,
                0,
                0,
                PerceptualHash.GRID_WIDTH,
                PerceptualHash.GRID_HEIGHT,
            )
            scaled.recycle()

            PerceptualHash.computeDHashFromArgb(
                pixels = pixels,
                width = PerceptualHash.GRID_WIDTH,
                height = PerceptualHash.GRID_HEIGHT,
            )
        }.getOrNull()
    }
}
