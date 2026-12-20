package io.github.wg2038.qinggallery.ui.viewer.components

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.view.WindowManager
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import io.github.wg2038.qinggallery.domain.usecase.WallpaperCropMath
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

sealed interface WallpaperApplyResult {
    data object Success : WallpaperApplyResult
    data object FallbackToSystemChooser : WallpaperApplyResult
}

/**
 * Decodes and crops wallpaper bitmaps on [DispatcherProvider.io] respecting EXIF orientation
 * and physical screen dimensions, applies via [WallpaperManager], and recycles temporary bitmaps.
 */
object WallpaperSetter {

    fun resolveDisplayPixelSize(context: Context): Pair<Int, Int> {
        val windowManager = context.getSystemService(WindowManager::class.java)
        val bounds = windowManager?.currentWindowMetrics?.bounds
        if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
            return bounds.width() to bounds.height()
        }
        val dm = context.resources.displayMetrics
        return dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
    }

    suspend fun applyWallpaper(
        context: Context,
        item: MediaItem,
        flags: Int,
        cropRect: NormalizedCropRect,
        dispatchers: DispatcherProvider,
    ): WallpaperApplyResult = withContext(dispatchers.io) {
        val (screenW, screenH) = resolveDisplayPixelSize(context)
        val (reqW, reqH) = WallpaperCropMath.resolveTargetDecodeSize(screenW, screenH, cropRect)
        val uri = item.contentUri.toUri()

        var decodedBitmap: Bitmap? = null
        var croppedBitmap: Bitmap? = null
        var finalBitmap: Bitmap? = null

        try {
            decodedBitmap = decodeOrientedSoftwareBitmap(context, uri, reqW, reqH)
                ?: return@withContext WallpaperApplyResult.FallbackToSystemChooser

            val srcW = decodedBitmap.width.coerceAtLeast(1)
            val srcH = decodedBitmap.height.coerceAtLeast(1)
            val left = (cropRect.left * srcW).roundToInt().coerceIn(0, (srcW - 1).coerceAtLeast(0))
            val top = (cropRect.top * srcH).roundToInt().coerceIn(0, (srcH - 1).coerceAtLeast(0))
            val right = (cropRect.right * srcW).roundToInt().coerceIn(left + 1, srcW)
            val bottom = (cropRect.bottom * srcH).roundToInt().coerceIn(top + 1, srcH)
            val cropW = (right - left).coerceAtLeast(1)
            val cropH = (bottom - top).coerceAtLeast(1)

            croppedBitmap = if (left == 0 && top == 0 && cropW == srcW && cropH == srcH) {
                decodedBitmap
            } else {
                Bitmap.createBitmap(decodedBitmap, left, top, cropW, cropH)
            }

            finalBitmap = if (croppedBitmap.width > screenW || croppedBitmap.height > screenH) {
                val downScale = minOf(
                    screenW.toFloat() / croppedBitmap.width,
                    screenH.toFloat() / croppedBitmap.height,
                ).coerceAtMost(1f)
                val outW = (croppedBitmap.width * downScale).roundToInt().coerceAtLeast(1)
                val outH = (croppedBitmap.height * downScale).roundToInt().coerceAtLeast(1)
                if (outW < croppedBitmap.width || outH < croppedBitmap.height) {
                    croppedBitmap.scale(outW, outH)
                } else {
                    croppedBitmap
                }
            } else {
                croppedBitmap
            }

            val wallpaperId = WallpaperManager.getInstance(context.applicationContext).setBitmap(
                finalBitmap,
                null,
                true,
                flags,
            )
            if (wallpaperId == 0) {
                WallpaperApplyResult.FallbackToSystemChooser
            } else {
                WallpaperApplyResult.Success
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            WallpaperApplyResult.FallbackToSystemChooser
        } finally {
            if (finalBitmap != null && finalBitmap !== croppedBitmap && finalBitmap !== decodedBitmap && !finalBitmap.isRecycled) {
                finalBitmap.recycle()
            }
            if (croppedBitmap != null && croppedBitmap !== decodedBitmap && !croppedBitmap.isRecycled) {
                croppedBitmap.recycle()
            }
            if (decodedBitmap != null && !decodedBitmap.isRecycled) {
                decodedBitmap.recycle()
            }
        }
    }

    fun launchSystemWallpaperChooser(context: Context, item: MediaItem): Boolean = runCatching {
        val attachIntent = Intent(Intent.ACTION_ATTACH_DATA).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            setDataAndType(item.contentUri.toUri(), item.mimeType)
            putExtra("mimeType", item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(attachIntent, context.getString(R.string.exif_set_wallpaper)),
        )
        true
    }.getOrDefault(false)

    private fun decodeOrientedSoftwareBitmap(
        context: Context,
        uri: Uri,
        reqWidth: Int,
        reqHeight: Int,
    ): Bitmap? {
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sample = WallpaperCropMath.calculateSampleSize(
                    srcWidth = info.size.width,
                    srcHeight = info.size.height,
                    reqWidth = reqWidth,
                    reqHeight = reqHeight,
                )
                if (sample > 1) {
                    decoder.setTargetSampleSize(sample)
                }
            }
        } catch (_: Throwable) {
        }

        // Fallback for formats not supported directly by ImageDecoder (e.g. proprietary camera RAW)
        val (rotationDegrees, isFlipped) = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.rotationDegrees to exif.isFlipped
            } ?: (0 to false)
        }.getOrDefault(0 to false)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val swapAxes = rotationDegrees == 90 || rotationDegrees == 270
        val orientedWidth = if (swapAxes) bounds.outHeight else bounds.outWidth
        val orientedHeight = if (swapAxes) bounds.outWidth else bounds.outHeight

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = WallpaperCropMath.calculateSampleSize(
                srcWidth = orientedWidth,
                srcHeight = orientedHeight,
                reqWidth = reqWidth,
                reqHeight = reqHeight,
            )
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        if (!isFlipped && rotationDegrees == 0) return rawBitmap
        val matrix = Matrix().apply {
            if (isFlipped) postScale(-1f, 1f)
            if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
        }
        val oriented = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (oriented !== rawBitmap) rawBitmap.recycle()
        return oriented
    }
}
