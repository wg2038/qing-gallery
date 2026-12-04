package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlin.math.abs

enum class DuplicateGroupKind {
    EXACT_OR_NEAR,
    SIMILAR_SHOT,
}

data class DuplicateGroup(
    val id: String,
    val kind: DuplicateGroupKind,
    val bestItemId: Long,
    val items: List<MediaItem>,
    val reclaimableBytes: Long,
)

/**
 * Pure perceptual-hash (dHash) duplicate & similar-photo clustering and
 * sharpness/resolution-aware keeper ranking engine.
 */
object DuplicateFinderUseCase {

    const val EXACT_DISTANCE_MAX = 2
    const val SIMILAR_DISTANCE_MAX = PerceptualHash.DEFAULT_DUPLICATE_HAMMING_THRESHOLD

    fun findDuplicateGroups(
        mediaItems: List<MediaItem>,
        sharpnessScores: Map<Long, Float> = emptyMap(),
        maxDistance: Int = SIMILAR_DISTANCE_MAX,
    ): List<DuplicateGroup> {
        val candidates = mediaItems.filter {
            !it.isTrashed && it.mediaType == MediaType.IMAGE && it.dHash != null
        }
        if (candidates.size < 2) return emptyList()

        // Bucket by bitCount for fast pruning: if |popcnt(a) - popcnt(b)| > maxDistance, hamming > maxDistance.
        val popCountBuckets = Array(65) { ArrayList<Int>() }
        val hashes = LongArray(candidates.size)
        val aspects = FloatArray(candidates.size)
        for (i in candidates.indices) {
            val item = candidates[i]
            val h = item.dHash!!
            hashes[i] = h
            aspects[i] = if (item.height > 0 && item.width > 0) {
                item.width.toFloat() / item.height.toFloat()
            } else {
                0f
            }
            popCountBuckets[java.lang.Long.bitCount(h)].add(i)
        }

        val parent = IntArray(candidates.size) { it }
        fun findRoot(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) {
                parent[cur] = parent[parent[cur]]
                cur = parent[cur]
            }
            return cur
        }
        fun union(a: Int, b: Int) {
            val ra = findRoot(a)
            val rb = findRoot(b)
            if (ra != rb) parent[rb] = ra
        }

        val minPairDistance = HashMap<Long, Int>()
        for (i in candidates.indices) {
            val hA = hashes[i]
            val pcA = java.lang.Long.bitCount(hA)
            val aspA = aspects[i]
            val lo = (pcA - maxDistance).coerceAtLeast(0)
            val hi = (pcA + maxDistance).coerceAtMost(64)
            for (pc in lo..hi) {
                val bucket = popCountBuckets[pc]
                for (j in bucket) {
                    if (j <= i) continue
                    val aspB = aspects[j]
                    if (aspA > 0f && aspB > 0f && abs(aspA - aspB) > 0.25f) continue
                    val dist = PerceptualHash.hammingDistance(hA, hashes[j])
                    if (dist <= maxDistance) {
                        union(i, j)
                        val pairKey = (i.toLong() shl 32) or (j.toLong() and 0xFFFFFFFFL)
                        minPairDistance[pairKey] = dist
                    }
                }
            }
        }

        val components = LinkedHashMap<Int, MutableList<Int>>()
        for (i in candidates.indices) {
            components.getOrPut(findRoot(i)) { ArrayList() }.add(i)
        }

        return components.values
            .filter { it.size >= 2 }
            .map { memberIndices ->
                val groupItems = memberIndices.map { candidates[it] }
                var maxDistSeen = 0
                for (aPos in memberIndices.indices) {
                    for (bPos in aPos + 1 until memberIndices.size) {
                        val idxA = minOf(memberIndices[aPos], memberIndices[bPos])
                        val idxB = maxOf(memberIndices[aPos], memberIndices[bPos])
                        val d = minPairDistance[(idxA.toLong() shl 32) or (idxB.toLong() and 0xFFFFFFFFL)]
                            ?: PerceptualHash.hammingDistance(hashes[idxA], hashes[idxB])
                        if (d > maxDistSeen) maxDistSeen = d
                    }
                }
                val kind = if (maxDistSeen <= EXACT_DISTANCE_MAX) {
                    DuplicateGroupKind.EXACT_OR_NEAR
                } else {
                    DuplicateGroupKind.SIMILAR_SHOT
                }
                val ranked = groupItems.sortedByDescending { qualityScore(it, sharpnessScores) }
                val bestId = ranked.first().id
                val reclaimBytes = ranked.drop(1)
                    .filter { !it.isFavorite }
                    .sumOf { it.sizeBytes.coerceAtLeast(0L) }
                DuplicateGroup(
                    id = ranked.joinToString("_") { it.id.toString() },
                    kind = kind,
                    bestItemId = bestId,
                    items = ranked,
                    reclaimableBytes = reclaimBytes,
                )
            }
            .sortedWith(
                compareByDescending<DuplicateGroup> { it.kind == DuplicateGroupKind.EXACT_OR_NEAR }
                    .thenByDescending { it.reclaimableBytes },
            )
    }

    fun defaultDeleteSelection(groups: List<DuplicateGroup>): Set<Long> {
        val out = LinkedHashSet<Long>()
        for (group in groups) {
            for (item in group.items) {
                if (item.id != group.bestItemId && !item.isFavorite) {
                    out.add(item.id)
                }
            }
        }
        return out
    }

    fun calculateReclaimableBytes(itemsById: Map<Long, MediaItem>, selectedIds: Set<Long>): Long =
        selectedIds.sumOf { id -> itemsById[id]?.sizeBytes?.coerceAtLeast(0L) ?: 0L }

    fun qualityScore(item: MediaItem, sharpnessScores: Map<Long, Float>): Double {
        val favoriteWeight = if (item.isFavorite) 1_000_000_000.0 else 0.0
        val pixelCount = (item.width.toLong().coerceAtLeast(1L) * item.height.toLong().coerceAtLeast(1L)).toDouble()
        val sharpness = (sharpnessScores[item.id] ?: 0f).toDouble() * 180_000.0
        val bytesBonus = item.sizeBytes.coerceAtLeast(0L) * 0.05
        return favoriteWeight + pixelCount + sharpness + bytesBonus
    }
}
