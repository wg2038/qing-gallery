package io.github.wg2038.qinggallery.data.ai

import android.content.Context
import androidx.core.net.toUri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.ChineseDocumentClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrExtractionResult(
    val recognizedText: String,
    val category: DocumentCategory,
)

/**
 * 100% offline on-device Chinese + English + numeric OCR engine powered by
 * `com.google.mlkit:text-recognition-chinese` with bundled rule-based document classification.
 */
class LocalOcrEngine(
    private val context: Context,
) {
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(item: MediaItem): OcrExtractionResult? {
        if (item.mediaType != MediaType.IMAGE) return null
        val bitmap = withContext(Dispatchers.IO) {
            MediaStoreExportHelper.loadOrientedBitmap(
                context = context,
                uri = item.contentUri.toUri(),
                maxEdgePx = 1600,
            )
        } ?: return null

        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result: Text = suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(visionText)
                    }
                    .addOnFailureListener { exc ->
                        if (cont.isActive) cont.resumeWithException(exc)
                    }
            }
            val cleanText = result.text.trim()
            val aspect = if (item.width > 0 && item.height > 0) {
                item.width.toFloat() / item.height.toFloat()
            } else {
                0f
            }
            val category = ChineseDocumentClassifier.classify(
                recognizedText = cleanText,
                aspectRatio = aspect,
                relativePath = item.relativePath,
                displayName = item.displayName,
            )
            OcrExtractionResult(recognizedText = cleanText, category = category)
        } catch (_: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }
}
