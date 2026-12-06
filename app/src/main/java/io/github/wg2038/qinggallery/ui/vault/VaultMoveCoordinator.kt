package io.github.wg2038.qinggallery.ui.vault

import android.content.Context
import android.content.IntentSender
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class PendingVaultMove(
    val mediaIds: List<Long>,
    val stagedVaultIds: List<String>,
)

sealed interface VaultMovePrepResult {
    data object NeedsPinSetup : VaultMovePrepResult
    data object Failed : VaultMovePrepResult
    data class CompletedDirectly(val movedCount: Int) : VaultMovePrepResult
    data class Ready(
        val pending: PendingVaultMove,
        val intentSender: IntentSender,
    ) : VaultMovePrepResult
}

/**
 * Shared atomic coordinator for moving public gallery media into the encrypted Locked Folder:
 * 1) Ensures a privacy PIN exists;
 * 2) Stages AES-GCM encrypted blobs & thumbnails in `filesDir/locked_vault/`;
 * 3) If `MANAGE_MEDIA` is granted, deletes only successfully encrypted originals on [DispatcherProvider.io]
 *    and finishes immediately; otherwise requests OS `MediaStore.createDeleteRequest`;
 * 4) Commits Room cleanup on approval or rolls back staged vault files on cancellation.
 */
class VaultMoveCoordinator(
    private val appContext: Context,
    private val securityStore: SecurityPreferencesStore,
    private val vaultRepository: LockedVaultRepository,
    private val mediaRepository: MediaRepository,
    private val aiRepository: AiRepository? = null,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
) {
    suspend fun prepareMove(items: List<MediaItem>): VaultMovePrepResult {
        if (items.isEmpty()) return VaultMovePrepResult.Failed
        val settings = securityStore.privacySettings.first()
        if (!settings.hasPin) {
            return VaultMovePrepResult.NeedsPinSetup
        }

        val stagedEntries = vaultRepository.stageEncryptMediaDetailed(items)
        if (stagedEntries.isEmpty()) return VaultMovePrepResult.Failed

        val succeededItems = stagedEntries.map { it.first }
        val stagedVaultIds = stagedEntries.map { it.second.id }
        val pending = PendingVaultMove(
            mediaIds = succeededItems.map { it.id },
            stagedVaultIds = stagedVaultIds,
        )
        val uris = succeededItems.map { it.contentUri.toUri() }

        if (SystemMediaRequests.canManageMedia(appContext)) {
            val deletedDirectly = withContext(dispatchers.io) {
                SystemMediaRequests.tryDirectDelete(appContext, uris)
            }
            if (deletedDirectly) {
                val moved = finishMove(pending, approved = true)
                return VaultMovePrepResult.CompletedDirectly(movedCount = moved)
            }
        }

        val sender = SystemMediaRequests.createDeleteIntentSender(appContext, uris)
        if (sender == null) {
            vaultRepository.rollbackStaged(stagedVaultIds)
            return VaultMovePrepResult.Failed
        }
        return VaultMovePrepResult.Ready(
            pending = pending,
            intentSender = sender,
        )
    }

    suspend fun saveNewPin(pin: String): Boolean = securityStore.saveNewPin(pin)

    suspend fun finishMove(pending: PendingVaultMove, approved: Boolean): Int {
        return if (approved) {
            mediaRepository.removeDeletedIds(pending.mediaIds)
            aiRepository?.purgeMediaIds(pending.mediaIds)
            mediaRepository.syncWithMediaStore(forceFullScan = false)
            pending.stagedVaultIds.size
        } else {
            vaultRepository.rollbackStaged(pending.stagedVaultIds)
            0
        }
    }
}
