package io.github.wg2038.qinggallery.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVersionAndGitHubParserTest {

    @Test
    fun `semantic version parses tags and compares releases accurately`() {
        assertTrue(SemanticVersion.isNewer("v1.0.1", "1.0.0"))
        assertTrue(SemanticVersion.isNewer("1.2.0", "1.0.9-debug"))
        assertTrue(SemanticVersion.isNewer("v2.0.0", "1.9.9"))
        assertTrue(SemanticVersion.isNewer("v1.0.0", "1.0.0-beta.1"))

        assertFalse(SemanticVersion.isNewer("v1.0.0", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("v1.0.0", "1.0.0-debug"))
        assertFalse(SemanticVersion.isNewer("v1.0.0-alpha.1", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("v0.9.9", "1.0.0"))
    }

    @Test
    fun `parseRelease extracts assets, ABI match, and sha256 digest cleanly`() {
        val releaseJson = """
            {
              "tag_name": "v1.1.0",
              "name": "Qing Gallery v1.1.0",
              "body": "Performance release.\nSHA256: aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "html_url": "https://github.com/wg2038/qing-gallery/releases/tag/v1.1.0",
              "published_at": "2026-12-06T10:00:00Z",
              "prerelease": false,
              "assets": [
                {
                  "name": "qing-gallery-armeabi-v7a.apk",
                  "browser_download_url": "https://example.com/v7a.apk",
                  "size": 12000000
                },
                {
                  "name": "qing-gallery-arm64-v8a.apk",
                  "browser_download_url": "https://example.com/arm64.apk",
                  "size": 15000000,
                  "digest": "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
                },
                {
                  "name": "qing-gallery-arm64-v8a-unsigned.apk",
                  "browser_download_url": "https://example.com/arm64-unsigned.apk",
                  "size": 14000000
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubJsonParser.parseRelease(releaseJson)
        assertNotNull(parsed)
        assertEquals("v1.1.0", parsed!!.tagName)
        assertEquals(3, parsed.assets.size)

        val arm64 = GitHubJsonParser.selectMatchingApkAsset(
            assets = parsed.assets,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        )
        assertNotNull(arm64)
        assertEquals("qing-gallery-arm64-v8a.apk", arm64!!.name)
        assertEquals(15000000L, arm64.sizeBytes)
        assertEquals(
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            arm64.sha256Digest,
        )

        val fallback = GitHubJsonParser.selectMatchingApkAsset(
            assets = parsed.assets,
            supportedAbis = listOf("x86_64"),
        )
        assertNotNull(fallback)
        assertFalse(fallback!!.name.contains("unsigned"))
    }

    @Test
    fun `parseRelease normalizes case and whitespace in sha256 digests and rejects invalid digests`() {
        val releaseJson = """
            {
              "tag_name": "v1.2.0",
              "name": "Qing Gallery v1.2.0",
              "body": "notes",
              "html_url": "https://github.com/wg2038/qing-gallery/releases/tag/v1.2.0",
              "published_at": "2026-12-06T10:00:00Z",
              "prerelease": false,
              "assets": [
                {
                  "name": "qing-gallery-arm64-v8a.apk",
                  "browser_download_url": "https://example.com/arm64.apk",
                  "size": 15000000,
                  "digest": "SHA256:${"A".repeat(64)}"
                },
                {
                  "name": "qing-gallery-armeabi-v7a.apk",
                  "browser_download_url": "https://example.com/v7a.apk",
                  "size": 12000000,
                  "digest": "  Sha256:${"B".repeat(64)}  "
                },
                {
                  "name": "qing-gallery-x86_64.apk",
                  "browser_download_url": "https://example.com/x86.apk",
                  "size": 13000000,
                  "digest": "sha256:not-a-valid-digest"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubJsonParser.parseRelease(releaseJson)
        assertNotNull(parsed)
        val byName = parsed!!.assets.associateBy { it.name }
        assertEquals("a".repeat(64), byName.getValue("qing-gallery-arm64-v8a.apk").sha256Digest)
        assertEquals("b".repeat(64), byName.getValue("qing-gallery-armeabi-v7a.apk").sha256Digest)
        assertNull(byName.getValue("qing-gallery-x86_64.apk").sha256Digest)
    }

    @Test
    fun `body sha256 fallback is isolated per asset in multi-apk releases`() {
        val arm64Hash = "b".repeat(64)
        val armeabiHash = "c".repeat(64)
        val orphanHash = "a".repeat(64)
        val releaseJson = """
            {
              "tag_name": "v1.3.0",
              "name": "Qing Gallery v1.3.0",
              "body": "qing-gallery-arm64-v8a.apk sha256:$arm64Hash\nqing-gallery-armeabi-v7a.apk sha256:$armeabiHash\nSHA256: $orphanHash",
              "html_url": "https://github.com/wg2038/qing-gallery/releases/tag/v1.3.0",
              "published_at": "2026-12-06T10:00:00Z",
              "prerelease": false,
              "assets": [
                {
                  "name": "qing-gallery-arm64-v8a.apk",
                  "browser_download_url": "https://example.com/arm64.apk",
                  "size": 15000000
                },
                {
                  "name": "qing-gallery-armeabi-v7a.apk",
                  "browser_download_url": "https://example.com/v7a.apk",
                  "size": 12000000
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubJsonParser.parseRelease(releaseJson)
        assertNotNull(parsed)
        val byName = parsed!!.assets.associateBy { it.name }
        assertEquals(arm64Hash, byName.getValue("qing-gallery-arm64-v8a.apk").sha256Digest)
        assertEquals(armeabiHash, byName.getValue("qing-gallery-armeabi-v7a.apk").sha256Digest)
        assertTrue(parsed.assets.none { it.sha256Digest == orphanHash })
    }

    @Test
    fun `single apk release still falls back to the body sha256`() {
        val hash = "d".repeat(64)
        val releaseJson = """
            {
              "tag_name": "v1.4.0",
              "name": "Qing Gallery v1.4.0",
              "body": "SHA256: $hash",
              "html_url": "https://github.com/wg2038/qing-gallery/releases/tag/v1.4.0",
              "published_at": "2026-12-06T10:00:00Z",
              "prerelease": false,
              "assets": [
                {
                  "name": "qing-gallery-arm64-v8a.apk",
                  "browser_download_url": "https://example.com/arm64.apk",
                  "size": 15000000
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubJsonParser.parseRelease(releaseJson)
        assertNotNull(parsed)
        assertEquals(hash, parsed!!.assets.single().sha256Digest)
    }

    @Test
    fun `parseCommitsList extracts message headline, body, short SHA and author login`() {
        val commitsJson = """
            [
              {
                "sha": "a8b4ca23e9065e01fcad047dcc6a3342c60aa234",
                "html_url": "https://github.com/wg2038/qing-gallery/commit/a8b4ca23e9065e01fcad047dcc6a3342c60aa234",
                "commit": {
                  "message": "feat: smooth 120Hz scrolling\n\nAdded MediaStoreThumbnailFetcher and Baseline Profile.",
                  "author": {
                    "name": "wg2038",
                    "date": "2026-12-05T10:15:00Z"
                  }
                },
                "author": {
                  "login": "wg2038"
                }
              }
            ]
        """.trimIndent()

        val commits = GitHubJsonParser.parseCommitsList(commitsJson)
        assertEquals(1, commits.size)
        val c = commits.first()
        assertEquals("a8b4ca2", c.shortSha)
        assertEquals("feat: smooth 120Hz scrolling", c.title)
        assertEquals("Added MediaStoreThumbnailFetcher and Baseline Profile.", c.body)
        assertEquals("wg2038", c.authorLogin)
        assertEquals("2026-12-05T10:15:00Z", c.dateIso)
    }

    @Test
    fun `parseReleasesListOrNull distinguishes valid empty array from malformed JSON`() {
        assertEquals(emptyList<GitHubReleaseInfo>(), GitHubJsonParser.parseReleasesListOrNull("[]"))
        assertEquals(emptyList<GitHubReleaseInfo>(), GitHubJsonParser.parseReleasesListOrNull("  [ ]  "))
        assertNull(GitHubJsonParser.parseReleasesListOrNull("[broken json]"))
        assertNull(GitHubJsonParser.parseReleasesListOrNull("{}"))
        assertNull(GitHubJsonParser.parseReleasesListOrNull("[]trailing"))
        assertEquals(emptyList<GitHubReleaseInfo>(), GitHubJsonParser.parseReleasesList("[broken json]"))
    }
}
