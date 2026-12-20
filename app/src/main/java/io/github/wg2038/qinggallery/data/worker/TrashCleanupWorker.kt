package io.github.wg2038.qinggallery.data.worker

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.wg2038.qinggallery.QingGalleryApp
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.usecase.TrashCleanupUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager job enforcing in-app trash retention limits.
 * Safely removes app-owned expired trash directly via ContentResolver and tracks any
 * external scoped-storage expired items awaiting system confirmation in the Trash UI.
 */
class TrashCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = workMutex.withLock {
        if (isStopped) return@withLock Result.success()
        val snapshot = MediaPermissionChecker.readSnapshot(applicationContext)
        if (!snapshot.canBrowseLibrary) return@withLock Result.success()

        val app = applicationContext as? QingGalleryApp ?: return@withLock Result.failure()
        val container = app.container
        val retentionDays = container.preferencesRepository.trashRetentionDays.first()
        if (retentionDays <= 0) {
            return@withLock Result.success()
        }

        container.mediaRepository.syncWithMediaStore(forceFullScan = false)
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val clockPrefs = applicationContext.getSharedPreferences(CLOCK_PREFS_NAME, Context.MODE_PRIVATE)
        val lastTrustedWall = clockPrefs.getLong(KEY_LAST_TRUSTED_WALL_MS, -1L).takeIf { it > 0L }
        val lastTrustedElapsed = clockPrefs.getLong(KEY_LAST_TRUSTED_ELAPSED_MS, -1L).takeIf { it >= 0L }
        if (
            TrashCleanupUseCase.isAbnormalForwardClockJump(
                nowMillis = nowWall,
                lastTrustedClockMillis = lastTrustedWall,
                nowElapsedMillis = nowElapsed,
                lastTrustedElapsedMillis = lastTrustedElapsed,
            )
        ) {
            Log.w(
                TAG,
                "Skipping automatic trash cleanup due to abnormal forward clock jump " +
                    "(now=$nowWall, lastTrusted=$lastTrustedWall, nowElapsed=$nowElapsed, lastElapsed=$lastTrustedElapsed)",
            )
            return@withLock Result.success()
        }
        if (nowWall > 0L && (lastTrustedWall == null || nowWall >= lastTrustedWall)) {
            clockPrefs.edit {
                putLong(KEY_LAST_TRUSTED_WALL_MS, nowWall)
                putLong(KEY_LAST_TRUSTED_ELAPSED_MS, nowElapsed)
            }
        }
        val trashed = container.mediaRepository.getTrashedMedia()
        val expired = TrashCleanupUseCase.findExpiredTrashedItems(
            items = trashed,
            retentionDays = retentionDays,
            nowMillis = nowWall,
            lastTrustedClockMillis = lastTrustedWall,
            nowElapsedMillis = nowElapsed,
            lastTrustedElapsedMillis = lastTrustedElapsed,
        )
        if (expired.isEmpty()) {
            return@withLock Result.success()
        }

        val deletedIds = mutableListOf<Long>()
        val resolver = applicationContext.contentResolver
        for (item in expired) {
            if (isStopped) break
            val itemUri = item.contentUri.toUri()
            try {
                // Expired items are trashed by definition: the plain delete
                // would match 0 rows. MATCH_ONLY restricts the delete to
                // still-trashed rows, so an item restored externally since
                // the last sync is never permanently deleted. Items this app
                // does not own require the system delete prompt, so leave
                // them for MediaStore's own trash retention.
                val affected = resolver.delete(itemUri, SystemMediaRequests.matchTrashedOnlyArgs())
                if (affected > 0) {
                    deletedIds.add(item.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                // Non-owned row: needs user confirmation; leave it in place.
            } catch (_: Exception) {
                // Transient provider failure; the next daily pass retries.
            }
        }

        if (deletedIds.isNotEmpty()) {
            container.mediaRepository.removeDeletedIds(deletedIds)
        }
        Result.success()
    }

    companion object {
        private const val TAG = "TrashCleanupWorker"
        private const val CLOCK_PREFS_NAME = "qing_trash_cleanup_clock"
        private const val KEY_LAST_TRUSTED_WALL_MS = "last_trusted_wall_ms"
        private const val KEY_LAST_TRUSTED_ELAPSED_MS = "last_trusted_elapsed_ms"
        private const val PERIODIC_WORK_NAME = "qing_trash_retention_cleanup"
        private const val ONE_TIME_WORK_NAME = "qing_trash_retention_check_once"

        // Serializes overlapping runs across the periodic and one-time cleanup queues.
        private val workMutex = Mutex()

        fun schedulePeriodic(context: Context) {
            if (!WorkManager.isInitialized()) return
            val request = PeriodicWorkRequestBuilder<TrashCleanupWorker>(1, TimeUnit.DAYS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun enqueueCheckOnce(context: Context) {
            if (!WorkManager.isInitialized()) return
            val request = OneTimeWorkRequestBuilder<TrashCleanupWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
