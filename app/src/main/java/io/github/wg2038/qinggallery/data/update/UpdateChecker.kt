package io.github.wg2038.qinggallery.data.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.update.GitHubCommitEntry
import io.github.wg2038.qinggallery.domain.update.GitHubJsonParser
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import io.github.wg2038.qinggallery.domain.update.SemanticVersion
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class UpdateCheckResult(
    val release: GitHubReleaseInfo?,
    val matchingAsset: GitHubReleaseAsset?,
    val isUpdateAvailable: Boolean,
    val fromCache: Boolean = false,
)

data class CommitsFetchResult(
    val commits: List<GitHubCommitEntry>,
    val fromCache: Boolean,
)

data class ReleasesFetchResult(
    val releases: List<GitHubReleaseInfo>,
    val fromCache: Boolean,
)

/**
 * GitHub REST API client querying Releases and Commits with local file caching
 * and semantic version comparison.
 *
 * Fetching is opportunistic: when the device reports no usable network the request is skipped
 * entirely, and any transport or HTTP failure simply leaves the cached payload in place. Nothing
 * here reports errors — surfaces that use it render whatever data exists and nothing else.
 */
open class UpdateChecker(
    context: Context,
    private val dispatchers: DispatcherProvider,
) {
    private val appContext = context.applicationContext
    private val metaCacheDir: File = File(appContext.cacheDir, "github_meta").apply {
        mkdirs()
    }
    private val latestReleaseCache = File(metaCacheDir, "latest_release.json")
    private val releasesCache = File(metaCacheDir, "releases.json")
    private val commitsCache = File(metaCacheDir, "commits.json")

    open suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult = withContext(dispatchers.io) {
        if (canReachNetwork()) {
            val rawJson = runCatching { fetchUrlText(QingRepoConfig.LATEST_RELEASE_API_URL) }.getOrNull()
            if (rawJson != null) {
                writeCachedText(latestReleaseCache, rawJson)
                val release = GitHubJsonParser.parseRelease(rawJson)
                return@withContext evaluateRelease(release, currentVersion, fromCache = false)
            }

            // Fallback to the releases list endpoint while `/releases/latest` is not published yet.
            val listRaw = runCatching { fetchUrlText(QingRepoConfig.RELEASES_API_URL) }.getOrNull()
            if (listRaw != null) {
                writeCachedText(releasesCache, listRaw)
                val first = GitHubJsonParser.parseReleasesList(listRaw).firstOrNull()
                return@withContext evaluateRelease(first, currentVersion, fromCache = false)
            }
        }

        // Offline chain: latest-release cache first, then the releases list
        // cache, so one missing/corrupt cache file does not lose the update.
        val cached = readCachedText(latestReleaseCache)?.let { GitHubJsonParser.parseRelease(it) }
            ?: readCachedText(releasesCache)?.let { GitHubJsonParser.parseReleasesList(it).firstOrNull() }
        evaluateRelease(cached, currentVersion, fromCache = true)
    }

    open suspend fun fetchCommits(forceNetwork: Boolean = true): CommitsFetchResult = withContext(dispatchers.io) {
        if (forceNetwork && canReachNetwork()) {
            val raw = runCatching { fetchUrlText(QingRepoConfig.COMMITS_API_URL) }.getOrNull()
            if (raw != null) {
                writeCachedText(commitsCache, raw)
                return@withContext CommitsFetchResult(
                    commits = GitHubJsonParser.parseCommitsList(raw),
                    fromCache = false,
                )
            }
        }
        val cached = readCachedCommits()
        CommitsFetchResult(commits = cached, fromCache = cached.isNotEmpty())
    }

    open suspend fun fetchReleases(): ReleasesFetchResult = withContext(dispatchers.io) {
        if (canReachNetwork()) {
            val raw = runCatching { fetchUrlText(QingRepoConfig.RELEASES_API_URL) }.getOrNull()
            if (raw != null) {
                writeCachedText(releasesCache, raw)
                return@withContext ReleasesFetchResult(
                    releases = GitHubJsonParser.parseReleasesList(raw),
                    fromCache = false,
                )
            }
        }
        val cached = readCachedText(releasesCache)?.let { GitHubJsonParser.parseReleasesList(it) }.orEmpty()
        ReleasesFetchResult(releases = cached, fromCache = cached.isNotEmpty())
    }

    private fun readCachedCommits(): List<GitHubCommitEntry> =
        readCachedText(commitsCache)?.let { GitHubJsonParser.parseCommitsList(it) }.orEmpty()

    private fun writeCachedText(file: File, text: String) {
        runCatching { writeTextAtomically(file, text) }
    }

    private fun readCachedText(file: File): String? = runCatching {
        if (!file.exists() || file.length() > MAX_JSON_BYTES) {
            null
        } else {
            file.readText(Charsets.UTF_8)
        }
    }.getOrNull()

    /**
     * Skips the request entirely when the platform reports no internet-capable network, so an
     * offline device never waits on socket timeouts for data it cannot have.
     */
    private fun canReachNetwork(): Boolean = try {
        val manager = appContext.getSystemService(ConnectivityManager::class.java)
        val activeNetwork = manager?.activeNetwork
        val capabilities = activeNetwork?.let { manager.getNetworkCapabilities(it) }
        capabilities != null &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) {
        // Never block the fetch because the connectivity service misbehaved; just try it.
        true
    }

    private fun evaluateRelease(
        release: GitHubReleaseInfo?,
        currentVersion: String,
        fromCache: Boolean,
    ): UpdateCheckResult {
        if (release == null) {
            return UpdateCheckResult(
                release = null,
                matchingAsset = null,
                isUpdateAvailable = false,
                fromCache = fromCache,
            )
        }
        val newer = SemanticVersion.isNewer(release.tagName, currentVersion)
        val asset = GitHubJsonParser.selectMatchingApkAsset(
            assets = release.assets,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
        )
        return UpdateCheckResult(
            release = release,
            matchingAsset = asset,
            isUpdateAvailable = newer,
            fromCache = fromCache,
        )
    }

    private fun fetchUrlText(urlString: String): String {
        var currentUrl = urlString
        repeat(4) {
            val parsedUrl = URL(currentUrl)
            if (!parsedUrl.protocol.equals("https", ignoreCase = true)) {
                error("Refusing non-HTTPS GitHub API URL")
            }
            val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "QingGallery-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: error("Redirect missing Location")
                    currentUrl = resolveHttpsRedirect(currentUrl, location)
                } else if (code in 200..299) {
                    return conn.inputStream.use { input ->
                        readBoundedUtf8(input, MAX_JSON_BYTES)
                    }
                } else {
                    error("HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }
}

/** Upper bound for GitHub API payloads and their on-disk caches. */
internal const val MAX_JSON_BYTES = 4 * 1024 * 1024

/** Reads [input] fully as UTF-8, failing instead of buffering unbounded bodies. */
internal fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) error("Response exceeded $maxBytes bytes")
        output.write(buffer, 0, read)
    }
    return String(output.toByteArray(), Charsets.UTF_8)
}

/**
 * Writes [text] via a sibling temp file + rename so a process killed mid-write
 * can never leave a truncated cache file behind.
 */
internal fun writeTextAtomically(file: File, text: String) {
    val directory = file.parentFile ?: error("Cache file has no parent directory: $file")
    directory.mkdirs()
    val tempFile = File(directory, "${file.name}.tmp")
    try {
        FileOutputStream(tempFile).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        try {
            Files.move(
                tempFile.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Throwable) {
            Files.move(
                tempFile.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    } catch (t: Throwable) {
        tempFile.delete()
        throw t
    }
}
