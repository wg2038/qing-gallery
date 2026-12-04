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

    /**
     * Estimates local focus sharpness using mean discrete Laplacian gradient energy
     * on a normalized thumbnail so duplicate ranking picks the crispest shot.
     */
    fun computeSharpnessScore(context: Context, item: MediaItem): Float {
        if (item.mediaType != MediaType.IMAGE) return 0f
        val uri = item.contentUri.toUri()
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 8 || srcH <= 8) return@runCatching 0f

            var sample = 1
            while ((srcW / (sample * 2)) >= 192 && (srcH / (sample * 2)) >= 192) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@runCatching 0f

            val w = bmp.width
            val h = bmp.height
            if (w < 4 || h < 4) {
                bmp.recycle()
                return@runCatching 0f
            }
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            bmp.recycle()

            val luma = IntArray(pixels.size)
            for (i in pixels.indices) {
                val c = pixels[i]
                luma[i] = (77 * ((c ushr 16) and 0xFF) + 150 * ((c ushr 8) and 0xFF) + 29 * (c and 0xFF)) ushr 8
            }
            var totalEnergy = 0L
            var count = 0
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    val lap = kotlin.math.abs(4 * luma[idx] - luma[idx - 1] - luma[idx + 1] - luma[idx - w] - luma[idx + w])
                    totalEnergy += lap
                    count++
                }
            }
            if (count == 0) 0f else (totalEnergy.toFloat() / count.toFloat())
        }.getOrDefault(0f)
    }
}
