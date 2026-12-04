package io.github.wg2038.qinggallery.domain.usecase

data class ClusterableFace(
    val faceId: Long,
    val embedding: FloatArray,
    val qualityScore: Float,
    val lockedClusterId: Long? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ClusterableFace) return false
        return faceId == other.faceId &&
            embedding.contentEquals(other.embedding) &&
            qualityScore == other.qualityScore &&
            lockedClusterId == other.lockedClusterId
    }

    override fun hashCode(): Int {
        var res = faceId.hashCode()
        res = 31 * res + embedding.contentHashCode()
        return res
    }
}

data class ProposedFaceCluster(
    val existingLockedClusterId: Long?,
    val memberFaceIds: List<Long>,
    val bestCoverFaceId: Long,
)

/**
 * Pure Kotlin Chinese Whispers weighted graph clustering for 512-dim ArcFace embeddings,
 * strictly preserving manually renamed/merged/locked person clusters.
 */
object FaceClusteringUseCase {

    const val DEFAULT_SIMILARITY_THRESHOLD = 0.50f
    private const val MAX_ITERATIONS = 22

    fun clusterFaces(
        faces: List<ClusterableFace>,
        similarityThreshold: Float = DEFAULT_SIMILARITY_THRESHOLD,
    ): List<ProposedFaceCluster> {
        if (faces.isEmpty()) return emptyList()
        val n = faces.size

        // Node label encoding:
        // Positive -> locked existing cluster IDs (or negative synthetic auto-cluster keys < 0)
        val initialLabels = LongArray(n) { i ->
            val locked = faces[i].lockedClusterId
            if (locked != null && locked > 0L) locked else -(i.toLong() + 1L)
        }
        val labels = initialLabels.copyOf()
        val isLocked = BooleanArray(n) { i -> (faces[i].lockedClusterId ?: 0L) > 0L }

        val adj = Array(n) { ArrayList<Pair<Int, Float>>() }
        for (i in 0 until n) {
            val embA = faces[i].embedding
            for (j in i + 1 until n) {
                val sim = FaceAlignmentMath.cosineSimilarity(embA, faces[j].embedding)
                if (sim >= similarityThreshold) {
                    val weight = (sim - similarityThreshold + 0.05f).coerceAtLeast(0.01f)
                    adj[i].add(j to weight)
                    adj[j].add(i to weight)
                }
            }
        }

        val scoreAccumulator = HashMap<Long, Float>()
        for (iter in 0 until MAX_ITERATIONS) {
            var changed = false
            // Deterministic rotating visitation order avoids oscillatory cycles
            val start = (iter * 7) % n
            for (step in 0 until n) {
                val u = (start + step) % n
                if (isLocked[u]) continue
                val edges = adj[u]
                if (edges.isEmpty()) continue

                scoreAccumulator.clear()
                for ((v, w) in edges) {
                    val lbl = labels[v]
                    scoreAccumulator[lbl] = (scoreAccumulator[lbl] ?: 0f) + w
                }
                val bestEntry = scoreAccumulator.entries
                    .maxWithOrNull(
                        compareBy<Map.Entry<Long, Float>> { it.value }
                            .thenBy { it.key > 0L }
                            .thenByDescending { it.key },
                    )
                if (bestEntry != null && bestEntry.key != labels[u]) {
                    labels[u] = bestEntry.key
                    changed = true
                }
            }
            if (!changed) break
        }

        val groups = LinkedHashMap<Long, MutableList<ClusterableFace>>()
        for (i in 0 until n) {
            groups.getOrPut(labels[i]) { ArrayList() }.add(faces[i])
        }

        return groups.entries.map { (lbl, members) ->
            val bestCover = members.maxBy { it.qualityScore }
            ProposedFaceCluster(
                existingLockedClusterId = if (lbl > 0L) lbl else null,
                memberFaceIds = members.map { it.faceId },
                bestCoverFaceId = bestCover.faceId,
            )
        }.sortedWith(
            compareByDescending<ProposedFaceCluster> { it.existingLockedClusterId != null }
                .thenByDescending { it.memberFaceIds.size },
        )
    }
}
