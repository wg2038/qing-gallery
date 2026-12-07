package io.github.wg2038.qinggallery.data.update

import android.content.Context
import android.os.Build
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.update.GitHubCommitEntry
import io.github.wg2038.qinggallery.domain.update.GitHubJsonParser
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import io.github.wg2038.qinggallery.domain.update.SemanticVersion
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.withContext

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
 *
 * Anonymous calls share a `60` request/hour budget per source IP, and every request counts — the
 * cache is therefore also used as a short freshness window so re-entering the About screen does not
 * spend quota again. Once the API reports an exhausted quota, the reset time is remembered locally
 * and further requests are short-circuited until then instead of retrying into a wall of `403`s.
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
    private val rateLimitCache = File(metaCacheDir, "ratelimit.state")

    open suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult = withContext(dispatchers.io) {
        when (val latest = fetchJson(QingRepoConfig.LATEST_RELEASE_API_URL, latestReleaseCache)) {
            is FetchOutcome.Body -> evaluateRelease(
                release = GitHubJsonParser.parseRelease(latest.text),
                currentVersion = currentVersion,
                fromCache = false,
                error = null,
            )

            FetchOutcome.NotModified -> evaluateRelease(
                release = readCachedBody(latestReleaseCache)?.let { GitHubJsonParser.parseRelease(it.text) },
                currentVersion = currentVersion,
                fromCache = false,
                error = null,
            )

            is FetchOutcome.Failed -> {
                // `/releases/latest` answers 404 until a release is published; fall back to the list
                // endpoint, but never spend another request when the quota is already exhausted.
                if (!latest.rateLimited) {
                    val list = fetchJson(QingRepoConfig.RELEASES_API_URL, releasesCache)
                    val listBody = when (list) {
                        is FetchOutcome.Body -> list.text
                        FetchOutcome.NotModified -> readCachedBody(releasesCache)?.text
                        is FetchOutcome.Failed -> null
                    }
                    val first = listBody?.let { GitHubJsonParser.parseReleasesList(it).firstOrNull() }
                    if (first != null) {
                        return@withContext evaluateRelease(
                            release = first,
                            currentVersion = currentVersion,
                            fromCache = false,
                            error = null,
                        )
                    }
                }
                val cached = readCachedBody(latestReleaseCache)?.let { GitHubJsonParser.parseRelease(it.text) }
                evaluateRelease(
                    release = cached,
                    currentVersion = currentVersion,
                    fromCache = cached != null,
                    error = latest.message,
                )
            }
        }
    }

    open suspend fun fetchCommits(forceNetwork: Boolean = true): CommitsFetchResult = withContext(dispatchers.io) {
        if (forceNetwork) {
            when (val outcome = fetchJson(QingRepoConfig.COMMITS_API_URL, commitsCache)) {
                is FetchOutcome.Body -> return@withContext CommitsFetchResult(
                    commits = GitHubJsonParser.parseCommitsList(outcome.text),
                    fromCache = false,
                )

                FetchOutcome.NotModified -> return@withContext CommitsFetchResult(
                    commits = readCachedCommits(),
                    fromCache = false,
                )

                is FetchOutcome.Failed -> {
                    val cached = readCachedCommits()
                    return@withContext CommitsFetchResult(
                        commits = cached,
                        fromCache = cached.isNotEmpty(),
                        errorMessage = outcome.message,
                    )
                }
            }
        }
        val cached = readCachedCommits()
        CommitsFetchResult(commits = cached, fromCache = cached.isNotEmpty())
    }

    open suspend fun fetchReleases(): ReleasesFetchResult = withContext(dispatchers.io) {
        when (val outcome = fetchJson(QingRepoConfig.RELEASES_API_URL, releasesCache)) {
            is FetchOutcome.Body -> ReleasesFetchResult(
                releases = GitHubJsonParser.parseReleasesList(outcome.text),
                fromCache = false,
            )

            FetchOutcome.NotModified -> ReleasesFetchResult(
                releases = readCachedReleases(),
                fromCache = false,
            )

            is FetchOutcome.Failed -> {
                val cached = readCachedReleases()
                ReleasesFetchResult(
                    releases = cached,
                    fromCache = cached.isNotEmpty(),
                    errorMessage = outcome.message,
                )
            }
        }
    }

    private fun readCachedCommits(): List<GitHubCommitEntry> =
        readCachedBody(commitsCache)?.let { GitHubJsonParser.parseCommitsList(it.text) }.orEmpty()

    private fun readCachedReleases(): List<GitHubReleaseInfo> =
        readCachedBody(releasesCache)?.let { GitHubJsonParser.parseReleasesList(it.text) }.orEmpty()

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

    private sealed interface FetchOutcome {
        data class Body(val text: String) : FetchOutcome

        /** Cache still authoritative: revalidated by `If-None-Match` or inside the freshness window. */
        data object NotModified : FetchOutcome
        data class Failed(val message: String, val rateLimited: Boolean = false) : FetchOutcome
    }

    private fun fetchJson(
        urlString: String,
        cacheFile: File,
    ): FetchOutcome {
        val cached = readCachedBody(cacheFile)
        val nowSeconds = System.currentTimeMillis() / 1000L
        if (cached != null && cached.text.isNotEmpty() &&
            cached.fetchedAtSeconds > 0L &&
            nowSeconds - cached.fetchedAtSeconds in 0..CACHE_FRESHNESS_SECONDS
        ) {
            return FetchOutcome.NotModified
        }
        readRateLimitState()?.let { state ->
            if (state.isExhaustedAt(nowSeconds)) {
                return FetchOutcome.Failed(rateLimitMessage(state.resetAtSeconds), rateLimited = true)
            }
        }

        var currentUrl = urlString
        repeat(MAX_REDIRECTS) {
            val conn = try {
                (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                    setRequestProperty("User-Agent", "QingGallery-Android/${BuildConfig.VERSION_NAME}")
                    cached?.etag?.let { setRequestProperty("If-None-Match", it) }
                }
            } catch (e: Exception) {
                return FetchOutcome.Failed(networkFailureMessage(e))
            }

            try {
                val code = conn.responseCode
                rememberRateLimit(conn)
                when {
                    code == HttpURLConnection.HTTP_NOT_MODIFIED -> {
                        // Server confirmed the cached body; refresh the freshness stamp without a body.
                        runCatching {
                            cacheFile.writeText(
                                GitHubCacheCodec.encode(
                                    body = cached?.text.orEmpty(),
                                    etag = conn.getHeaderField("ETag") ?: cached?.etag,
                                    fetchedAtSeconds = nowSeconds,
                                ),
                                Charsets.UTF_8,
                            )
                        }
                        return FetchOutcome.NotModified
                    }

                    code in 300..399 -> {
                        currentUrl = conn.getHeaderField("Location")
                            ?: return FetchOutcome.Failed(httpErrorMessage(code))
                    }

                    code in 200..299 -> {
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        runCatching {
                            cacheFile.writeText(
                                GitHubCacheCodec.encode(
                                    body = body,
                                    etag = conn.getHeaderField("ETag"),
                                    fetchedAtSeconds = nowSeconds,
                                ),
                                Charsets.UTF_8,
                            )
                        }
                        return FetchOutcome.Body(body)
                    }

                    code == HTTP_FORBIDDEN || code == HTTP_TOO_MANY_REQUESTS -> {
                        // Any throttled answer opens a backoff window, even when the response omits the
                        // rate limit pair, so repeated screen visits cannot hammer the endpoint.
                        val resetAt = rateLimitResetAt(conn)
                            ?: (nowSeconds + DEFAULT_RATE_LIMIT_BACKOFF_SECONDS)
                        persistRateLimitState(GitHubRateLimitState(resetAtSeconds = resetAt, remaining = 0))
                        return FetchOutcome.Failed(rateLimitMessage(resetAt), rateLimited = true)
                    }

                    else -> return FetchOutcome.Failed(httpErrorMessage(code))
                }
            } catch (e: Exception) {
                return FetchOutcome.Failed(networkFailureMessage(e))
            } finally {
                conn.disconnect()
            }
        }
        return FetchOutcome.Failed("Too many redirects")
    }

    private fun readCachedBody(file: File): CachedGitHubBody? = GitHubCacheCodec.decode(
        runCatching { file.takeIf { it.exists() }?.readText(Charsets.UTF_8) }.getOrNull(),
    )

    private fun readRateLimitState(): GitHubRateLimitState? = GitHubRateLimitState.parse(
        runCatching { rateLimitCache.takeIf { it.exists() }?.readText(Charsets.UTF_8) }.getOrNull(),
    )

    private fun persistRateLimitState(state: GitHubRateLimitState) {
        runCatching { rateLimitCache.writeText(state.serialize(), Charsets.UTF_8) }
    }

    private fun rememberRateLimit(conn: HttpURLConnection) {
        val remaining = conn.getHeaderField("X-RateLimit-Remaining")?.trim()?.toIntOrNull() ?: return
        val resetAt = conn.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull() ?: return
        if (resetAt <= 0L) return
        persistRateLimitState(GitHubRateLimitState(resetAtSeconds = resetAt, remaining = remaining))
    }

    /** Epoch seconds advertised by a throttled response, from the rate limit or `Retry-After` pair. */
    private fun rateLimitResetAt(conn: HttpURLConnection): Long? {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val remaining = conn.getHeaderField("X-RateLimit-Remaining")?.trim()?.toIntOrNull()
        val resetAt = conn.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull()
        if (remaining == 0 && resetAt != null && resetAt > nowSeconds) return resetAt
        val retryAfter = conn.getHeaderField("Retry-After")?.trim()
        val retryAfterSeconds = retryAfter?.toLongOrNull()
        if (retryAfterSeconds != null && retryAfterSeconds > 0L) return nowSeconds + retryAfterSeconds
        if (remaining == 0) return nowSeconds + DEFAULT_RATE_LIMIT_BACKOFF_SECONDS
        return null
    }

    private fun rateLimitMessage(resetAtSeconds: Long): String {
        val locale = appContext.resources.configuration.locales.let { locales ->
            if (!locales.isEmpty) locales[0] else Locale.getDefault()
        }
        val resetsAt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            .withLocale(locale)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochSecond(resetAtSeconds))
        return appContext.getString(R.string.github_api_rate_limited, resetsAt)
    }

    private fun httpErrorMessage(code: Int): String =
        appContext.getString(R.string.github_api_http_error, code)

    private fun networkFailureMessage(error: Exception): String =
        error.message ?: error::class.java.simpleName

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
        const val MAX_REDIRECTS = 4
        const val CACHE_FRESHNESS_SECONDS = 60L
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val DEFAULT_RATE_LIMIT_BACKOFF_SECONDS = 60L
    }
}
