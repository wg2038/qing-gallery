package io.github.wg2038.qinggallery.data.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import okio.buffer
import java.io.ByteArrayInputStream

/**
 * Coil decoder supporting DNG and camera RAW files (`cr2`, `nef`, `arw`, `raf`, `orf`, `rw2`).
 * Prefers Android 13+ native [ImageDecoder] for DNG, and falls back to the embedded EXIF preview
 * thumbnail when decoding proprietary RAW containers so thumbnails and viewer previews remain crisp.
 */
class RawImageDecoder(
    private val result: SourceFetchResult,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult? {
        val bytes = result.source.source().use { it.readByteArray() }
        if (bytes.isEmpty()) return null

        val targetWidth = (options.size.width as? Dimension.Pixels)?.px ?: 2048
        val targetHeight = (options.size.height as? Dimension.Pixels)?.px ?: 2048

        val decodedBitmap = runCatching {
            val src = ImageDecoder.createSource(bytes)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sample = calculateSample(info.size.width, info.size.height, targetWidth, targetHeight)
                if (sample > 1) decoder.setTargetSampleSize(sample)
            }
        }.getOrNull() ?: decodeExifThumbnailOrSampled(bytes, targetWidth, targetHeight) ?: return null

        return DecodeResult(
            image = decodedBitmap.asImage(),
            isSampled = true,
        )
    }

    private fun decodeExifThumbnailOrSampled(
        bytes: ByteArray,
        targetW: Int,
        targetH: Int,
    ): Bitmap? {
        val exifThumb = runCatching {
            ByteArrayInputStream(bytes).use { stream ->
                val exif = ExifInterface(stream)
                val thumb = exif.thumbnailBitmap ?: return@use null
                applyExifOrientation(thumb, exif.rotationDegrees)
            }
        }.getOrNull()
        if (exifThumb != null) return exifThumb

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateSample(bounds.outWidth, bounds.outHeight, targetW, targetH)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun applyExifOrientation(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun calculateSample(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int {
        var sample = 1
        while (srcW / (sample * 2) >= reqW && srcH / (sample * 2) >= reqH) {
            sample *= 2
        }
        return sample
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val mime = result.mimeType?.lowercase().orEmpty()
            val path = result.source.fileOrNull()?.toString()?.lowercase().orEmpty()
            val isRaw = mime.contains("dng") || mime.contains("raw") ||
                mime.contains("cr2") || mime.contains("nef") || mime.contains("arw") ||
                RAW_EXTS.any { path.endsWith(".$it") }
            return if (isRaw) RawImageDecoder(result, options) else null
        }

        private companion object {
            val RAW_EXTS = listOf("dng", "raw", "cr2", "cr3", "nef", "arw", "orf", "raf", "rw2", "pef")
        }
    }
}
