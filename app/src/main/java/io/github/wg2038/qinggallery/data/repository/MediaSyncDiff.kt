package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.data.local.entity.MediaSyncStamp

/**
 * Ids requiring a row upsert plus ids that vanished from MediaStore.
 */
data class MediaSyncDelta(
    val upsertIds: List<Long>,
    val removedIds: List<Long>,
) {
    val hasChanges: Boolean
        get() = upsertIds.isNotEmpty() || removedIds.isNotEmpty()
}

/**
 * Pure incremental diff calculator comparing a fresh MediaStore stamp snapshot against
 * cached Room stamps. Only ids are returned so the caller hydrates changed rows alone.
 */
object MediaSyncDiffCalculator {

    fun calculate(
        scannedStamps: List<MediaSyncStamp>,
        existingStamps: List<MediaSyncStamp>,
        forceFullReplace: Boolean = false,
        preserveAlreadyHidden: Boolean = false,
    ): MediaSyncDelta {
        val existingById = existingStamps.associateBy { it.id }
        val scannedIds = HashSet<Long>(scannedStamps.size)
        val upsertIds = ArrayList<Long>()

        for (stamp in scannedStamps) {
            if (!scannedIds.add(stamp.id)) continue
            val existing = existingById[stamp.id]
            val changed = forceFullReplace ||
                existing == null ||
                existing.dateModifiedSeconds != stamp.dateModifiedSeconds ||
                existing.generationModified != stamp.generationModified ||
                existing.isFavorite != stamp.isFavorite ||
                existing.isTrashed != stamp.isTrashed ||
                existing.partialHidden != stamp.partialHidden ||
                existing.dateTakenProbed != stamp.dateTakenProbed
            if (changed) {
                upsertIds.add(stamp.id)
            }
        }

        val removedIds = existingStamps
            .asSequence()
            .filter { !(preserveAlreadyHidden && it.partialHidden) }
            .map { it.id }
            .filter { it !in scannedIds }
            .distinct()
            .toList()

        return MediaSyncDelta(
            upsertIds = upsertIds,
            removedIds = removedIds,
        )
    }
}
