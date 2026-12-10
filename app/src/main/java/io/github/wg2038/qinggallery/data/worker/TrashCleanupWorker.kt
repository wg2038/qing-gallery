package io.github.wg2038.qinggallery.data.worker

import android.content.Context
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

    override suspend fun doWork(): Result {
        val snapshot = MediaPermissionChecker.readSnapshot(applicationContext)
        if (!snapshot.canBrowseLibrary) return Result.success()

        val app = applicationContext as? QingGalleryApp ?: return Result.failure()
        val container = app.container
        val retentionDays = container.preferencesRepository.trashRetentionDays.first()
        if (retentionDays <= 0) {
            container.preferencesRepository.setPendingExpiredTrashCount(0)
            return Result.success()
        }

        container.mediaRepository.syncWithMediaStore(forceFullScan = false)
        val trashed = container.mediaRepository.getTrashedMedia()
        val expired = TrashCleanupUseCase.findExpiredTrashedItems(
            items = trashed,
            retentionDays = retentionDays,
            nowMillis = System.currentTimeMillis(),
        )
        if (expired.isEmpty()) {
            container.preferencesRepository.setPendingExpiredTrashCount(0)
            return Result.success()
        }

        val deletedIds = mutableListOf<Long>()
        var pendingExternalCount = 0
        for (item in expired) {
            val deleted = try {
                val resolver = applicationContext.contentResolver
                val itemUri = item.contentUri.toUri()
                // Expired items are trashed by definition: the plain delete
                // would match 0 rows. MATCH_ONLY restricts the delete to
                // still-trashed rows, so an item restored externally since
                // the last sync is never permanently deleted. A
                // SecurityException or 0 affected rows counts as pending.
                val affected = resolver.delete(itemUri, SystemMediaRequests.matchTrashedOnlyArgs())
                affected > 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                false
            } catch (e: Exception) {
                false
            }
            if (deleted) {
                deletedIds.add(item.id)
            } else {
                pendingExternalCount++
            }
        }

        if (deletedIds.isNotEmpty()) {
            container.mediaRepository.removeDeletedIds(deletedIds)
        }
        container.preferencesRepository.setPendingExpiredTrashCount(pendingExternalCount)
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "qing_trash_retention_cleanup"
        private const val ONE_TIME_WORK_NAME = "qing_trash_retention_check_once"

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
