package io.github.wg2038.qinggallery.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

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

        val success = try {
            resolver.openOutputStream(insertedUri)?.use { out ->
                check(bitmap.compress(compressFormat, quality, out)) { "Bitmap compression failed" }
            } ?: error("Cannot open output stream for $insertedUri")
            true
        } catch (ce: CancellationException) {
            withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
            throw ce
        } catch (_: Exception) {
            false
        }

        if (!success) {
            runCatching { resolver.delete(insertedUri, null, null) }
            return@withContext null
        }

        val publishValues = ContentValues().apply {
            put(MediaStore.Images.Media.IS_PENDING, 0)
        }
        val updated = try {
            resolver.update(insertedUri, publishValues, null, null)
        } catch (ce: CancellationException) {
            withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
            throw ce
        } catch (_: Exception) {
            0
        }
        if (updated <= 0) {
            runCatching { resolver.delete(insertedUri, null, null) }
            return@withContext null
        }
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

        val success = try {
            resolver.openOutputStream(insertedUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Cannot open output stream for $insertedUri")
            true
        } catch (ce: CancellationException) {
            withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
            throw ce
        } catch (_: Exception) {
            false
        }

        if (!success) {
            runCatching { resolver.delete(insertedUri, null, null) }
            return@withContext null
        }

        val publishValues = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
        }
        val updated = try {
            resolver.update(insertedUri, publishValues, null, null)
        } catch (ce: CancellationException) {
            withContext(NonCancellable) { runCatching { resolver.delete(insertedUri, null, null) } }
            throw ce
        } catch (_: Exception) {
            0
        }
        if (updated <= 0) {
            runCatching { resolver.delete(insertedUri, null, null) }
            return@withContext null
        }
        insertedUri
    }

    suspend fun loadOrientedBitmap(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = 2048,
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                val srcW = info.size.width.coerceAtLeast(1)
                val srcH = info.size.height.coerceAtLeast(1)
                val longest = max(srcW, srcH)
                if (longest > maxEdgePx) {
                    val scale = maxEdgePx.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (srcW * scale).roundToInt().coerceAtLeast(1),
                        (srcH * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        }.getOrNull()
    }
}
