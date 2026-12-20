package io.github.wg2038.qinggallery.domain.update

import io.github.wg2038.qinggallery.domain.util.SimpleJsonParser

data class GitHubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256Digest: String? = null,
)

data class GitHubReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val publishedAtIso: String,
    val prerelease: Boolean,
    val assets: List<GitHubReleaseAsset>,
)

data class GitHubCommitEntry(
    val sha: String,
    val shortSha: String,
    val title: String,
    val body: String,
    val authorName: String,
    val authorLogin: String,
    val dateIso: String,
    val htmlUrl: String,
)

/**
 * Pure-Kotlin GitHub REST JSON parser and ABI asset selector.
 */
object GitHubJsonParser {

    private val SHA256_BODY_REGEX = Regex("""sha256[:=\s]+([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE)

    private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

    private val SHA256_HEX_IN_LINE_REGEX = Regex("[0-9a-fA-F]{64}")

    fun parseRelease(rawJson: String): GitHubReleaseInfo? = runCatching {
        val obj = SimpleJsonParser.parseObject(rawJson)
        mapReleaseObject(obj)
    }.getOrNull()

    fun parseReleasesListOrNull(rawJson: String): List<GitHubReleaseInfo>? = runCatching {
        SimpleJsonParser.parseArray(rawJson)
            .mapNotNull { it as? Map<*, *> }
            .mapNotNull { mapReleaseObject(it) }
    }.getOrNull()

    fun parseReleasesList(rawJson: String): List<GitHubReleaseInfo> =
        parseReleasesListOrNull(rawJson).orEmpty()

    fun parseCommitsList(rawJson: String): List<GitHubCommitEntry> = runCatching {
        SimpleJsonParser.parseArray(rawJson)
            .mapNotNull { it as? Map<*, *> }
            .mapNotNull { entry ->
                val sha = entry["sha"] as? String ?: return@mapNotNull null
                val commitObj = entry["commit"] as? Map<*, *> ?: return@mapNotNull null
                val fullMessage = (commitObj["message"] as? String).orEmpty().trim()
                val lines = fullMessage.lineSequence().toList()
                val title = lines.firstOrNull().orEmpty().ifBlank { sha.take(7) }
                val body = lines.drop(1).joinToString("\n").trim()

                val commitAuthor = commitObj["author"] as? Map<*, *>
                val authorObj = entry["author"] as? Map<*, *>
                val authorName = (commitAuthor?.get("name") as? String).orEmpty().ifBlank { QingRepoConfig.AUTHOR_NAME }
                val authorLogin = (authorObj?.get("login") as? String).orEmpty().ifBlank { authorName }
                val dateIso = (commitAuthor?.get("date") as? String).orEmpty()
                val htmlUrl = (entry["html_url"] as? String).orEmpty()
                    .ifBlank { "${QingRepoConfig.REPO_HTML_URL}/commit/$sha" }

                GitHubCommitEntry(
                    sha = sha,
                    shortSha = sha.take(7),
                    title = title,
                    body = body,
                    authorName = authorName,
                    authorLogin = authorLogin,
                    dateIso = dateIso,
                    htmlUrl = htmlUrl,
                )
            }
    }.getOrDefault(emptyList())

    fun selectMatchingApkAsset(
        assets: List<GitHubReleaseAsset>,
        supportedAbis: List<String>,
    ): GitHubReleaseAsset? {
        val apkAssets = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apkAssets.isEmpty()) return null

        val preferredAssets = apkAssets.filterNot { it.name.contains("unsigned", ignoreCase = true) }
            .ifEmpty { apkAssets }

        for (abi in supportedAbis) {
            val match = preferredAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }
        return preferredAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?: preferredAssets.firstOrNull()
    }

    private fun extractBodySha256(assetName: String, body: String, apkAssetCount: Int): String? {
        if (apkAssetCount == 1) {
            return SHA256_BODY_REGEX.find(body)?.groupValues?.getOrNull(1)?.lowercase()
                ?.takeIf { it.matches(SHA256_HEX_REGEX) }
        }
        return body.lineSequence()
            .filter { it.contains(assetName, ignoreCase = true) }
            .firstNotNullOfOrNull { line ->
                SHA256_BODY_REGEX.find(line)?.groupValues?.getOrNull(1)?.lowercase()
                    ?.takeIf { it.matches(SHA256_HEX_REGEX) }
                    ?: SHA256_HEX_IN_LINE_REGEX.find(line)?.value?.lowercase()
            }
    }

    private fun mapReleaseObject(obj: Map<*, *>): GitHubReleaseInfo? {
        val tagName = obj["tag_name"] as? String ?: return null
        val name = (obj["name"] as? String).orEmpty().ifBlank { tagName }
        val body = (obj["body"] as? String).orEmpty()
        val htmlUrl = (obj["html_url"] as? String).orEmpty()
        val publishedAt = (obj["published_at"] as? String).orEmpty()
        val prerelease = obj["prerelease"] as? Boolean ?: false

        val rawAssets = obj["assets"] as? List<*> ?: emptyList<Any?>()
        val assetsWithDigests = rawAssets.mapNotNull { item ->
            val assetObj = item as? Map<*, *> ?: return@mapNotNull null
            val assetName = assetObj["name"] as? String ?: return@mapNotNull null
            val url = assetObj["browser_download_url"] as? String ?: return@mapNotNull null
            val size = (assetObj["size"] as? Number)?.toLong() ?: 0L
            val digest = (assetObj["digest"] as? String)
                ?.trim()
                ?.lowercase()
                ?.removePrefix("sha256:")
                ?.takeIf { it.matches(SHA256_HEX_REGEX) }
            GitHubReleaseAsset(
                name = assetName,
                downloadUrl = url,
                sizeBytes = size,
                sha256Digest = digest,
            )
        }
        // Body fallback is only unambiguous for a single-APK release, or when a
        // body line names this exact asset; never stamp one hash onto every ABI.
        val apkAssetCount = assetsWithDigests.count { it.name.endsWith(".apk", ignoreCase = true) }
        val assets = assetsWithDigests.map { asset ->
            if (asset.sha256Digest != null) {
                asset
            } else {
                asset.copy(sha256Digest = extractBodySha256(asset.name, body, apkAssetCount))
            }
        }

        return GitHubReleaseInfo(
            tagName = tagName,
            name = name,
            body = body,
            htmlUrl = htmlUrl,
            publishedAtIso = publishedAt,
            prerelease = prerelease,
            assets = assets,
        )
    }
}
