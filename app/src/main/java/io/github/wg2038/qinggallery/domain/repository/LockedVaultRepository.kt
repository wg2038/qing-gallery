package io.github.wg2038.qinggallery.domain.repository

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Physically isolated encrypted vault repository storing Locked Folder media strictly inside
 * app-private `filesDir/locked_vault/` and completely invisible to Room public media tables.
 */
interface LockedVaultRepository {
    fun observeVaultItems(): Flow<List<VaultMediaItem>>

    suspend fun refreshFromDisk()

    suspend fun stageEncryptMedia(items: List<MediaItem>): List<VaultMediaItem>

    suspend fun stageEncryptMediaDetailed(items: List<MediaItem>): List<Pair<MediaItem, VaultMediaItem>>

    suspend fun rollbackStaged(vaultIds: List<String>)

    suspend fun restoreToPublicGallery(items: List<VaultMediaItem>): Int

    suspend fun deletePermanently(vaultIds: List<String>)

    suspend fun decryptThumbnailBytes(vaultId: String): ByteArray?

    suspend fun decryptMediaBytes(vaultId: String): ByteArray?

    fun getEncryptedBlobFile(vaultId: String): File
}
