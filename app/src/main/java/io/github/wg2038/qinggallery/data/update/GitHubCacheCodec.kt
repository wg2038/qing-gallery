package io.github.wg2038.qinggallery.data.update

/**
 * On-disk envelope for a cached GitHub response: the body plus the `ETag` it was served with and
 * the moment it was fetched.
 *
 * Layout is a short header block (`FETCHED:<epochSeconds>`, `ETAG:<value>`, each on its own line)
 * followed by the untouched body. Headers are optional, so a plain body written by an older version
 * is still readable and simply counts as never revalidated.
 */
internal data class CachedGitHubBody(
    val text: String,
    val etag: String?,
    val fetchedAtSeconds: Long,
)

internal object GitHubCacheCodec {

    private const val ETAG_PREFIX = "ETAG:"
    private const val FETCHED_PREFIX = "FETCHED:"

    fun encode(
        body: String,
        etag: String?,
        fetchedAtSeconds: Long,
    ): String = buildString(body.length + 64) {
        if (fetchedAtSeconds > 0L) append(FETCHED_PREFIX).append(fetchedAtSeconds).append('\n')
        if (!etag.isNullOrBlank()) append(ETAG_PREFIX).append(etag).append('\n')
        append(body)
    }

    fun decode(raw: String?): CachedGitHubBody? {
        if (raw == null || raw.isEmpty()) return null

        var etag: String? = null
        var fetchedAtSeconds = 0L
        var rest: String = raw
        while (true) {
            val newlineIndex = rest.indexOf('\n')
            // A trailing header without a body separator cannot be trusted as a header line.
            if (newlineIndex < 0) break
            val line = rest.substring(0, newlineIndex)
            when {
                line.startsWith(ETAG_PREFIX) -> {
                    etag = line.substring(ETAG_PREFIX.length).takeIf { it.isNotBlank() }
                    rest = rest.substring(newlineIndex + 1)
                }

                line.startsWith(FETCHED_PREFIX) -> {
                    fetchedAtSeconds = line.substring(FETCHED_PREFIX.length).trim().toLongOrNull() ?: 0L
                    rest = rest.substring(newlineIndex + 1)
                }

                else -> break
            }
        }
        return CachedGitHubBody(text = rest, etag = etag, fetchedAtSeconds = fetchedAtSeconds)
    }
}

/**
 * Persisted unauthenticated GitHub quota state so a limited client stops issuing requests the API
 * would reject anyway (`60` requests per hour per IP, shared across everything behind that IP).
 */
internal data class GitHubRateLimitState(
    val resetAtSeconds: Long,
    val remaining: Int,
) {
    fun isExhaustedAt(nowSeconds: Long): Boolean = remaining <= 0 && nowSeconds < resetAtSeconds

    fun serialize(): String = "$resetAtSeconds:$remaining"

    companion object {
        fun parse(raw: String?): GitHubRateLimitState? {
            if (raw.isNullOrBlank()) return null
            val separator = raw.indexOf(':')
            if (separator <= 0) return null
            val reset = raw.substring(0, separator).trim().toLongOrNull() ?: return null
            val remaining = raw.substring(separator + 1).trim().toIntOrNull() ?: return null
            if (reset <= 0L || remaining < 0) return null
            return GitHubRateLimitState(resetAtSeconds = reset, remaining = remaining)
        }
    }
}
