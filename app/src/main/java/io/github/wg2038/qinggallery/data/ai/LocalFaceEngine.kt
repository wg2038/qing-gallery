package io.github.wg2038.qinggallery.data.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.net.toUri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.FaceAlignmentMath
import io.github.wg2038.qinggallery.domain.usecase.Point2F
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DetectedFaceSample(
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val landmarksPacked: String,
    val embeddingBlob: ByteArray?,
    val qualityScore: Float,
    val thumbPath: String?,
)

/**
 * On-device ML Kit 5-point Face Detector + Umeyama 112x112 similarity warp +
 * ONNX Runtime MobileFaceNet (`w600k_mbf.onnx`) embedding extractor.
 */
class LocalFaceEngine(
    private val context: Context,
    private val modelManager: FaceModelManager,
) {
    private val thumbsDir = File(context.filesDir, "face_thumbs").apply { mkdirs() }

    private val detector: FaceDetector by lazy {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.08f)
            .build()
        FaceDetection.getClient(opts)
    }

    suspend fun detectAndEmbed(item: MediaItem): List<DetectedFaceSample> {
        if (item.mediaType != MediaType.IMAGE) return emptyList()
        val bitmap = withContext(Dispatchers.IO) {
            MediaStoreExportHelper.loadOrientedBitmap(
                context = context,
                uri = item.contentUri.toUri(),
                maxEdgePx = 1280,
            )
        } ?: return emptyList()

        return try {
            val faces = detectFacesAsync(bitmap)
            if (faces.isEmpty()) return emptyList()

            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val h = bitmap.height.toFloat().coerceAtLeast(1f)
            val ortSession = modelManager.getOrCreateSession()

            faces.mapIndexedNotNull { idx, face ->
                val box = face.boundingBox
                if (box.width() < 28 || box.height() < 28) return@mapIndexedNotNull null

                val alignedResult = alignTo112(bitmap, face)
                val embeddingBlob = if (ortSession != null && alignedResult != null) {
                    val vec = runOnnxEmbedding(ortSession, alignedResult.alignedBitmap)
                    alignedResult.alignedBitmap.recycle()
                    vec?.let { FaceAlignmentMath.packFloatEmbedding(it) }
                } else {
                    alignedResult?.alignedBitmap?.recycle()
                    null
                }

                val thumbPath = savePortraitThumb(bitmap, box, item.id, idx)
                val landmarksSerialized = alignedResult?.packedPoints.orEmpty()
                val areaScore = ((box.width() * box.height()).toFloat() / (w * h)) * 100f
                val poseBonus = (45f - abs(face.headEulerAngleY) - abs(face.headEulerAngleZ)).coerceAtLeast(0f)
                val eyesBonus = ((face.leftEyeOpenProbability ?: 0.5f) + (face.rightEyeOpenProbability ?: 0.5f)) * 10f

                DetectedFaceSample(
                    leftNorm = (box.left / w).coerceIn(0f, 1f),
                    topNorm = (box.top / h).coerceIn(0f, 1f),
                    rightNorm = (box.right / w).coerceIn(0f, 1f),
                    bottomNorm = (box.bottom / h).coerceIn(0f, 1f),
                    landmarksPacked = landmarksSerialized,
                    embeddingBlob = embeddingBlob,
                    qualityScore = areaScore + poseBonus + eyesBonus,
                    thumbPath = thumbPath,
                )
            }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun computeEmbeddingFromLandmarks(
        item: MediaItem,
        landmarksPacked: String,
    ): ByteArray? {
        val ortSession = modelManager.getOrCreateSession() ?: return null
        val srcPoints = unpackPoints(landmarksPacked)
        if (srcPoints.size < 3) return null
        val bitmap = withContext(Dispatchers.IO) {
            MediaStoreExportHelper.loadOrientedBitmap(
                context = context,
                uri = item.contentUri.toUri(),
                maxEdgePx = 1280,
            )
        } ?: return null

        return try {
            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val h = bitmap.height.toFloat().coerceAtLeast(1f)
            val pxPoints = srcPoints.map { Point2F(it.x * w, it.y * h) }
            val refPoints = FaceAlignmentMath.ARCFACE_REFERENCE_112X112.take(pxPoints.size)
            val aligned = warpFaceBitmap(bitmap, pxPoints, refPoints)
            val vec = runOnnxEmbedding(ortSession, aligned)
            aligned.recycle()
            vec?.let { FaceAlignmentMath.packFloatEmbedding(it) }
        } catch (_: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    fun deleteThumbFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    private suspend fun detectFacesAsync(bitmap: Bitmap): List<Face> =
        suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(bitmap, 0)
            detector.process(input)
                .addOnSuccessListener { faces ->
                    if (cont.isActive) cont.resume(faces)
                }
                .addOnFailureListener { exc ->
                    if (cont.isActive) cont.resumeWithException(exc)
                }
        }

    private data class AlignedOutput(
        val alignedBitmap: Bitmap,
        val packedPoints: String,
    )

    private fun alignTo112(bitmap: Bitmap, face: Face): AlignedOutput? {
        // Note: MLKit landmarks follow Subject perspective; ArcFace reference expects Viewer perspective!
        val viewerLeftEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val viewerRightEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val viewerLeftMouth = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val viewerRightMouth = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position

        val pairs = ArrayList<Pair<Point2F, Point2F>>(5)
        val ref = FaceAlignmentMath.ARCFACE_REFERENCE_112X112
        if (viewerLeftEye != null) pairs.add(Point2F(viewerLeftEye.x, viewerLeftEye.y) to ref[0])
        if (viewerRightEye != null) pairs.add(Point2F(viewerRightEye.x, viewerRightEye.y) to ref[1])
        if (nose != null) pairs.add(Point2F(nose.x, nose.y) to ref[2])
        if (viewerLeftMouth != null) pairs.add(Point2F(viewerLeftMouth.x, viewerLeftMouth.y) to ref[3])
        if (viewerRightMouth != null) pairs.add(Point2F(viewerRightMouth.x, viewerRightMouth.y) to ref[4])
        if (pairs.size < 3) return null

        val srcPts = pairs.map { it.first }
        val refPts = pairs.map { it.second }
        val aligned = warpFaceBitmap(bitmap, srcPts, refPts)
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)
        val packed = srcPts.joinToString(";") { "${it.x / w},${it.y / h}" }
        return AlignedOutput(aligned, packed)
    }

    private fun warpFaceBitmap(
        source: Bitmap,
        srcPoints: List<Point2F>,
        refPoints: List<Point2F>,
    ): Bitmap {
        val sim = FaceAlignmentMath.estimateSimilarityTransform(srcPoints, refPoints)
        val out = Bitmap.createBitmap(
            FaceAlignmentMath.ALIGNED_FACE_SIZE,
            FaceAlignmentMath.ALIGNED_FACE_SIZE,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(out)
        val matrix = Matrix().apply { setValues(sim.toMatrixValues3x3()) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return out
    }

    private fun runOnnxEmbedding(
        session: ai.onnxruntime.OrtSession,
        alignedBitmap: Bitmap,
    ): FloatArray? {
        val size = FaceAlignmentMath.ALIGNED_FACE_SIZE
        val pixels = IntArray(size * size)
        alignedBitmap.getPixels(pixels, 0, size, 0, 0, size, size)

        val planeSize = size * size
        val floatBuf = FloatBuffer.allocate(3 * planeSize)
        val arr = floatBuf.array()
        for (i in 0 until planeSize) {
            val c = pixels[i]
            val r = (((c ushr 16) and 0xFF) - 127.5f) / 127.5f
            val g = (((c ushr 8) and 0xFF) - 127.5f) / 127.5f
            val b = ((c and 0xFF) - 127.5f) / 127.5f
            arr[i] = r
            arr[planeSize + i] = g
            arr[planeSize * 2 + i] = b
        }

        val env = OrtEnvironment.getEnvironment()
        val inputName = session.inputNames.firstOrNull() ?: return null
        val shape = longArrayOf(1L, 3L, size.toLong(), size.toLong())
        return runCatching {
            OnnxTensor.createTensor(env, floatBuf, shape).use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { outputs ->
                    val raw = (outputs[0].value as? Array<*>)
                        ?.firstOrNull() as? FloatArray
                        ?: return@runCatching null
                    FaceAlignmentMath.l2Normalize(raw)
                }
            }
        }.getOrNull()
    }

    private fun savePortraitThumb(
        source: Bitmap,
        box: Rect,
        mediaId: Long,
        index: Int,
    ): String? {
        val padW = (box.width() * 0.28f).toInt()
        val padH = (box.height() * 0.28f).toInt()
        val side = max(box.width() + padW * 2, box.height() + padH * 2)
        val cx = box.centerX()
        val cy = box.centerY()
        val left = (cx - side / 2).coerceIn(0, (source.width - 16).coerceAtLeast(0))
        val top = (cy - side / 2).coerceIn(0, (source.height - 16).coerceAtLeast(0))
        val right = min(source.width, left + side)
        val bottom = min(source.height, top + side)
        if (right - left < 16 || bottom - top < 16) return null

        val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
        val scaled = Bitmap.createScaledBitmap(crop, 224, 224, true)
        if (crop !== scaled) crop.recycle()

        val outFile = File(thumbsDir, "face_${mediaId}_$index.jpg")
        val ok = runCatching {
            FileOutputStream(outFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
        }.isSuccess
        scaled.recycle()
        return if (ok) outFile.absolutePath else null
    }

    private fun unpackPoints(raw: String): List<Point2F> {
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { pair ->
            val parts = pair.split(",")
            if (parts.size != 2) return@mapNotNull null
            val x = parts[0].toFloatOrNull() ?: return@mapNotNull null
            val y = parts[1].toFloatOrNull() ?: return@mapNotNull null
            Point2F(x, y)
        }
    }
}
