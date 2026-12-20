package io.github.wg2038.qinggallery.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface UpdateInstallState {
    data object Idle : UpdateInstallState
    data object Checking : UpdateInstallState
    data class UpToDate(val currentVersion: String) : UpdateInstallState
    data object NoReleases : UpdateInstallState
    data object CheckFailed : UpdateInstallState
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
    data class Error(
        val message: String,
        val reason: UpdateErrorReason = UpdateErrorReason.DOWNLOAD_FAILED,
        val detail: String? = null,
        val release: GitHubReleaseInfo? = null,
        val apkAsset: GitHubReleaseAsset? = null,
    ) : UpdateInstallState
}

enum class UpdateErrorReason {
    INVALID_APK_HEADER,
    SIGNATURE_MISMATCH,
    SHA256_MISMATCH,
    HTTP_ERROR,
    DOWNLOAD_FAILED,
}

private class UpdateHttpException(val statusCode: Int) : IOException("HTTP $statusCode")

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

    // Serializes whole download-verify-install cycles so two concurrent checks
    // cannot interleave writes to the same dest/temp APK paths.
    private val downloadMutex = Mutex()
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

        downloadMutex.withLock {
            var tempFile: File? = null
            try {
                emit(UpdateInstallState.Downloading(release, asset, 0L, asset.sizeBytes))
                if (!updatesDir.exists() && !updatesDir.mkdirs() && !updatesDir.isDirectory) {
                    throw IOException("Failed to create updates cache directory")
                }
                val activeTempFile = File.createTempFile("qing_${safeTag}_", ".apk.part", updatesDir)
                tempFile = activeTempFile

                downloadFileWithProgress(
                    url = asset.downloadUrl,
                    targetFile = activeTempFile,
                    expectedSize = asset.sizeBytes,
                    onProgress = { downloaded, total ->
                        emit(UpdateInstallState.Downloading(release, asset, downloaded, total))
                    },
                )

                if (!verifyApkMagicHeader(activeTempFile)) {
                    emit(
                        UpdateInstallState.Error(
                            message = "Invalid APK archive header",
                            reason = UpdateErrorReason.INVALID_APK_HEADER,
                            release = release,
                            apkAsset = asset,
                        ),
                    )
                    return@withLock
                }
                if (!verifyApkSigner(activeTempFile)) {
                    emit(
                        UpdateInstallState.Error(
                            message = "APK signature does not match the installed app",
                            reason = UpdateErrorReason.SIGNATURE_MISMATCH,
                            release = release,
                            apkAsset = asset,
                        ),
                    )
                    return@withLock
                }
                val expectedSha = asset.sha256Digest
                if (!expectedSha.isNullOrBlank()) {
                    val actualSha = computeSha256Hex(activeTempFile)
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        emit(
                            UpdateInstallState.Error(
                                message = "APK SHA-256 verification failed",
                                reason = UpdateErrorReason.SHA256_MISMATCH,
                                release = release,
                                apkAsset = asset,
                            ),
                        )
                        return@withLock
                    }
                }

                try {
                    if (destFile.exists()) destFile.delete()
                    if (!activeTempFile.renameTo(destFile)) {
                        activeTempFile.copyTo(destFile, overwrite = true)
                        activeTempFile.delete()
                    }
                    tempFile = null
                } catch (t: Throwable) {
                    // The copy fallback may have left a half-written dest
                    // file behind; remove both temp and dest on any failure.
                    try {
                        activeTempFile.delete()
                    } catch (_: Throwable) {
                    }
                    try {
                        destFile.delete()
                    } catch (_: Throwable) {
                    }
                    throw t
                }
                purgeStaleUpdateFiles(updatesDir, keep = destFile)
                emit(UpdateInstallState.ReadyToInstall(release = release, apkFile = destFile))
            } catch (ce: CancellationException) {
                // The caller walked away (screen closed, new check started): stay silent instead of
                // reporting a bogus failure, but do keep cancellation propagating.
                throw ce
            } catch (http: UpdateHttpException) {
                emit(
                    UpdateInstallState.Error(
                        message = http.message ?: "HTTP ${http.statusCode}",
                        reason = UpdateErrorReason.HTTP_ERROR,
                        detail = "HTTP ${http.statusCode}",
                        release = release,
                        apkAsset = asset,
                    ),
                )
            } catch (t: Throwable) {
                emit(
                    UpdateInstallState.Error(
                        message = t.message ?: "Download failed",
                        reason = UpdateErrorReason.DOWNLOAD_FAILED,
                        detail = t.message?.takeIf { it.isNotBlank() },
                        release = release,
                        apkAsset = asset,
                    ),
                )
            } finally {
                tempFile?.let { file ->
                    try {
                        if (file.exists()) file.delete()
                    } catch (_: Throwable) {
                    }
                }
            }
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
                currentCoroutineContext().ensureActive()
                val parsedUrl = URL(currentUrl)
                validateAllowedHttpsUrl(parsedUrl)
                val activeConn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "QingGallery-Android/${BuildConfig.VERSION_NAME}")
                }
                conn = activeConn
                val code = activeConn.responseCode
                if (isRedirectStatusCode(code)) {
                    val location = activeConn.getHeaderField("Location")
                        ?: error("Redirect missing Location")
                    currentUrl = resolveHttpsRedirect(currentUrl, location)
                    activeConn.disconnect()
                    conn = null
                } else {
                    if (code !in 200..299) throw UpdateHttpException(code)
                    val total = activeConn.contentLengthLong.takeIf { it > 0L } ?: expectedSize
                    val buf = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastEmit = 0L
                    activeConn.inputStream.use { input ->
                        FileOutputStream(targetFile).use { output ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                downloaded += n
                                if (downloaded > MAX_APK_BYTES) {
                                    error("APK download exceeded the ${MAX_APK_BYTES} byte limit")
                                }
                                output.write(buf, 0, n)
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || downloaded == total) {
                                    lastEmit = now
                                    onProgress(downloaded, total)
                                }
                            }
                        }
                    }
                    val reportedLength = activeConn.contentLengthLong
                    if (reportedLength > 0L && downloaded != reportedLength) {
                        throw IOException("Truncated APK download ($downloaded / $reportedLength bytes)")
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

    /**
     * Confirms the downloaded archive is the same package signed by the same certificate set as
     * the installed app, so a tampered or foreign APK is rejected before the system installer runs.
     */
    private fun verifyApkSigner(file: File): Boolean {
        val packageManager = appContext.packageManager
        val archiveInfo = runCatching {
            packageManager.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        }.getOrNull() ?: return false

        if (archiveInfo.packageName != appContext.packageName) return false

        val archiveSigners = archiveInfo.signingInfo
            ?.apkContentsSigners
            ?.map(::signerSha256)
            ?.toSet()
            .orEmpty()
        if (archiveSigners.isEmpty()) return false

        val installedInfo = runCatching {
            packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        }.getOrNull() ?: return false

        val installedSigners = installedInfo.signingInfo
            ?.apkContentsSigners
            ?.map(::signerSha256)
            ?.toSet()
            .orEmpty()

        return installedSigners.isNotEmpty() && installedSigners == archiveSigners
    }

    private fun signerSha256(signature: Signature): String =
        MessageDigest.getInstance("SHA-256")
            .digest(signature.toByteArray())
            .joinToString("") { "%02x".format(it) }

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

    private companion object {
        const val MAX_APK_BYTES = 512L * 1024L * 1024L
    }
}

/** HTTP status codes that are genuine redirects; other 3xx codes are errors here. */
internal val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

internal fun isRedirectStatusCode(code: Int): Boolean = code in REDIRECT_STATUS_CODES

/**
 * Allows only HTTPS URLs on GitHub-owned hosts. Applied to the initial
 * download/API URL and to every redirect hop so a compromised or spoofed
 * endpoint cannot bounce the client to an attacker-controlled origin.
 *
 * @throws IOException for any non-HTTPS URL or non-allowlisted host.
 */
internal fun validateAllowedHttpsUrl(url: URL) {
    if (!url.protocol.equals("https", ignoreCase = true)) {
        throw IOException("Refusing non-HTTPS URL: $url")
    }
    val host = url.host.lowercase()
    val allowed = host == "github.com" ||
        host == "api.github.com" ||
        host.endsWith(".githubusercontent.com")
    if (!allowed) {
        throw IOException("Refusing update URL for non-allowlisted host: $host")
    }
}

/**
 * Resolves a redirect target against the current URL (supporting relative paths) and refuses
 * anything that is not an allowlisted HTTPS GitHub URL.
 */
internal fun resolveHttpsRedirect(currentUrl: String, location: String): String {
    val resolved = URL(URL(currentUrl), location)
    validateAllowedHttpsUrl(resolved)
    return resolved.toString()
}

/** Removes previously downloaded/partial APKs so only [keep] stays in the cache directory. */
internal fun purgeStaleUpdateFiles(updatesDir: File, keep: File) {
    updatesDir.listFiles()?.forEach { file ->
        if (file != keep && file.isFile &&
            (file.name.endsWith(".apk", ignoreCase = true) ||
                file.name.endsWith(".part", ignoreCase = true))
        ) {
            try {
                file.delete()
            } catch (_: Throwable) {
            }
        }
    }
}
