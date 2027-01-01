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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Terminal classification of one manual update check, so callers can always give feedback. */
enum class UpdateCheckOutcome {
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    NO_RELEASES,
    CHECK_FAILED,
}

data class UpdateCheckResult(
    val release: GitHubReleaseInfo?,
    val matchingAsset: GitHubReleaseAsset?,
    val isUpdateAvailable: Boolean,
    val fromCache: Boolean = false,
    val outcome: UpdateCheckOutcome = when {
        release == null -> UpdateCheckOutcome.CHECK_FAILED
        isUpdateAvailable -> UpdateCheckOutcome.UPDATE_AVAILABLE
        else -> UpdateCheckOutcome.UP_TO_DATE
    },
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
 * Fetching is opportunistic about payloads (failures fall back to the on-disk cache), but a
 * manual update check always classifies its end state as an [UpdateCheckOutcome] so the UI can
 * tell the user apart: new version, already latest, no published release yet, or check failed.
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
    private val lastAutoCheckFile = File(metaCacheDir, "last_auto_check_ms.txt")
    private val cacheWriteMutex = Mutex()

    /**
     * Evaluates only locally cached release metadata without issuing any network request.
     * Returns null when no valid cached release exists.
     */
    open suspend fun checkLatestReleaseCachedOnly(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult? = withContext(dispatchers.io) {
        readBestCachedRelease()?.let { release ->
            evaluateRelease(release, currentVersion, fromCache = true)
        }
    }

    /**
     * Silent daily update check (24h throttle):
     * - Within [minIntervalMillis] since the last successful check: skips network and re-evaluates
     *   local cache against [currentVersion] so the badge clears immediately after an upgrade.
     * - Once due: queries GitHub silently and persists the timestamp only on a definitive result
     *   (network/parse failures do not burn the daily window so the next launch can retry).
     */
    open suspend fun checkLatestReleaseIfDailyDue(
        currentVersion: String = BuildConfig.VERSION_NAME,
        nowEpochMillis: Long = System.currentTimeMillis(),
        minIntervalMillis: Long = AUTO_UPDATE_CHECK_INTERVAL_MS,
    ): UpdateCheckResult = withContext(dispatchers.io) {
        val lastCheckMs = readCachedText(lastAutoCheckFile)?.trim()?.toLongOrNull() ?: 0L
        val isDue = lastCheckMs <= 0L ||
            nowEpochMillis < lastCheckMs ||
            (nowEpochMillis - lastCheckMs) >= minIntervalMillis

        if (!isDue) {
            return@withContext checkLatestReleaseCachedOnly(currentVersion)
                ?: noReleasesResult(fromCache = true)
        }

        val result = checkLatestRelease(currentVersion)
        if (!result.fromCache && result.outcome != UpdateCheckOutcome.CHECK_FAILED) {
            writeCachedText(lastAutoCheckFile, nowEpochMillis.toString())
        }
        result
    }

    companion object {
        const val AUTO_UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }

    open suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult = withContext(dispatchers.io) {
        if (canReachNetwork()) {
            // GitHub answers 404 for /releases/latest while no stable release is published yet;
            // the releases list endpoint below is the only definitive "no releases" source.
            val rawJson = fetchUrlTextOrNull(QingRepoConfig.LATEST_RELEASE_API_URL)
            if (rawJson != null) {
                val release = GitHubJsonParser.parseRelease(rawJson)
                if (release != null) {
                    writeCachedText(latestReleaseCache, rawJson)
                    return@withContext evaluateRelease(release, currentVersion, fromCache = false)
                }
                // A 200 that does not parse is a broken payload: do not clobber valid cache.
            }

            // Fallback to the releases list endpoint while `/releases/latest` is not published yet.
            // Only a successfully fetched, well-formed JSON array may classify the result as
            // NO_RELEASES; a failed or malformed list response must preserve valid cache and
            // fall back to readBestCachedRelease() / checkFailedResult().
            val listRaw = fetchUrlTextOrNull(QingRepoConfig.RELEASES_API_URL)
            if (listRaw != null) {
                val releases = GitHubJsonParser.parseReleasesListOrNull(listRaw)
                if (releases != null) {
                    writeCachedText(releasesCache, listRaw)
                    // Clear stale latest_release.json so subsequent cached checks do not
                    // regress to an older version cached before this fallback succeeded.
                    deleteCachedFile(latestReleaseCache)
                    val first = releases.firstOrNull { !it.prerelease }
                    if (first != null) {
                        return@withContext evaluateRelease(first, currentVersion, fromCache = false)
                    }
                    // The server answered with a valid JSON array and published nothing.
                    return@withContext noReleasesResult(fromCache = false)
                }
            }
        }

        // Offline / transport-failure chain: pick the freshest usable cached release across
        // latest_release.json and releases.json so fallback updates are never shadowed.
        val cached = readBestCachedRelease()
        if (cached != null) {
            evaluateRelease(cached, currentVersion, fromCache = true)
        } else {
            checkFailedResult(fromCache = false)
        }
    }

    open suspend fun fetchCommits(forceNetwork: Boolean = true): CommitsFetchResult = withContext(dispatchers.io) {
        if (forceNetwork && canReachNetwork()) {
            val raw = fetchUrlTextOrNull(QingRepoConfig.COMMITS_API_URL)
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
            val raw = fetchUrlTextOrNull(QingRepoConfig.RELEASES_API_URL)
            if (raw != null) {
                val releases = GitHubJsonParser.parseReleasesList(raw)
                writeCachedText(releasesCache, raw)
                val newestStable = releases.firstOrNull { !it.prerelease }
                val cachedLatest = readCachedText(latestReleaseCache)?.let { GitHubJsonParser.parseRelease(it) }
                if (newestStable != null && cachedLatest != null &&
                    SemanticVersion.isNewer(newestStable.tagName, cachedLatest.tagName)
                ) {
                    deleteCachedFile(latestReleaseCache)
                }
                return@withContext ReleasesFetchResult(
                    releases = releases,
                    fromCache = false,
                )
            }
        }
        val cached = readCachedText(releasesCache)?.let { GitHubJsonParser.parseReleasesList(it) }.orEmpty()
        ReleasesFetchResult(releases = cached, fromCache = cached.isNotEmpty())
    }

    private fun readBestCachedRelease(): GitHubReleaseInfo? {
        val latestRelease = readCachedText(latestReleaseCache)?.let { GitHubJsonParser.parseRelease(it) }
        val listRelease = readCachedText(releasesCache)?.let {
            GitHubJsonParser.parseReleasesList(it).firstOrNull { release -> !release.prerelease }
        }
        return when {
            latestRelease == null -> listRelease
            listRelease == null -> latestRelease
            releasesCache.lastModified() > latestReleaseCache.lastModified() -> listRelease
            else -> latestRelease
        }
    }

    private fun readCachedCommits(): List<GitHubCommitEntry> =
        readCachedText(commitsCache)?.let { GitHubJsonParser.parseCommitsList(it) }.orEmpty()

    private suspend fun writeCachedText(file: File, text: String) {
        cacheWriteMutex.withLock {
            runCatching { writeTextAtomically(file, text) }
        }
    }

    private suspend fun deleteCachedFile(file: File) {
        cacheWriteMutex.withLock {
            runCatching {
                if (file.exists()) {
                    file.delete()
                }
            }
        }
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
    internal open fun canReachNetwork(): Boolean = try {
        val manager = appContext.getSystemService(ConnectivityManager::class.java)
        val activeNetwork = manager?.activeNetwork
        val capabilities = activeNetwork?.let { manager.getNetworkCapabilities(it) }
        capabilities != null &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) {
        // Never block the fetch because the connectivity service misbehaved; just try it.
        true
    }

    private suspend fun fetchUrlTextOrNull(url: String): String? = try {
        fetchUrlText(url)
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    private fun noReleasesResult(fromCache: Boolean): UpdateCheckResult = UpdateCheckResult(
        release = null,
        matchingAsset = null,
        isUpdateAvailable = false,
        fromCache = fromCache,
        outcome = UpdateCheckOutcome.NO_RELEASES,
    )

    private fun checkFailedResult(fromCache: Boolean): UpdateCheckResult = UpdateCheckResult(
        release = null,
        matchingAsset = null,
        isUpdateAvailable = false,
        fromCache = fromCache,
        outcome = UpdateCheckOutcome.CHECK_FAILED,
    )

    private fun evaluateRelease(
        release: GitHubReleaseInfo?,
        currentVersion: String,
        fromCache: Boolean,
    ): UpdateCheckResult {
        if (release == null) {
            return checkFailedResult(fromCache = fromCache)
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

    internal open suspend fun fetchUrlText(urlString: String): String {
        var currentUrl = urlString
        repeat(4) {
            currentCoroutineContext().ensureActive()
            val parsedUrl = URL(currentUrl)
            validateAllowedHttpsUrl(parsedUrl)
            val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "QingGallery-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val outcome = suspendCancellableCoroutine<HttpFetchOutcome> { continuation ->
                    continuation.invokeOnCancellation {
                        runCatching { conn.disconnect() }
                    }
                    try {
                        val code = conn.responseCode
                        val result = when {
                            isRedirectStatusCode(code) -> {
                                val location = conn.getHeaderField("Location")
                                    ?: error("Redirect missing Location")
                                HttpFetchOutcome.Redirect(location)
                            }
                            code in 200..299 -> {
                                val body = conn.inputStream.use { input ->
                                    readBoundedUtf8(input, MAX_JSON_BYTES)
                                }
                                HttpFetchOutcome.Success(body)
                            }
                            else -> throw HttpStatusException(code)
                        }
                        if (continuation.isActive) {
                            continuation.resume(result)
                        }
                    } catch (t: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                }
                when (outcome) {
                    is HttpFetchOutcome.Success -> return outcome.body
                    is HttpFetchOutcome.Redirect -> {
                        currentUrl = resolveHttpsRedirect(currentUrl, outcome.location)
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }
}

private sealed interface HttpFetchOutcome {
    data class Success(val body: String) : HttpFetchOutcome
    data class Redirect(val location: String) : HttpFetchOutcome
}

private class HttpStatusException(val code: Int) : IllegalStateException("HTTP $code")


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
    val tempFile = File.createTempFile("${file.name}.", ".tmp", directory)
    try {
        FileOutputStream(tempFile).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            try {
                out.fd.sync()
            } catch (_: Throwable) {
            }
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
        try {
            tempFile.delete()
        } catch (_: Throwable) {
        }
        throw t
    }
}
