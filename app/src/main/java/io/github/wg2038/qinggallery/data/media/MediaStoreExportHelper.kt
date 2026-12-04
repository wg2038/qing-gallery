package io.github.wg2038.qinggallery.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Shared MediaStore insertion and EXIF-oriented bitmap loading helper for all
 * Milestone 4 creative & editing tools (zero `MANAGE_EXTERNAL_STORAGE`).
 */
object MediaStoreExportHelper {

    suspend fun saveBitmapToPictures(
        context: Context,
        bitmap: Bitmap,
        filePrefix: String,
        compressFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 95,
    ): Uri? = withContext(Dispatchers.IO) {
        val timestamp = System.currentTimeMillis()
        val ext = if (compressFormat == Bitmap.CompressFormat.PNG) "png" else "jpg"
        val mime = if (compressFormat == Bitmap.CompressFormat.PNG) "image/png" else "image/jpeg"
        val displayName = "${filePrefix}_$timestamp.$ext"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/QingGallery")
            put(MediaStore.Images.Media.DATE_TAKEN, timestamp)
            put(MediaStore.Images.Media.WIDTH, bitmap.width)
            put(MediaStore.Images.Media.HEIGHT, bitmap.height)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        val success = runCatching {
            resolver.openOutputStream(insertedUri)?.use { out ->
                check(bitmap.compress(compressFormat, quality, out)) { "Bitmap compression failed" }
            } ?: error("Cannot open output stream for $insertedUri")
        }.isSuccess

        if (!success) {
            runCatching { resolver.delete(insertedUri, null, null) }
            return@withContext null
        }

        val publishValues = ContentValues().apply {
            put(MediaStore.Images.Media.IS_PENDING, 0)
        }
        runCatching { resolver.update(insertedUri, publishValues, null, null) }
        insertedUri
    }

    suspend fun saveVideoFileToMovies(
        context: Context,
        sourceFile: File,
        filePrefix: String,
    ): Uri? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null
        val timestamp = System.currentTimeMillis()
        val displayName = "${filePrefix}_$timestamp.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/QingGallery")
            put(MediaStore.Video.Media.DATE_TAKEN, timestamp)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        val success = runCatching {
            resolver.openOutputStream(insertedUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Cannot open output stream for $insertedUri")
        }.isSuccess

        if (!success) {
            runCatching { resolver.delete(insertedUri, null, null) }
            return@withContext null
        }

        val publishValues = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
        }
        runCatching { resolver.update(insertedUri, publishValues, null, null) }
        insertedUri
    }

    suspend fun loadOrientedBitmap(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = 2048,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return@withContext null

        var sample = 1
        while (max(rawW / (sample * 2), rawH / (sample * 2)) >= maxEdgePx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return@withContext null

        val oriented = applyExifOrientation(decoded, orientation)
        val longest = max(oriented.width, oriented.height)
        if (longest > maxEdgePx) {
            val scale = maxEdgePx.toFloat() / longest.toFloat()
            val scaledW = (oriented.width * scale).toInt().coerceAtLeast(1)
            val scaledH = (oriented.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(oriented, scaledW, scaledH, true)
            if (scaled !== oriented) oriented.recycle()
            scaled
        } else {
            oriented
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (transformed !== bitmap) bitmap.recycle()
            transformed
        }.getOrDefault(bitmap)
    }
}
