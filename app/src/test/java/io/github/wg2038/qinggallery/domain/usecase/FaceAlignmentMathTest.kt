package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAlignmentMathTest {

    @Test
    fun `estimateSimilarityTransform recovers exact 112x112 reference and 90 degree rotation`() {
        val identity = FaceAlignmentMath.estimateSimilarityTransform(
            FaceAlignmentMath.ARCFACE_REFERENCE_112X112,
        )
        assertEquals(1f, identity.a, 0.001f)
        assertEquals(0f, identity.b, 0.001f)
        assertEquals(0f, identity.tx, 0.001f)
        assertEquals(0f, identity.ty, 0.001f)

        // Create source landmarks rotated -90° and scaled 2x + shifted around (500, 400)
        val rotatedSrc = FaceAlignmentMath.ARCFACE_REFERENCE_112X112.map { ref ->
            Point2F(x = 500f + ref.y * 2f, y = 400f - ref.x * 2f)
        }
        val estimated = FaceAlignmentMath.estimateSimilarityTransform(rotatedSrc)
        for (i in rotatedSrc.indices) {
            val projected = estimated.transformPoint(rotatedSrc[i])
            val expected = FaceAlignmentMath.ARCFACE_REFERENCE_112X112[i]
            assertEquals(expected.x, projected.x, 0.02f)
            assertEquals(expected.y, projected.y, 0.02f)
        }
    }

    @Test
    fun `embedding normalization packing and cosine similarity roundtrip cleanly`() {
        val raw = FloatArray(512) { idx -> if (idx % 2 == 0) 2f else -1f }
        val norm = FaceAlignmentMath.l2Normalize(raw)
        assertEquals(1f, FaceAlignmentMath.cosineSimilarity(norm, norm), 0.0001f)

        val blob = FaceAlignmentMath.packFloatEmbedding(norm)
        assertEquals(512 * 4, blob.size)
        val restored = FaceAlignmentMath.unpackFloatEmbedding(blob)
        assertEquals(512, restored.size)
        assertEquals(norm[0], restored[0], 0.0001f)

        val opposite = FloatArray(512) { idx -> -norm[idx] }
        assertTrue(FaceAlignmentMath.cosineSimilarity(norm, opposite) < -0.99f)
    }
}
