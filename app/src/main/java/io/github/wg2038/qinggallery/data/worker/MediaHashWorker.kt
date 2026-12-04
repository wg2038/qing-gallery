package io.github.wg2038.qinggallery.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.wg2038.qinggallery.QingGalleryApp
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.media.BitmapHashExtractor

/**
 * Background incremental worker computing 64-bit perceptual dHashes for images
 * to power smart Photo Stacks and duplicate detection.
 */
class MediaHashWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val snapshot = MediaPermissionChecker.readSnapshot(applicationContext)
        if (!snapshot.canBrowseLibrary) return Result.success()

        val app = applicationContext as? QingGalleryApp ?: return Result.failure()
        val mediaRepo = app.container.mediaRepository

        val batch = mediaRepo.getImagesMissingDHash(limit = 150)
        for (item in batch) {
            if (isStopped) break
            val hash = BitmapHashExtractor.computeDHash(applicationContext, item)
            if (hash != null) {
                mediaRepo.updateDHash(item.id, hash)
            }
        }
        if (!isStopped && batch.size >= 150) {
            enqueueIncremental(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "qing_media_dhash_indexer"

        fun enqueueIncremental(context: Context) {
            if (!WorkManager.isInitialized()) return
            val request = OneTimeWorkRequestBuilder<MediaHashWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
