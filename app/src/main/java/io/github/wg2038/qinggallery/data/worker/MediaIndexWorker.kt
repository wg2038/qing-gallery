package io.github.wg2038.qinggallery.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.wg2038.qinggallery.QingGalleryApp
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker

/**
 * WorkManager worker performing background incremental MediaStore indexing into Room + FTS5.
 */
class MediaIndexWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val snapshot = MediaPermissionChecker.readSnapshot(applicationContext)
        if (!snapshot.canBrowseLibrary) return Result.success()

        val app = applicationContext as? QingGalleryApp ?: return Result.failure()
        app.container.mediaRepository.syncWithMediaStore(forceFullScan = false)
        ReverseGeocodeWorker.enqueueIncremental(applicationContext)
        AiIndexingWorker.enqueueIncremental(applicationContext)
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "qing_media_incremental_sync"

        fun enqueueOneTime(context: Context) {
            if (!WorkManager.isInitialized()) return
            val request = OneTimeWorkRequestBuilder<MediaIndexWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
