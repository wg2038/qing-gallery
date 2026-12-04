package io.github.wg2038.qinggallery.ui.vault

import android.content.Context
import android.content.IntentSender
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.flow.first

data class PendingVaultMove(
    val mediaIds: List<Long>,
    val stagedVaultIds: List<String>,
)

sealed interface VaultMovePrepResult {
    data object NeedsPinSetup : VaultMovePrepResult
    data object Failed : VaultMovePrepResult
    data class Ready(
        val pending: PendingVaultMove,
        val intentSender: IntentSender,
    ) : VaultMovePrepResult
}

/**
 * Shared atomic coordinator for moving public gallery media into the encrypted Locked Folder:
 * 1) Ensures a privacy PIN exists;
 * 2) Stages AES-GCM encrypted blobs & thumbnails in `filesDir/locked_vault/`;
 * 3) Requests OS `MediaStore.createDeleteRequest` to remove public originals;
 * 4) Commits Room cleanup on approval or rolls back staged vault files on cancellation.
 */
class VaultMoveCoordinator(
    private val appContext: Context,
    private val securityStore: SecurityPreferencesStore,
    private val vaultRepository: LockedVaultRepository,
    private val mediaRepository: MediaRepository,
    private val aiRepository: AiRepository? = null,
) {
    suspend fun prepareMove(items: List<MediaItem>): VaultMovePrepResult {
        if (items.isEmpty()) return VaultMovePrepResult.Failed
        val settings = securityStore.privacySettings.first()
        if (!settings.hasPin) {
            return VaultMovePrepResult.NeedsPinSetup
        }

        val staged = vaultRepository.stageEncryptMedia(items)
        if (staged.isEmpty()) return VaultMovePrepResult.Failed

        val uris = items.map { it.contentUri.toUri() }
        val sender = SystemMediaRequests.createDeleteIntentSender(appContext, uris)
        if (sender == null) {
            vaultRepository.rollbackStaged(staged.map { it.id })
            return VaultMovePrepResult.Failed
        }
        return VaultMovePrepResult.Ready(
            pending = PendingVaultMove(
                mediaIds = items.map { it.id },
                stagedVaultIds = staged.map { it.id },
            ),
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
