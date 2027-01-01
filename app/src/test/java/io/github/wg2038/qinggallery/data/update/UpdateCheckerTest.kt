package io.github.wg2038.qinggallery.data.update

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateCheckerTest {

    private fun testDispatchers(): DispatcherProvider {
        val d = UnconfinedTestDispatcher()
        return object : DispatcherProvider {
            override val io: CoroutineDispatcher = d
            override val default: CoroutineDispatcher = d
            override val main: CoroutineDispatcher = d
        }
    }

    private fun releaseJson(tag: String, prerelease: Boolean = false): String =
        """{"tag_name":"$tag","name":"Qing Gallery $tag","body":"notes","html_url":"https://github.com/wg2038/qing-gallery/releases/tag/$tag","published_at":"2026-12-06T10:00:00Z","prerelease":$prerelease,"assets":[{"name":"qing-gallery-$tag-arm64-v8a.apk","browser_download_url":"https://example.com/app.apk","size":15000000}]}"""

    @Test
    fun `readBoundedUtf8 decodes payloads within the limit`() {
        val text = "héllo — 你好"
        val decoded = readBoundedUtf8(
            ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)),
            maxBytes = 1024,
        )
        assertEquals(text, decoded)
    }

    @Test
    fun `readBoundedUtf8 rejects payloads over the limit instead of buffering them`() {
        val input = ByteArrayInputStream(ByteArray(2048))
        assertThrows(IllegalStateException::class.java) {
            readBoundedUtf8(input, maxBytes = 1024)
        }
    }

    @Test
    fun `offline latest release falls back to the releases cache when the latest cache is empty`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val metaDir = File(context.cacheDir, "github_meta").apply { mkdirs() }
        val latestCache = File(metaDir, "latest_release.json")
        val releasesCache = File(metaDir, "releases.json")
        try {
            latestCache.delete()
            releasesCache.writeText("[" + releaseJson("v9.9.9") + "]", Charsets.UTF_8)
            val checker = UpdateChecker(context, testDispatchers())

            // No active network in this sandbox, so the offline chain runs:
            // missing latest cache must fall through to the releases cache.
            val fromReleases = checker.checkLatestRelease(currentVersion = "1.0.0")
            assertTrue(fromReleases.fromCache)
            assertEquals("v9.9.9", fromReleases.release?.tagName)

            // A present latest-release cache still wins over the list cache.
            latestCache.writeText(releaseJson("v1.2.3"), Charsets.UTF_8)
            val fromLatest = checker.checkLatestRelease(currentVersion = "1.0.0")
            assertTrue(fromLatest.fromCache)
            assertEquals("v1.2.3", fromLatest.release?.tagName)
        } finally {
            latestCache.delete()
            releasesCache.delete()
        }
    }

    @Test
    fun `offline releases cache skips prerelease entries`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val metaDir = File(context.cacheDir, "github_meta").apply { mkdirs() }
        val latestCache = File(metaDir, "latest_release.json")
        val releasesCache = File(metaDir, "releases.json")
        try {
            latestCache.delete()
            releasesCache.writeText(
                "[" + releaseJson("v2.0.0", prerelease = true) + "," + releaseJson("v1.2.3") + "]",
                Charsets.UTF_8,
            )
            val checker = UpdateChecker(context, testDispatchers())

            val stable = checker.checkLatestRelease(currentVersion = "1.0.0")
            assertTrue(stable.fromCache)
            assertEquals("v1.2.3", stable.release?.tagName)

            // A cache holding only prereleases has no stable release to offer.
            releasesCache.writeText(
                "[" + releaseJson("v2.0.0", prerelease = true) + "]",
                Charsets.UTF_8,
            )
            val prereleaseOnly = checker.checkLatestRelease(currentVersion = "1.0.0")
            assertNull(prereleaseOnly.release)
            assertEquals(UpdateCheckOutcome.CHECK_FAILED, prereleaseOnly.outcome)
        } finally {
            latestCache.delete()
            releasesCache.delete()
        }
    }

    @Test
    fun `writeTextAtomically replaces the target and leaves no temp file`() {
        val dir = Files.createTempDirectory("update_cache_").toFile()
        try {
            val target = File(dir, "latest_release.json")
            target.writeText("stale", Charsets.UTF_8)

            writeTextAtomically(target, "{\"tag_name\":\"v1\"}")

            assertEquals("{\"tag_name\":\"v1\"}", target.readText(Charsets.UTF_8))
            assertFalse(File(dir, "latest_release.json.tmp").exists())
            assertTrue(dir.listFiles().orEmpty().all { it.name == target.name })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `writeTextAtomically supports concurrent writers without temp-file collisions`() {
        val dir = Files.createTempDirectory("update_cache_concurrent_").toFile()
        try {
            val target = File(dir, "releases.json")
            val payloads = (1..8).map { """{"batch":$it,"data":"${"x".repeat(512)}"}""" }
            val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
            val threads = payloads.map { payload ->
                Thread {
                    repeat(5) {
                        runCatching { writeTextAtomically(target, payload) }
                            .onFailure { errors.add(it) }
                    }
                }
            }
            threads.forEach { it.start() }
            threads.forEach { it.join(15_000L) }

            assertTrue("Unexpected concurrent write errors: $errors", errors.isEmpty())
            assertTrue(target.readText(Charsets.UTF_8) in payloads)
            assertTrue(dir.listFiles().orEmpty().all { it.name == target.name })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `daily silent check throttles network calls within 24 hours and re-evaluates cache`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val metaDir = File(context.cacheDir, "github_meta").apply { mkdirs() }
        val latestCache = File(metaDir, "latest_release.json")
        val lastAutoCheck = File(metaDir, "last_auto_check_ms.txt")
        var networkCalls = 0
        try {
            latestCache.writeText(releaseJson("v1.2.0"), Charsets.UTF_8)
            lastAutoCheck.delete()
            val checker = object : UpdateChecker(context, testDispatchers()) {
                override suspend fun checkLatestRelease(currentVersion: String): UpdateCheckResult {
                    networkCalls++
                    return UpdateCheckResult(
                        release = io.github.wg2038.qinggallery.domain.update.GitHubJsonParser.parseRelease(
                            releaseJson("v1.2.0"),
                        ),
                        matchingAsset = null,
                        isUpdateAvailable = currentVersion == "1.0.0",
                        fromCache = false,
                        outcome = if (currentVersion == "1.0.0") {
                            UpdateCheckOutcome.UPDATE_AVAILABLE
                        } else {
                            UpdateCheckOutcome.UP_TO_DATE
                        },
                    )
                }
            }

            val day1 = 1_700_000_000_000L
            val first = checker.checkLatestReleaseIfDailyDue(currentVersion = "1.0.0", nowEpochMillis = day1)
            assertEquals(1, networkCalls)
            assertEquals(UpdateCheckOutcome.UPDATE_AVAILABLE, first.outcome)

            // 12 hours later: throttled, zero network calls, re-evaluates cache against upgraded version.
            val withinDay = checker.checkLatestReleaseIfDailyDue(
                currentVersion = "1.2.0",
                nowEpochMillis = day1 + 12L * 60L * 60L * 1000L,
            )
            assertEquals(1, networkCalls)
            assertTrue(withinDay.fromCache)
            assertEquals(UpdateCheckOutcome.UP_TO_DATE, withinDay.outcome)

            // 24 hours later: due again, hits network once more.
            checker.checkLatestReleaseIfDailyDue(
                currentVersion = "1.0.0",
                nowEpochMillis = day1 + UpdateChecker.AUTO_UPDATE_CHECK_INTERVAL_MS,
            )
            assertEquals(2, networkCalls)
        } finally {
            latestCache.delete()
            lastAutoCheck.delete()
        }
    }

    @Test
    fun `cached check prefers newer releases cache over stale latest release cache`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val metaDir = File(context.cacheDir, "github_meta").apply { mkdirs() }
        val latestCache = File(metaDir, "latest_release.json")
        val releasesCache = File(metaDir, "releases.json")
        val lastAutoCheck = File(metaDir, "last_auto_check_ms.txt")
        try {
            latestCache.writeText(releaseJson("v1.0.2"), Charsets.UTF_8)
            latestCache.setLastModified(1_700_000_000_000L)
            releasesCache.writeText("[" + releaseJson("v1.0.3") + "," + releaseJson("v1.0.2") + "]", Charsets.UTF_8)
            releasesCache.setLastModified(1_700_000_060_000L)
            val nowMs = 1_700_000_120_000L
            lastAutoCheck.writeText(nowMs.toString(), Charsets.UTF_8)

            val checker = UpdateChecker(context, testDispatchers())
            val cachedOnly = checker.checkLatestReleaseCachedOnly(currentVersion = "1.0.1")
            assertEquals("v1.0.3", cachedOnly?.release?.tagName)
            assertTrue(cachedOnly?.isUpdateAvailable == true)

            val dailyWithinWindow = checker.checkLatestReleaseIfDailyDue(
                currentVersion = "1.0.1",
                nowEpochMillis = nowMs + 60_000L,
            )
            assertTrue(dailyWithinWindow.fromCache)
            assertEquals("v1.0.3", dailyWithinWindow.release?.tagName)
        } finally {
            latestCache.delete()
            releasesCache.delete()
            lastAutoCheck.delete()
        }
    }

    @Test
    fun `malformed releases array payload preserves valid cache and never reports NO_RELEASES`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val metaDir = File(context.cacheDir, "github_meta").apply { mkdirs() }
        val latestCache = File(metaDir, "latest_release.json")
        val releasesCache = File(metaDir, "releases.json")
        val cachedLatest = releaseJson("v1.5.0")
        val cachedList = "[" + releaseJson("v1.5.0") + "]"
        try {
            latestCache.writeText(cachedLatest, Charsets.UTF_8)
            releasesCache.writeText(cachedList, Charsets.UTF_8)

            val malformedChecker = object : UpdateChecker(context, testDispatchers()) {
                override fun canReachNetwork(): Boolean = true
                override suspend fun fetchUrlText(urlString: String): String =
                    if (urlString == io.github.wg2038.qinggallery.domain.update.QingRepoConfig.RELEASES_API_URL) {
                        "[broken json]"
                    } else {
                        throw IllegalStateException("404")
                    }
            }

            val withCache = malformedChecker.checkLatestRelease(currentVersion = "1.0.0")
            assertTrue(withCache.fromCache)
            assertEquals(UpdateCheckOutcome.UPDATE_AVAILABLE, withCache.outcome)
            assertEquals("v1.5.0", withCache.release?.tagName)
            assertEquals(cachedLatest, latestCache.readText(Charsets.UTF_8))
            assertEquals(cachedList, releasesCache.readText(Charsets.UTF_8))

            // Without cache, malformed array must return CHECK_FAILED, never NO_RELEASES.
            latestCache.delete()
            releasesCache.delete()
            val withoutCache = malformedChecker.checkLatestRelease(currentVersion = "1.0.0")
            assertEquals(UpdateCheckOutcome.CHECK_FAILED, withoutCache.outcome)
            assertFalse(releasesCache.exists())

            // Valid empty array "[]" must still classify as NO_RELEASES and clear stale latest cache.
            latestCache.writeText(cachedLatest, Charsets.UTF_8)
            val emptyArrayChecker = object : UpdateChecker(context, testDispatchers()) {
                override fun canReachNetwork(): Boolean = true
                override suspend fun fetchUrlText(urlString: String): String =
                    if (urlString == io.github.wg2038.qinggallery.domain.update.QingRepoConfig.RELEASES_API_URL) {
                        "[]"
                    } else {
                        throw IllegalStateException("404")
                    }
            }
            val emptyResult = emptyArrayChecker.checkLatestRelease(currentVersion = "1.0.0")
            assertEquals(UpdateCheckOutcome.NO_RELEASES, emptyResult.outcome)
            assertFalse(emptyResult.fromCache)
            assertFalse(latestCache.exists())
            assertEquals("[]", releasesCache.readText(Charsets.UTF_8))
        } finally {
            latestCache.delete()
            releasesCache.delete()
        }
    }

    @Test
    fun `cancelled update check rethrows cancellation instead of falling back to network or cache`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        var calls = 0
        val checker = object : UpdateChecker(context, testDispatchers()) {
            override fun canReachNetwork(): Boolean = true
            override suspend fun fetchUrlText(urlString: String): String {
                calls++
                throw kotlinx.coroutines.CancellationException("cancelled")
            }
        }
        var cancelled = false
        try {
            checker.checkLatestRelease(currentVersion = "1.0.0")
        } catch (_: kotlinx.coroutines.CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertEquals(1, calls)
    }

}
