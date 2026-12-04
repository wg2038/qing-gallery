package io.github.wg2038.qinggallery.data.vault

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import okio.Buffer

/**
 * Marker model passed to Coil `AsyncImage` to render an encrypted vault thumbnail strictly in memory.
 */
data class VaultThumbnailRequest(val vaultId: String)

class VaultThumbnailKeyer : Keyer<VaultThumbnailRequest> {
    override fun key(data: VaultThumbnailRequest, options: Options): String =
        "vault_thumb_${data.vaultId}"
}

class VaultThumbnailFetcher(
    private val data: VaultThumbnailRequest,
    private val options: Options,
    private val vaultRepository: LockedVaultRepository,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val bytes = vaultRepository.decryptThumbnailBytes(data.vaultId) ?: return null
        val buffer = Buffer().write(bytes)
        return SourceFetchResult(
            source = ImageSource(source = buffer, fileSystem = options.fileSystem),
            mimeType = "image/jpeg",
            dataSource = DataSource.MEMORY,
        )
    }

    class Factory(
        private val vaultRepository: LockedVaultRepository,
    ) : Fetcher.Factory<VaultThumbnailRequest> {
        override fun create(
            data: VaultThumbnailRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = VaultThumbnailFetcher(data, options, vaultRepository)
    }
}
