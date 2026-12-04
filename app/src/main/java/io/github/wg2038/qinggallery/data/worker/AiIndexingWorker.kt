package io.github.wg2038.qinggallery.data.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.wg2038.qinggallery.QingGalleryApp
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import kotlinx.coroutines.flow.first

/**
 * Throttled local-only AI background worker performing Chinese OCR and Face detection/embedding.
 * Respects user AI indexing preferences, battery/charging constraints, hidden folders, and
 * Locked Vault isolation (`filesDir/locked_vault/` never enters `media_items`).
 */
class AiIndexingWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val snapshot = MediaPermissionChecker.readSnapshot(applicationContext)
        if (!snapshot.canBrowseLibrary) return Result.success()

        val app = applicationContext as? QingGalleryApp ?: return Result.failure()
        val settings = app.container.preferencesRepository.settings.first()
        if (!settings.localAiIndexingEnabled) return Result.success()

        val aiRepo = app.container.aiRepository
        val ocrProcessed = aiRepo.runIncrementalOcrBatch(limit = OCR_BATCH_SIZE)
        val faceProcessed = if (!isStopped) aiRepo.runIncrementalFaceBatch(limit = FACE_BATCH_SIZE) else 0

        if (!isStopped && (ocrProcessed >= OCR_BATCH_SIZE || faceProcessed >= FACE_BATCH_SIZE)) {
            enqueueIncremental(
                context = applicationContext,
                requireCharging = settings.aiRequireCharging,
                chainContinuation = true,
            )
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "qing_local_ai_indexer"
        private const val OCR_BATCH_SIZE = 20
        private const val FACE_BATCH_SIZE = 15

        fun enqueueIncremental(
            context: Context,
            requireCharging: Boolean = false,
            chainContinuation: Boolean = false,
        ) {
            if (!WorkManager.isInitialized()) return
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(requireCharging)
                .build()
            val request = OneTimeWorkRequestBuilder<AiIndexingWorker>()
                .setConstraints(constraints)
                .build()
            val policy = if (chainContinuation) {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            } else {
                ExistingWorkPolicy.KEEP
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                policy,
                request,
            )
        }
    }
}
