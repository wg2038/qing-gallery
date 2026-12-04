package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlin.math.abs

data class MediaStack(
    val representative: MediaItem,
    val items: List<MediaItem>,
) {
    val size: Int get() = items.size
    val isStack: Boolean get() = items.size > 1
}

/**
 * Collapses burst shots and perceptually similar rapid captures into Photo Stacks.
 */
class PhotoStackUseCase {

    fun groupStacks(
        sortedItemsDesc: List<MediaItem>,
        maxTimeGapMillis: Long = 3_500L,
        unhashedFallbackGapMillis: Long = 1_800L,
        maxHammingDistance: Int = PerceptualHash.DEFAULT_STACK_HAMMING_THRESHOLD,
    ): List<MediaStack> {
        if (sortedItemsDesc.isEmpty()) return emptyList()

        val result = ArrayList<MediaStack>(sortedItemsDesc.size)
        var currentGroup = mutableListOf(sortedItemsDesc.first())

        for (i in 1 until sortedItemsDesc.size) {
            val candidate = sortedItemsDesc[i]
            val prev = currentGroup.last()
            if (shouldStackTogether(prev, candidate, maxTimeGapMillis, unhashedFallbackGapMillis, maxHammingDistance)) {
                currentGroup.add(candidate)
            } else {
                result.add(finalizeStack(currentGroup))
                currentGroup = mutableListOf(candidate)
            }
        }
        result.add(finalizeStack(currentGroup))
        return result
    }

    private fun shouldStackTogether(
        newer: MediaItem,
        older: MediaItem,
        maxTimeGapMillis: Long,
        unhashedFallbackGapMillis: Long,
        maxHammingDistance: Int,
    ): Boolean {
        if (newer.mediaType != MediaType.IMAGE || older.mediaType != MediaType.IMAGE) return false
        if (newer.isAnimatedOrGif || older.isAnimatedOrGif) return false
        if (newer.bucketId != older.bucketId) return false

        val timeGap = abs(newer.effectiveDateMillis - older.effectiveDateMillis)
        if (timeGap > maxTimeGapMillis) return false

        if (!aspectRatiosCompatible(newer, older)) return false

        val hashA = newer.dHash
        val hashB = older.dHash
        return if (hashA != null && hashB != null) {
            PerceptualHash.areSimilar(hashA, hashB, maxHammingDistance)
        } else {
            timeGap <= unhashedFallbackGapMillis
        }
    }

    private fun aspectRatiosCompatible(a: MediaItem, b: MediaItem): Boolean {
        if (a.width <= 0 || a.height <= 0 || b.width <= 0 || b.height <= 0) return true
        val ratioA = a.width.toFloat() / a.height.toFloat()
        val ratioB = b.width.toFloat() / b.height.toFloat()
        return abs(ratioA - ratioB) <= 0.12f
    }

    private fun finalizeStack(group: List<MediaItem>): MediaStack {
        if (group.size == 1) {
            return MediaStack(representative = group.first(), items = group)
        }
        val best = pickBestShot(group)
        return MediaStack(representative = best, items = group)
    }

    /**
     * Picks the best representative: favors user-favorited shot, then highest pixel resolution,
     * then largest file size (typically sharper/less compressed), then newest capture.
     */
    fun pickBestShot(group: List<MediaItem>): MediaItem =
        group.maxWith(
            compareBy<MediaItem> { it.isFavorite }
                .thenBy { it.width.toLong() * it.height.toLong() }
                .thenBy { it.sizeBytes }
                .thenBy { it.effectiveDateMillis },
        )
}
