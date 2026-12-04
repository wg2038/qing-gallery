package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceClusteringUseCaseTest {

    @Test
    fun `chinese whispers groups distinct identities and attaches new faces to locked clusters`() {
        val momBase = axisEmbedding(axisStart = 0)
        val momNear = perturbedEmbedding(momBase, axisNoise = 200, eps = 0.05f)
        val dadBase = axisEmbedding(axisStart = 128)
        val dadNear = perturbedEmbedding(dadBase, axisNoise = 300, eps = 0.06f)

        val faces = listOf(
            ClusterableFace(faceId = 10L, embedding = momBase, qualityScore = 90f, lockedClusterId = 7L),
            ClusterableFace(faceId = 11L, embedding = momNear, qualityScore = 70f, lockedClusterId = null),
            ClusterableFace(faceId = 20L, embedding = dadBase, qualityScore = 88f, lockedClusterId = null),
            ClusterableFace(faceId = 21L, embedding = dadNear, qualityScore = 60f, lockedClusterId = null),
        )

        val clusters = FaceClusteringUseCase.clusterFaces(faces)
        assertEquals(2, clusters.size)

        val momCluster = clusters.first { it.existingLockedClusterId == 7L }
        assertEquals(setOf(10L, 11L), momCluster.memberFaceIds.toSet())
        assertEquals(10L, momCluster.bestCoverFaceId)

        val dadCluster = clusters.first { it.existingLockedClusterId == null }
        assertNull(dadCluster.existingLockedClusterId)
        assertEquals(setOf(20L, 21L), dadCluster.memberFaceIds.toSet())
        assertTrue(dadCluster.bestCoverFaceId == 20L)
    }

    private fun axisEmbedding(axisStart: Int): FloatArray {
        val arr = FloatArray(512)
        for (i in axisStart until axisStart + 16) arr[i] = 1f
        return FaceAlignmentMath.l2Normalize(arr)
    }

    private fun perturbedEmbedding(base: FloatArray, axisNoise: Int, eps: Float): FloatArray {
        val copy = base.copyOf()
        copy[axisNoise] += eps
        return FaceAlignmentMath.l2Normalize(copy)
    }
}
