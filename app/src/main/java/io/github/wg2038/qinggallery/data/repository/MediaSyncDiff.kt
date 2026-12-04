package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp
import io.github.wg2038.qinggallery.domain.model.MediaItem

data class MediaSyncDelta(
    val upserts: List<MediaItem>,
    val removedIds: List<Long>,
) {
    val hasChanges: Boolean
        get() = upserts.isNotEmpty() || removedIds.isNotEmpty()
}

/**
 * Pure incremental diff calculator comparing a fresh MediaStore snapshot against cached Room stamps.
 */
object MediaSyncDiffCalculator {

    fun calculate(
        scanned: List<MediaItem>,
        existingStamps: List<MediaSyncStamp>,
        forceFullReplace: Boolean = false,
    ): MediaSyncDelta {
        val stampById = existingStamps.associateBy { it.id }
        val scannedIds = HashSet<Long>(scanned.size)
        val upserts = ArrayList<MediaItem>()

        for (item in scanned) {
            scannedIds.add(item.id)
            val existing = stampById[item.id]
            val changed = forceFullReplace ||
                existing == null ||
                existing.dateModifiedSeconds != item.dateModifiedSeconds ||
                existing.isFavorite != item.isFavorite ||
                existing.isTrashed != item.isTrashed
            if (changed) {
                upserts.add(item)
            }
        }

        val removedIds = existingStamps
            .asSequence()
            .filter { it.id !in scannedIds }
            .map { it.id }
            .toList()

        return MediaSyncDelta(
            upserts = upserts,
            removedIds = removedIds,
        )
    }
}
