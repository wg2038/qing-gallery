package io.github.wg2038.qinggallery.data.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface UpdateInstallState {
    data object Idle : UpdateInstallState
    data object Checking : UpdateInstallState
    data class UpToDate(val currentVersion: String) : UpdateInstallState
    data class UpdateAvailable(
        val release: GitHubReleaseInfo,
        val apkAsset: GitHubReleaseAsset?,
    ) : UpdateInstallState
    data class Downloading(
        val release: GitHubReleaseInfo,
        val asset: GitHubReleaseAsset,
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : UpdateInstallState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(
        val release: GitHubReleaseInfo,
        val apkFile: File,
    ) : UpdateInstallState
    data class Error(val message: String) : UpdateInstallState
}

/**
 * Handles streaming APK downloads, ZIP/SHA-256 integrity checks, `REQUEST_INSTALL_PACKAGES`
 * capability checks, and launching the Android system package installer via [FileProvider].
 */
class UpdateManager(
    context: Context,
    private val dispatchers: DispatcherProvider,
) {
    private val appContext = context.applicationContext
    private val updatesDir: File = File(appContext.cacheDir, "updates").apply { mkdirs() }

    fun canInstallUnknownPackages(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()

    fun createInstallPermissionSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = "package:${appContext.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun downloadAndVerifyApk(
        release: GitHubReleaseInfo,
        asset: GitHubReleaseAsset,
    ): Flow<UpdateInstallState> = flow {
        val safeTag = release.tagName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val destFile = File(updatesDir, "qing_${safeTag}.apk")
        val tempFile = File(updatesDir, "qing_${safeTag}.apk.part")

        emit(UpdateInstallState.Downloading(release, asset, 0L, asset.sizeBytes))

        try {
            downloadFileWithProgress(
                url = asset.downloadUrl,
                targetFile = tempFile,
                expectedSize = asset.sizeBytes,
                onProgress = { downloaded, total ->
                    emit(UpdateInstallState.Downloading(release, asset, downloaded, total))
                },
            )

            if (!verifyApkMagicHeader(tempFile)) {
                tempFile.delete()
                emit(UpdateInstallState.Error("Invalid APK archive header"))
                return@flow
            }
            val expectedSha = asset.sha256Digest
            if (!expectedSha.isNullOrBlank()) {
                val actualSha = computeSha256Hex(tempFile)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    tempFile.delete()
                    emit(UpdateInstallState.Error("APK SHA-256 verification failed"))
                    return@flow
                }
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            emit(UpdateInstallState.ReadyToInstall(release = release, apkFile = destFile))
        } catch (t: Throwable) {
            tempFile.delete()
            emit(UpdateInstallState.Error(t.message ?: "Download failed"))
        }
    }.flowOn(dispatchers.io)

    private suspend fun downloadFileWithProgress(
        url: String,
        targetFile: File,
        expectedSize: Long,
        onProgress: suspend (Long, Long) -> Unit,
    ) {
        var currentUrl = url
        var conn: HttpURLConnection? = null
        try {
            repeat(5) {
                val activeConn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "QingGallery-Android/${BuildConfig.VERSION_NAME}")
                }
                conn = activeConn
                val code = activeConn.responseCode
                if (code in 300..399) {
                    currentUrl = activeConn.getHeaderField("Location") ?: error("Redirect missing Location")
                    activeConn.disconnect()
                    conn = null
                } else {
                    if (code !in 200..299) error("HTTP $code")
                    val total = activeConn.contentLengthLong.takeIf { it > 0L } ?: expectedSize
                    val buf = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastEmit = 0L
                    activeConn.inputStream.use { input ->
                        FileOutputStream(targetFile).use { output ->
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || downloaded == total) {
                                    lastEmit = now
                                    onProgress(downloaded, total)
                                }
                            }
                        }
                    }
                    return
                }
            }
            error("Too many redirects")
        } finally {
            conn?.disconnect()
        }
    }

    private fun verifyApkMagicHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 64L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val magic = ByteArray(4)
                fis.read(magic) == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    private fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
