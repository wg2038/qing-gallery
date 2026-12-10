package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem

/**
 * Pure trash retention calculator determining expired trashed media.
 */
object TrashCleanupUseCase {

    private const val MILLIS_PER_DAY = 86_400_000L

    fun findExpiredTrashedItems(
        items: List<MediaItem>,
        retentionDays: Int,
        nowMillis: Long,
    ): List<MediaItem> {
        if (retentionDays <= 0) return emptyList()
        val cutoffMillis = retentionDays.toLong() * MILLIS_PER_DAY
        return items.filter { item ->
            if (!item.isTrashed) return@filter false
            val trashedAt = item.trashedAtMillis?.takeIf { it > 0L }
                ?: item.dateModifiedSeconds.takeIf { it > 0L }?.times(1000L)
                ?: return@filter false
            (nowMillis - trashedAt) >= cutoffMillis
        }
    }
}
