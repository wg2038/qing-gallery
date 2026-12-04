package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import kotlin.math.ceil

/**
 * Pure trash retention calculator determining expired trashed media and remaining days.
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
            val trashedAt = item.trashedAtMillis
                ?: item.dateModifiedSeconds.takeIf { it > 0L }?.times(1000L)
                ?: return@filter false
            (nowMillis - trashedAt) >= cutoffMillis
        }
    }

    fun remainingDays(
        item: MediaItem,
        retentionDays: Int,
        nowMillis: Long,
    ): Int? {
        if (!item.isTrashed || retentionDays <= 0) return null
        val trashedAt = item.trashedAtMillis
            ?: item.dateModifiedSeconds.takeIf { it > 0L }?.times(1000L)
            ?: return retentionDays
        val expireAt = trashedAt + retentionDays.toLong() * MILLIS_PER_DAY
        val remainingMillis = (expireAt - nowMillis).coerceAtLeast(0L)
        return ceil(remainingMillis.toDouble() / MILLIS_PER_DAY.toDouble()).toInt()
    }
}
