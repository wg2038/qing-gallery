package io.github.wg2038.qinggallery.domain.usecase

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class Point2F(
    val x: Float,
    val y: Float,
)

data class SimilarityTransform2D(
    val a: Float,
    val b: Float,
    val tx: Float,
    val ty: Float,
) {
    /**
     * Returns row-major 3x3 affine matrix values compatible with `android.graphics.Matrix.setValues`:
     * [a, -b, tx, b, a, ty, 0, 0, 1].
     */
    fun toMatrixValues3x3(): FloatArray = floatArrayOf(
        a, -b, tx,
        b, a, ty,
        0f, 0f, 1f,
    )

    fun transformPoint(p: Point2F): Point2F = Point2F(
        x = a * p.x - b * p.y + tx,
        y = b * p.x + a * p.y + ty,
    )
}

/**
 * Pure JVM analytical 5-point Umeyama similarity transform for 112x112 ArcFace/MobileFaceNet
 * face alignment plus IEEE-754 embedding serialization & cosine similarity math.
 */
object FaceAlignmentMath {

    const val ALIGNED_FACE_SIZE = 112
    const val EMBEDDING_DIM = 512

    /**
     * Canonical InsightFace 112x112 reference coordinates:
     * [leftEye, rightEye, noseTip, mouthLeft, mouthRight].
     */
    val ARCFACE_REFERENCE_112X112: List<Point2F> = listOf(
        Point2F(38.2946f, 51.6963f),
        Point2F(73.5318f, 51.5014f),
        Point2F(56.0252f, 71.7366f),
        Point2F(41.5493f, 92.3655f),
        Point2F(70.7299f, 92.2041f),
    )

    fun estimateSimilarityTransform(
        sourcePoints: List<Point2F>,
        targetPoints: List<Point2F> = ARCFACE_REFERENCE_112X112,
    ): SimilarityTransform2D {
        require(sourcePoints.size == targetPoints.size && sourcePoints.size >= 2) {
            "Expected matching >=2 point pairs, got ${sourcePoints.size} vs ${targetPoints.size}"
        }
        val n = sourcePoints.size.toDouble()
        var meanSx = 0.0
        var meanSy = 0.0
        var meanTx = 0.0
        var meanTy = 0.0
        for (i in sourcePoints.indices) {
            meanSx += sourcePoints[i].x
            meanSy += sourcePoints[i].y
            meanTx += targetPoints[i].x
            meanTy += targetPoints[i].y
        }
        meanSx /= n
        meanSy /= n
        meanTx /= n
        meanTy /= n

        var varSrc = 0.0
        var numA = 0.0
        var numB = 0.0
        for (i in sourcePoints.indices) {
            val sx = sourcePoints[i].x - meanSx
            val sy = sourcePoints[i].y - meanSy
            val tx = targetPoints[i].x - meanTx
            val ty = targetPoints[i].y - meanTy
            varSrc += sx * sx + sy * sy
            numA += sx * tx + sy * ty
            numB += sx * ty - sy * tx
        }
        if (varSrc < 1e-8) {
            return SimilarityTransform2D(
                a = 1f,
                b = 0f,
                tx = (meanTx - meanSx).toFloat(),
                ty = (meanTy - meanSy).toFloat(),
            )
        }
        val a = (numA / varSrc).toFloat()
        val b = (numB / varSrc).toFloat()
        val shiftX = (meanTx - (a * meanSx - b * meanSy)).toFloat()
        val shiftY = (meanTy - (b * meanSx + a * meanSy)).toFloat()
        return SimilarityTransform2D(a = a, b = b, tx = shiftX, ty = shiftY)
    }

    fun l2Normalize(raw: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in raw) sumSq += v.toDouble() * v.toDouble()
        val norm = sqrt(sumSq).toFloat()
        if (norm < 1e-12f) return raw.copyOf()
        return FloatArray(raw.size) { i -> raw[i] / norm }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            na += av * av
            nb += bv * bv
        }
        val denom = sqrt(na * nb)
        return if (denom < 1e-12) 0f else (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    fun packFloatEmbedding(embedding: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(embedding.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in embedding) buf.putFloat(v)
        return buf.array()
    }

    fun unpackFloatEmbedding(blob: ByteArray): FloatArray {
        if (blob.size < 4 || blob.size % 4 != 0) return FloatArray(0)
        val count = blob.size / 4
        val buf = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buf.getFloat() }
    }
}
