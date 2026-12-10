package io.github.wg2038.qinggallery.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URL

class UpdateManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `relative redirects resolve against the current https url`() {
        assertEquals(
            "https://github.com/wg2038/qing/releases/download/v1/app.apk",
            resolveHttpsRedirect(
                currentUrl = "https://github.com/wg2038/qing/releases/latest",
                location = "./download/v1/app.apk",
            ),
        )
        assertEquals(
            "https://objects.githubusercontent.com/asset.apk",
            resolveHttpsRedirect(
                currentUrl = "https://github.com/wg2038/qing/releases/latest",
                location = "//objects.githubusercontent.com/asset.apk",
            ),
        )
    }

    @Test
    fun `only explicit redirect status codes are treated as redirects`() {
        listOf(301, 302, 303, 307, 308).forEach { code ->
            assertTrue("expected $code to be a redirect", isRedirectStatusCode(code))
        }
        listOf(200, 204, 300, 304, 399, 404).forEach { code ->
            assertFalse("expected $code not to be a redirect", isRedirectStatusCode(code))
        }
    }

    @Test
    fun `https allowlist accepts github hosts and rejects lookalikes and downgrades`() {
        validateAllowedHttpsUrl(URL("https://github.com/wg2038/qing-gallery/releases/download/v1/app.apk"))
        validateAllowedHttpsUrl(URL("https://api.github.com/repos/wg2038/qing-gallery/releases/latest"))
        validateAllowedHttpsUrl(URL("https://objects.githubusercontent.com/asset.apk"))
        validateAllowedHttpsUrl(URL("https://release-assets.githubusercontent.com/asset.apk"))

        assertThrows(IOException::class.java) {
            validateAllowedHttpsUrl(URL("https://evil.example.com/app.apk"))
        }
        assertThrows(IOException::class.java) {
            validateAllowedHttpsUrl(URL("http://github.com/app.apk"))
        }
        assertThrows(IOException::class.java) {
            validateAllowedHttpsUrl(URL("https://github.com.evil.example.com/app.apk"))
        }
        assertThrows(IOException::class.java) {
            validateAllowedHttpsUrl(URL("https://evilgithubusercontent.com/app.apk"))
        }
        assertThrows(IOException::class.java) {
            validateAllowedHttpsUrl(URL("https://notgithub.com/app.apk"))
        }
        // A redirect hop to a non-allowlisted HTTPS host is rejected too.
        assertThrows(IOException::class.java) {
            resolveHttpsRedirect(
                currentUrl = "https://github.com/wg2038/qing-gallery/releases/latest",
                location = "https://evil.example.com/app.apk",
            )
        }
    }

    @Test
    fun `redirects that downgrade to http or non-network schemes are rejected`() {
        val downgrade = runCatching {
            resolveHttpsRedirect(
                currentUrl = "https://github.com/wg2038/qing/releases/latest",
                location = "http://evil.example.com/app.apk",
            )
        }
        assertTrue(downgrade.isFailure)

        val file = runCatching {
            resolveHttpsRedirect(
                currentUrl = "https://github.com/wg2038/qing/releases/latest",
                location = "file:///data/local/tmp/app.apk",
            )
        }
        assertTrue(file.isFailure)
    }

    @Test
    fun `stale apk and part files are purged while the current download is kept`() {
        val dir = tempFolder.newFolder("updates")
        val keep = File(dir, "qing_v2.apk").apply { writeText("current") }
        val oldApk = File(dir, "qing_v1.apk").apply { writeText("old") }
        val oldPart = File(dir, "qing_v2.apk.part").apply { writeText("partial") }
        val unrelated = File(dir, "notes.txt").apply { writeText("keep me") }

        purgeStaleUpdateFiles(dir, keep)

        assertTrue(keep.exists())
        assertFalse(oldApk.exists())
        assertFalse(oldPart.exists())
        assertTrue(unrelated.exists())
    }
}
