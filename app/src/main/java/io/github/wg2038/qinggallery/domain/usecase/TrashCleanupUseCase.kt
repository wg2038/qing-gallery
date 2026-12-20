package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem

/**
 * Pure trash retention calculator determining expired trashed media.
 */
object TrashCleanupUseCase {

    private const val MILLIS_PER_DAY = 86_400_000L

    /** Tolerates minor NTP/timezone adjustments while rejecting abnormal same-boot forward jumps. */
    const val MAX_SAME_BOOT_CLOCK_JUMP_MILLIS = 24L * 60L * 60L * 1000L

    /** Across reboots (where elapsedRealtime resets), reject extreme single-step forward jumps. */
    const val MAX_CROSS_BOOT_CLOCK_JUMP_MILLIS = 180L * MILLIS_PER_DAY

    fun isAbnormalForwardClockJump(
        nowMillis: Long,
        lastTrustedClockMillis: Long?,
        nowElapsedMillis: Long? = null,
        lastTrustedElapsedMillis: Long? = null,
    ): Boolean {
        if (nowMillis <= 0L) return true
        if (lastTrustedClockMillis == null || lastTrustedClockMillis <= 0L) return false
        val sameBoot = nowElapsedMillis != null &&
            lastTrustedElapsedMillis != null &&
            nowElapsedMillis >= lastTrustedElapsedMillis
        return if (sameBoot) {
            val elapsedDelta = nowElapsedMillis - lastTrustedElapsedMillis
            if (lastTrustedClockMillis > Long.MAX_VALUE - elapsedDelta) return false
            val expectedWall = lastTrustedClockMillis + elapsedDelta
            nowMillis > expectedWall && (nowMillis - expectedWall) > MAX_SAME_BOOT_CLOCK_JUMP_MILLIS
        } else {
            nowMillis > lastTrustedClockMillis &&
                (nowMillis - lastTrustedClockMillis) > MAX_CROSS_BOOT_CLOCK_JUMP_MILLIS
        }
    }

    fun findExpiredTrashedItems(
        items: List<MediaItem>,
        retentionDays: Int,
        nowMillis: Long,
        lastTrustedClockMillis: Long? = null,
        nowElapsedMillis: Long? = null,
        lastTrustedElapsedMillis: Long? = null,
    ): List<MediaItem> {
        if (retentionDays <= 0) return emptyList()
        if (
            isAbnormalForwardClockJump(
                nowMillis = nowMillis,
                lastTrustedClockMillis = lastTrustedClockMillis,
                nowElapsedMillis = nowElapsedMillis,
                lastTrustedElapsedMillis = lastTrustedElapsedMillis,
            )
        ) {
            return emptyList()
        }
        val cutoffMillis = retentionDays.toLong() * MILLIS_PER_DAY
        return items.filter { item ->
            if (!item.isTrashed) return@filter false
            val trashedAt = item.trashedAtMillis?.takeIf { it > 0L }
                ?: return@filter false
            if (trashedAt > nowMillis) return@filter false
            (nowMillis - trashedAt) >= cutoffMillis
        }
    }
}
