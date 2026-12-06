package io.github.wg2038.qinggallery.data.update

import android.content.Context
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateCheckResult(
    val release: GitHubReleaseInfo?,
    val matchingAsset: GitHubReleaseAsset?,
    val isUpdateAvailable: Boolean,
    val fromCache: Boolean = false,
    val errorMessage: String? = null,
)

data class CommitsFetchResult(
    val commits: List<GitHubCommitEntry>,
    val fromCache: Boolean,
    val errorMessage: String? = null,
)

data class ReleasesFetchResult(
    val releases: List<GitHubReleaseInfo>,
    val fromCache: Boolean,
    val errorMessage: String? = null,
)

/**
 * GitHub REST API client querying Releases and Commits with local file caching
 * and semantic version comparison.
 */
open class UpdateChecker(
    context: Context,
    private val dispatchers: DispatcherProvider,
) {
    private val metaCacheDir: File = File(context.applicationContext.cacheDir, "github_meta").apply {
        mkdirs()
    }
    private val latestReleaseCache = File(metaCacheDir, "latest_release.json")
    private val releasesCache = File(metaCacheDir, "releases.json")
    private val commitsCache = File(metaCacheDir, "commits.json")

    open suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult = withContext(dispatchers.io) {
        val networkResult = runCatching { fetchUrlText(QingRepoConfig.LATEST_RELEASE_API_URL) }
        val rawJson = networkResult.getOrNull()
        if (rawJson != null) {
            runCatching { latestReleaseCache.writeText(rawJson, Charsets.UTF_8) }
            val release = GitHubJsonParser.parseRelease(rawJson)
            return@withContext evaluateRelease(release, currentVersion, fromCache = false, error = null)
        }

        // Fallback to releases list endpoint if `/releases/latest` is not published yet or offline
        val listRaw = runCatching { fetchUrlText(QingRepoConfig.RELEASES_API_URL) }.getOrNull()
        if (listRaw != null) {
            runCatching { releasesCache.writeText(listRaw, Charsets.UTF_8) }
            val first = GitHubJsonParser.parseReleasesList(listRaw).firstOrNull()
            return@withContext evaluateRelease(first, currentVersion, fromCache = false, error = null)
        }

        val err = networkResult.exceptionOrNull()?.message ?: "Network error"
        val cached = runCatching { latestReleaseCache.takeIf { it.exists() }?.readText(Charsets.UTF_8) }
            .getOrNull()
            ?.let { GitHubJsonParser.parseRelease(it) }
        evaluateRelease(cached, currentVersion, fromCache = true, error = err)
    }

    open suspend fun fetchCommits(forceNetwork: Boolean = true): CommitsFetchResult = withContext(dispatchers.io) {
        if (forceNetwork) {
            val net = runCatching { fetchUrlText(QingRepoConfig.COMMITS_API_URL) }
            val raw = net.getOrNull()
            if (raw != null) {
                runCatching { commitsCache.writeText(raw, Charsets.UTF_8) }
                return@withContext CommitsFetchResult(
                    commits = GitHubJsonParser.parseCommitsList(raw),
                    fromCache = false,
                )
            }
            val cached = readCachedCommits()
            return@withContext CommitsFetchResult(
                commits = cached,
                fromCache = cached.isNotEmpty(),
                errorMessage = net.exceptionOrNull()?.message,
            )
        }
        val cached = readCachedCommits()
        CommitsFetchResult(commits = cached, fromCache = cached.isNotEmpty())
    }

    open suspend fun fetchReleases(): ReleasesFetchResult = withContext(dispatchers.io) {
        val net = runCatching { fetchUrlText(QingRepoConfig.RELEASES_API_URL) }
        val raw = net.getOrNull()
        if (raw != null) {
            runCatching { releasesCache.writeText(raw, Charsets.UTF_8) }
            return@withContext ReleasesFetchResult(
                releases = GitHubJsonParser.parseReleasesList(raw),
                fromCache = false,
            )
        }
        val cached = runCatching {
            releasesCache.takeIf { it.exists() }?.readText(Charsets.UTF_8)
        }.getOrNull()?.let { GitHubJsonParser.parseReleasesList(it) }.orEmpty()
        ReleasesFetchResult(
            releases = cached,
            fromCache = cached.isNotEmpty(),
            errorMessage = net.exceptionOrNull()?.message,
        )
    }

    private fun readCachedCommits(): List<GitHubCommitEntry> = runCatching {
        commitsCache.takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }.getOrNull()?.let { GitHubJsonParser.parseCommitsList(it) }.orEmpty()

    private fun evaluateRelease(
        release: GitHubReleaseInfo?,
        currentVersion: String,
        fromCache: Boolean,
        error: String?,
    ): UpdateCheckResult {
        if (release == null) {
            return UpdateCheckResult(
                release = null,
                matchingAsset = null,
                isUpdateAvailable = false,
                fromCache = fromCache,
                errorMessage = error,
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
            errorMessage = if (fromCache) error else null,
        )
    }

    private fun fetchUrlText(urlString: String): String {
        var currentUrl = urlString
        repeat(4) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "QingGallery-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    currentUrl = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                } else if (code in 200..299) {
                    return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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
