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
import kotlinx.coroutines.CancellationException
import okio.BufferedSource
import okio.FileSystem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * Coil decoder supporting DNG and camera RAW files (`cr2`, `nef`, `arw`, `raf`, `orf`, `rw2`).
 * Prefers Android 13+ native [ImageDecoder] from a local [File] (zero large heap buffer) for DNG,
 * and falls back to the embedded EXIF preview thumbnail or sampled decode when decoding
 * proprietary RAW containers so thumbnails and viewer previews remain crisp without OOM.
 */
class RawImageDecoder(
    private val result: SourceFetchResult,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult? = result.source.use {
        val targetWidth = (options.size.width as? Dimension.Pixels)?.px ?: 2048
        val targetHeight = (options.size.height as? Dimension.Pixels)?.px ?: 2048

        val localFile = resolveLocalFile()
        val decodedBitmap = if (localFile != null) {
            decodeFromFile(localFile, targetWidth, targetHeight)
        } else {
            decodeFromStreamFallback(targetWidth, targetHeight)
        } ?: return@use null

        DecodeResult(
            image = decodedBitmap.asImage(),
            isSampled = true,
        )
    }

    private fun resolveLocalFile(): File? {
        val direct = result.source.fileOrNull()?.toFile()?.takeIf { it.exists() && it.length() > 0L }
        if (direct != null) return direct
        if (result.source.fileSystem != FileSystem.SYSTEM) return null
        val materialized = try {
            result.source.file()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        return materialized?.toFile()?.takeIf { it.exists() && it.length() > 0L }
    }

    private fun decodeFromFile(
        file: File,
        targetW: Int,
        targetH: Int,
    ): Bitmap? {
        val nativeDecoded = try {
            val src = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sample = calculateSample(info.size.width, info.size.height, targetW, targetH)
                if (sample > 1) decoder.setTargetSampleSize(sample)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        if (nativeDecoded != null) return nativeDecoded

        val (exifThumb, exifRotation) = extractExifThumbOrRotation { ExifInterface(file) }
        if (exifThumb != null) return exifThumb

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateSample(bounds.outWidth, bounds.outHeight, targetW, targetH)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return applyExifOrientation(decoded, exifRotation)
    }

    private fun decodeFromStreamFallback(
        targetW: Int,
        targetH: Int,
    ): Bitmap? {
        // Read the stream once into a bounded buffer and decode from independent
        // byte-array streams below. The previous peek/reopen dance reopened the
        // source through inputStream(), whose close() closed the underlying
        // Okio source, so the bounded fallback read then threw "closed".
        val boundedBytes = result.source.source().use { buffered ->
            readBoundedBytes(buffered, MAX_STREAM_FALLBACK_BYTES)
        } ?: return null

        val (exifThumb, exifRotation) = extractExifThumbOrRotation {
            ExifInterface(ByteArrayInputStream(boundedBytes))
        }
        if (exifThumb != null) return exifThumb

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(ByteArrayInputStream(boundedBytes), null, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateSample(bounds.outWidth, bounds.outHeight, targetW, targetH)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeStream(
                ByteArrayInputStream(boundedBytes),
                null,
                opts,
            )
            if (decoded != null) {
                return applyExifOrientation(decoded, exifRotation)
            }
        }

        // Bounded ImageDecoder ByteBuffer fallback only for small non-file streams.
        return try {
            val src = ImageDecoder.createSource(ByteBuffer.wrap(boundedBytes))
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sample = calculateSample(info.size.width, info.size.height, targetW, targetH)
                if (sample > 1) decoder.setTargetSampleSize(sample)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private inline fun extractExifThumbOrRotation(
        createExif: () -> ExifInterface,
    ): Pair<Bitmap?, Int> = try {
        val exif = createExif()
        val rotation = exif.rotationDegrees
        val thumb = exif.thumbnailBitmap?.let { applyExifOrientation(it, rotation) }
        thumb to rotation
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null to 0
    }

    private fun readBoundedBytes(source: BufferedSource, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = source.read(buf, 0, buf.size)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return if (total == 0) null else out.toByteArray()
    }

    private fun applyExifOrientation(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun calculateSample(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int =
        Companion.calculateSample(srcW, srcH, reqW, reqH)

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val mime = result.mimeType?.lowercase().orEmpty()
            val path = result.source.fileOrNull()?.toString()?.lowercase().orEmpty()
            val isRaw = mime.contains("raw") ||
                RAW_EXTS.any { mime.contains(it) || path.endsWith(".$it") }
            return if (isRaw) RawImageDecoder(result, options) else null
        }

        private companion object {
            val RAW_EXTS = listOf("dng", "raw", "cr2", "cr3", "nef", "arw", "orf", "raf", "rw2", "pef")
        }
    }

    internal companion object {
        private const val MAX_STREAM_FALLBACK_BYTES = 16 * 1024 * 1024

        internal fun calculateSample(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int {
            if (srcW <= 0 || srcH <= 0) return 1
            val maxReq = maxOf(reqW, reqH).coerceAtLeast(1)
            var sample = 1
            while (maxOf(srcW / sample, srcH / sample) > maxReq) {
                sample *= 2
            }
            return sample
        }
    }
}
