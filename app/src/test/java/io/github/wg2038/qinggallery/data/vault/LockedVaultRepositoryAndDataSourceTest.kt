package io.github.wg2038.qinggallery.data.vault

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.security.VaultChunkedCipher
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LockedVaultRepositoryAndDataSourceTest {

    private fun testDispatchers(): DispatcherProvider {
        val d = UnconfinedTestDispatcher()
        return object : DispatcherProvider {
            override val io: CoroutineDispatcher = d
            override val default: CoroutineDispatcher = d
            override val main: CoroutineDispatcher = d
        }
    }

    private fun testKeyProvider(context: Application): KeystoreVaultKeyProvider {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return object : KeystoreVaultKeyProvider(context) {
            override fun getOrCreateVaultKey(): SecretKey = key
        }
    }

    @Test
    fun `stageEncryptMediaDetailed ignores stale MediaItem sizeBytes and records real encrypted length`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        File(context.filesDir, "locked_vault").deleteRecursively()

        val actualBytes = ByteArray(150_000) { idx -> ((idx * 19 + 3) and 0xFF).toByte() }
        val srcFile = File.createTempFile("vault_src_", ".bin", context.cacheDir)
        srcFile.writeBytes(actualBytes)

        val authority = "test.qing.vault.stage"
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun query(u: Uri, p: Array<out String>?, s: String?, sa: Array<out String>?, so: String?): Cursor? = null
            override fun getType(u: Uri): String? = null
            override fun insert(u: Uri, v: ContentValues?): Uri? = null
            override fun delete(u: Uri, s: String?, sa: Array<out String>?): Int = 0
            override fun update(u: Uri, v: ContentValues?, s: String?, sa: Array<out String>?): Int = 0
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
                ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        provider.attachInfo(
            context,
            ProviderInfo().apply {
                this.authority = authority
                packageName = context.packageName
                name = "FakeVaultStageProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)

        try {
            val repo = LockedVaultRepositoryImpl(
                context = context,
                keyProvider = testKeyProvider(context),
                dispatchers = testDispatchers(),
            )
            val staleMedia = MediaItem(
                id = 55L,
                contentUri = "content://$authority/item55",
                displayName = "VID_55.mp4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                dateTakenMillis = 1_700_000_000_000L,
                dateAddedSeconds = 1_700_000_000L,
                dateModifiedSeconds = 1_700_000_000L,
                sizeBytes = 123L, // Intentionally stale/wrong MediaStore sizeBytes
                width = 1920,
                height = 1080,
                durationMillis = 5000L,
                bucketId = 1L,
                bucketName = "Camera",
                relativePath = "DCIM/Camera",
                isFavorite = false,
                isTrashed = false,
            )

            val staged = repo.stageEncryptMediaDetailed(listOf(staleMedia))
            assertEquals(1, staged.size)
            val vaultItem = staged.first().second
            assertEquals(actualBytes.size.toLong(), vaultItem.sizeBytes)
            assertArrayEquals(actualBytes, repo.decryptMediaBytes(vaultItem.id))

            // Manifest survives refreshFromDisk without leftover .tmp file
            repo.refreshFromDisk()
            assertEquals(1, repo.observeVaultItems().first().size)
            assertFalse(File(context.filesDir, "locked_vault/vault_index.qidx.tmp").exists())
        } finally {
            srcFile.delete()
            File(context.filesDir, "locked_vault").deleteRecursively()
        }
    }

    @Test
    fun `restoreToPublicGallery keeps vault file when openOutputStream is null or ciphertext is truncated`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        File(context.filesDir, "locked_vault").deleteRecursively()

        val payload = ByteArray(70_000) { idx -> (idx and 0xFF).toByte() }
        val srcFile = File.createTempFile("vault_restore_src_", ".bin", context.cacheDir)
        srcFile.writeBytes(payload)

        var allowOpenOutputStream = false
        val destFile = File.createTempFile("vault_restore_dest_", ".jpg", context.cacheDir)
        val deletedUris = mutableListOf<Uri>()
        var isPendingCleared = false

        val srcAuthority = "test.qing.vault.restore.src"
        val srcProvider = object : ContentProvider() {
            override fun onCreate() = true
            override fun query(u: Uri, p: Array<out String>?, s: String?, sa: Array<out String>?, so: String?): Cursor? = null
            override fun getType(u: Uri): String? = null
            override fun insert(u: Uri, v: ContentValues?): Uri? = null
            override fun delete(u: Uri, s: String?, sa: Array<out String>?): Int = 0
            override fun update(u: Uri, v: ContentValues?, s: String?, sa: Array<out String>?): Int = 0
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
                ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        srcProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = srcAuthority
                packageName = context.packageName
                name = "FakeVaultRestoreSrcProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal(srcAuthority, srcProvider)

        val mediaProvider = object : ContentProvider() {
            override fun onCreate() = true
            override fun query(u: Uri, p: Array<out String>?, s: String?, sa: Array<out String>?, so: String?): Cursor? = null
            override fun getType(u: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri =
                Uri.withAppendedPath(uri, "901")

            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
                deletedUris.add(uri)
                return 1
            }

            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
                if (values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 0) {
                    isPendingCleared = true
                }
                return 1
            }

            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                if (!allowOpenOutputStream) {
                    throw FileNotFoundException("Simulated openOutputStream failure")
                }
                return ParcelFileDescriptor.open(destFile, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE)
            }
        }
        mediaProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = MediaStore.AUTHORITY
                packageName = context.packageName
                name = "FakeMediaStoreProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, mediaProvider)

        try {
            val repo = LockedVaultRepositoryImpl(
                context = context,
                keyProvider = testKeyProvider(context),
                dispatchers = testDispatchers(),
            )
            val item = MediaItem(
                id = 77L,
                contentUri = "content://$srcAuthority/item77",
                displayName = "IMG_77.jpg",
                mimeType = "image/jpeg",
                mediaType = MediaType.IMAGE,
                dateTakenMillis = 1_700_000_000_000L,
                dateAddedSeconds = 1_700_000_000L,
                dateModifiedSeconds = 1_700_000_000L,
                sizeBytes = payload.size.toLong(),
                width = 100,
                height = 100,
                durationMillis = 0L,
                bucketId = 1L,
                bucketName = "Camera",
                relativePath = "DCIM/Camera",
                isFavorite = false,
                isTrashed = false,
            )
            val vaultItem = repo.stageEncryptMedia(listOf(item)).single()
            val blobFile = repo.getEncryptedBlobFile(vaultItem.id)
            assertTrue(blobFile.exists())

            // Case 1: openOutputStream fails -> must NOT clear IS_PENDING, must NOT delete blob
            allowOpenOutputStream = false
            val failedCount = repo.restoreToPublicGallery(listOf(vaultItem))
            assertEquals(0, failedCount)
            assertFalse(isPendingCleared)
            assertEquals(1, deletedUris.size)
            assertTrue(blobFile.exists())
            assertEquals(1, repo.observeVaultItems().first().size)

            // Case 2: valid stream succeeds -> restores bytes, clears IS_PENDING, deletes vault blob
            allowOpenOutputStream = true
            val restoredCount = repo.restoreToPublicGallery(listOf(vaultItem))
            assertEquals(1, restoredCount)
            assertTrue(isPendingCleared)
            assertArrayEquals(payload, destFile.readBytes())
            assertFalse(blobFile.exists())
            assertTrue(repo.observeVaultItems().first().isEmpty())
        } finally {
            srcFile.delete()
            destFile.delete()
            File(context.filesDir, "locked_vault").deleteRecursively()
        }
    }

    @Test
    fun `VaultVideoDataSource closes RandomAccessFile on corrupt header and reads valid ranges cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        File(context.filesDir, "locked_vault").deleteRecursively()
        val keyProvider = testKeyProvider(context)
        val repo = LockedVaultRepositoryImpl(context, keyProvider, testDispatchers())

        val badId = "corrupt-video"
        val badFile = repo.getEncryptedBlobFile(badId).apply {
            parentFile?.mkdirs()
            writeBytes("BAD!".toByteArray())
        }
        val ds = VaultVideoDataSource(repo, keyProvider)

        var threwOnBadHeader = false
        try {
            ds.open(DataSpec("vault://locked/$badId".toUri()))
        } catch (_: IOException) {
            threwOnBadHeader = true
        }
        assertTrue(threwOnBadHeader)
        // Verify file is unlocked/closable and can be deleted cleanly
        assertTrue(badFile.delete())

        // Valid seek & bounded read
        val goodId = "valid-video"
        val goodPlain = ByteArray(10_000) { idx -> ((idx * 13) and 0xFF).toByte() }
        val goodFile = repo.getEncryptedBlobFile(goodId)
        VaultChunkedCipher.encryptStreamToFile(
            input = goodPlain.inputStream(),
            destFile = goodFile,
            key = keyProvider.getOrCreateVaultKey(),
            chunkSize = 4096,
        )

        val outOfRangeUri = "vault://locked/$goodId".toUri()
        var threwOutOfRange = false
        try {
            ds.open(DataSpec.Builder().setUri(outOfRangeUri).setPosition(20_000L).build())
        } catch (_: IOException) {
            threwOutOfRange = true
        }
        assertTrue(threwOutOfRange)

        val openedLen = ds.open(
            DataSpec.Builder()
                .setUri(outOfRangeUri)
                .setPosition(3500L)
                .setLength(2000L)
                .build(),
        )
        assertEquals(2000L, openedLen)
        val readBuf = ByteArray(2000)
        var total = 0
        while (total < readBuf.size) {
            val n = ds.read(readBuf, total, readBuf.size - total)
            if (n == C.RESULT_END_OF_INPUT) break
            total += n
        }
        ds.close()
        assertEquals(2000, total)
        assertArrayEquals(goodPlain.copyOfRange(3500, 5500), readBuf)
        assertTrue(goodFile.delete())
        File(context.filesDir, "locked_vault").deleteRecursively()
    }

    @Test
    fun `deletePermanently refuses to rewrite a damaged vault index`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val vaultDir = File(context.filesDir, "locked_vault")
        vaultDir.deleteRecursively()
        val keyProvider = testKeyProvider(context)
        val repo = LockedVaultRepositoryImpl(context, keyProvider, testDispatchers())

        val vaultId = "indexed-item"
        val blobFile = repo.getEncryptedBlobFile(vaultId).apply {
            parentFile?.mkdirs()
            VaultChunkedCipher.encryptStreamToFile(
                input = ByteArray(4_096) { idx -> (idx and 0xFF).toByte() }.inputStream(),
                destFile = this,
                key = keyProvider.getOrCreateVaultKey(),
                chunkSize = 1024,
            )
        }
        val thumbnailFile = File(vaultDir, "thumbs/$vaultId.qthumb").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(8))
        }
        val manifest = File(vaultDir, "vault_index.qidx")
        val encryptedManifest = VaultChunkedCipher.encryptBytes(
            VaultManifestCodec.encode(
                listOf(
                    io.github.wg2038.qinggallery.domain.model.VaultMediaItem(
                        id = vaultId,
                        displayName = "IMG_1.jpg",
                        mimeType = "image/jpeg",
                        mediaType = MediaType.IMAGE,
                        sizeBytes = 4_096L,
                        width = 64,
                        height = 64,
                        durationMillis = 0L,
                        originalDateMillis = 1_700_000_000_000L,
                        lockedAtMillis = 1_700_000_000_000L,
                    ),
                ),
            ),
            key = keyProvider.getOrCreateVaultKey(),
        )
        manifest.writeBytes(encryptedManifest)

        // Corrupt the authenticated payload while leaving a plausible header behind.
        manifest.writeBytes(encryptedManifest.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })

        val failure = runCatching { repo.deletePermanently(listOf(vaultId)) }.exceptionOrNull()

        assertTrue(failure is VaultIndexCorruptException)
        assertTrue("blob must survive a refused delete", blobFile.exists())
        assertTrue("thumbnail must survive a refused delete", thumbnailFile.exists())
        assertEquals(
            "index must not be rewritten",
            encryptedManifest.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }.size,
            manifest.length().toInt(),
        )

        File(context.filesDir, "locked_vault").deleteRecursively()
    }
}
