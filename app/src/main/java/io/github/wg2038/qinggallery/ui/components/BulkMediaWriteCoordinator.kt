package io.github.wg2038.qinggallery.ui.components

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.ExifStripper
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaWriteGateway
import io.github.wg2038.qinggallery.data.mediastore.resolveConfirmedWriteItems
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Canonical write operations supported by [BulkMediaWriteCoordinator]. */
internal enum class BulkMediaWriteKind {
    FAVORITE,
    UNFAVORITE,
    TRASH,
    RESTORE,
    DELETE_FOREVER,
}

/**
 * Coordinates direct `MANAGE_MEDIA` writes, chunked system `IntentSender` fallback batches,
 * trash undo tracking, and share preparation for multi-select media grids.
 */
internal class BulkMediaWriteCoordinator<A>(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val writeGateway: SystemMediaWriteGateway,
    private val kindOf: (A) -> BulkMediaWriteKind,
    private val fallbackPoolProvider: () -> List<MediaItem>,
    private val onLaunchSystemIntentSender: (IntentSender, A, List<Long>) -> Unit,
    private val onShowMessage: (Int) -> Unit,
    private val onShowTrashUndoSnackbar: (List<MediaItem>) -> Unit,
    private val onLaunchShareChooser: (List<MediaItem>, List<Uri>) -> Unit,
    private val onBatchCommitted: (action: A, targetIds: List<Long>, hasNextBatch: Boolean) -> Unit,
) {

    private data class PendingBatch<A>(
        val action: A,
        val uris: List<Uri>,
        val targetIds: List<Long>,
        val items: List<MediaItem>,
    )

    private var shareJob: Job? = null
    private var isSystemWriteActive: Boolean = false
    private var activeSystemWriteJob: Job? = null
    private var activeSystemWriteBatch: PendingBatch<A>? = null
    private val pendingSystemWriteQueue = ArrayDeque<PendingBatch<A>>()
    private val confirmedTrashedItems = mutableListOf<MediaItem>()

    fun isBulkWriteInFlight(): Boolean =
        isSystemWriteActive ||
            activeSystemWriteJob?.isActive == true ||
            pendingSystemWriteQueue.isNotEmpty()

    fun canManageMedia(): Boolean = writeGateway.canManageMedia(appContext)

    fun shareSelection(items: List<MediaItem>) {
        if (shareJob?.isActive == true || items.isEmpty()) return
        if (items.size > SystemMediaRequests.MAX_SHARE_BATCH_SIZE) {
            onShowMessage(R.string.share_prepare_failed)
            return
        }
        shareJob = scope.launch {
            try {
                val stripExif = preferencesRepository.stripExifOnShare.first()
                val prepared = ExifStripper.prepareShareSelection(
                    context = appContext,
                    items = items,
                    stripExifOnShare = stripExif,
                    dispatchers = dispatchers,
                )
                if (prepared.items.isNotEmpty()) {
                    onLaunchShareChooser(prepared.items, prepared.uris)
                } else {
                    onShowMessage(R.string.share_prepare_failed)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                onShowMessage(R.string.share_prepare_failed)
            }
        }
    }

    fun launch(
        items: List<MediaItem>,
        action: A,
        onAllDirectSucceeded: () -> Unit = {},
    ) {
        if (items.isEmpty() || isBulkWriteInFlight()) return
        isSystemWriteActive = true
        val kind = kindOf(action)
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        activeSystemWriteJob = scope.launch {
            var handedOffToSystemQueue = false
            try {
                val failedUris = if (writeGateway.canManageMedia(appContext)) {
                    withContext(dispatchers.io) { runDirectWrite(kind, uris) }
                } else {
                    uris
                }
                if (failedUris.isEmpty()) {
                    applyRepositoryState(kind, ids)
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    onAllDirectSucceeded()
                    return@launch
                }
                val failedUriSet = failedUris.toHashSet()
                val succeededItems = items.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                val failedItems = items.filterIndexed { index, _ -> uris[index] in failedUriSet }
                if (succeededItems.isNotEmpty()) {
                    applyRepositoryState(kind, succeededItems.map { it.id })
                    if (kind == BulkMediaWriteKind.TRASH) {
                        confirmedTrashedItems += succeededItems
                    }
                }
                handedOffToSystemQueue = enqueueAndLaunchSystemWrite(
                    action = action,
                    uris = failedItems.map { it.contentUri.toUri() },
                    ids = failedItems.map { it.id },
                    items = failedItems,
                )
                if (!handedOffToSystemQueue && confirmedTrashedItems.isNotEmpty()) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    onShowTrashUndoSnackbar(confirmedTrashedItems.toList())
                }
            } finally {
                if (!handedOffToSystemQueue) {
                    finishSystemWrite()
                }
            }
        }
    }

    fun handleSystemWriteResult(
        action: A,
        targetIds: List<Long>,
        approved: Boolean,
    ) {
        val kind = kindOf(action)
        if (!approved) {
            val trashedSoFar = if (kind == BulkMediaWriteKind.TRASH) {
                confirmedTrashedItems.toList()
            } else {
                emptyList()
            }
            finishSystemWrite()
            if (trashedSoFar.isNotEmpty()) {
                scope.launch {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    onShowTrashUndoSnackbar(trashedSoFar)
                }
            }
            return
        }

        val completedBatch = activeSystemWriteBatch
        activeSystemWriteBatch = null
        isSystemWriteActive = true
        activeSystemWriteJob = scope.launch {
            var handedOffToNextBatch = false
            try {
                val hasNextBatch = pendingSystemWriteQueue.firstOrNull()?.action == action
                applyRepositoryState(kind, targetIds)
                if (kind == BulkMediaWriteKind.TRASH) {
                    confirmedTrashedItems += resolveConfirmedWriteItems(
                        batchItems = completedBatch?.items.orEmpty(),
                        targetIds = targetIds,
                        fallbackPool = fallbackPoolProvider(),
                        fetchByIds = mediaRepository::getMediaByIds,
                    )
                }
                onBatchCommitted(action, targetIds, hasNextBatch)
                if (hasNextBatch) {
                    handedOffToNextBatch = launchNextQueuedSystemWrite()
                }
                if (!handedOffToNextBatch) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    if (kind == BulkMediaWriteKind.TRASH && confirmedTrashedItems.isNotEmpty()) {
                        onShowTrashUndoSnackbar(confirmedTrashedItems.toList())
                    }
                }
            } finally {
                if (!handedOffToNextBatch) {
                    finishSystemWrite()
                }
            }
        }
    }

    private fun runDirectWrite(kind: BulkMediaWriteKind, uris: List<Uri>): List<Uri> = when (kind) {
        BulkMediaWriteKind.FAVORITE -> writeGateway.tryDirectFavoriteFailedUris(appContext, uris, isFavorite = true)
        BulkMediaWriteKind.UNFAVORITE -> writeGateway.tryDirectFavoriteFailedUris(appContext, uris, isFavorite = false)
        BulkMediaWriteKind.TRASH -> writeGateway.tryDirectTrashFailedUris(appContext, uris, isTrashed = true)
        BulkMediaWriteKind.RESTORE -> writeGateway.tryDirectTrashFailedUris(appContext, uris, isTrashed = false)
        BulkMediaWriteKind.DELETE_FOREVER -> writeGateway.tryDirectDeleteFailedUris(appContext, uris)
    }

    private suspend fun applyRepositoryState(kind: BulkMediaWriteKind, ids: List<Long>) {
        when (kind) {
            BulkMediaWriteKind.FAVORITE -> mediaRepository.applyFavoriteState(ids, isFavorite = true)
            BulkMediaWriteKind.UNFAVORITE -> mediaRepository.applyFavoriteState(ids, isFavorite = false)
            BulkMediaWriteKind.TRASH -> mediaRepository.applyTrashedState(ids, isTrashed = true)
            BulkMediaWriteKind.RESTORE -> mediaRepository.applyTrashedState(ids, isTrashed = false)
            BulkMediaWriteKind.DELETE_FOREVER -> mediaRepository.removeDeletedIds(ids)
        }
    }

    private fun finishSystemWrite() {
        isSystemWriteActive = false
        activeSystemWriteBatch = null
        pendingSystemWriteQueue.clear()
        confirmedTrashedItems.clear()
    }

    private fun enqueueAndLaunchSystemWrite(
        action: A,
        uris: List<Uri>,
        ids: List<Long>,
        items: List<MediaItem>,
    ): Boolean {
        pendingSystemWriteQueue.clear()
        activeSystemWriteBatch = null
        val pairCount = minOf(uris.size, ids.size)
        if (pairCount == 0) return false
        val batchSize = SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE
        var offset = 0
        while (offset < pairCount) {
            val end = minOf(offset + batchSize, pairCount)
            pendingSystemWriteQueue.addLast(
                PendingBatch(
                    action = action,
                    uris = uris.subList(offset, end).toList(),
                    targetIds = ids.subList(offset, end).toList(),
                    items = if (items.size >= end) items.subList(offset, end).toList() else emptyList(),
                ),
            )
            offset = end
        }
        return launchNextQueuedSystemWrite()
    }

    private fun launchNextQueuedSystemWrite(): Boolean {
        val next = pendingSystemWriteQueue.removeFirstOrNull() ?: return false
        val sender = when (kindOf(next.action)) {
            BulkMediaWriteKind.FAVORITE -> writeGateway.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = true,
            )

            BulkMediaWriteKind.UNFAVORITE -> writeGateway.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = false,
            )

            BulkMediaWriteKind.TRASH -> writeGateway.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = true,
            )

            BulkMediaWriteKind.RESTORE -> writeGateway.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = false,
            )

            BulkMediaWriteKind.DELETE_FOREVER -> writeGateway.createDeleteIntentSender(
                context = appContext,
                uris = next.uris,
            )
        }
        if (sender == null) {
            pendingSystemWriteQueue.clear()
            activeSystemWriteBatch = null
            onShowMessage(R.string.viewer_action_failed)
            return false
        }
        activeSystemWriteBatch = next
        onLaunchSystemIntentSender(sender, next.action, next.targetIds)
        return true
    }
}
