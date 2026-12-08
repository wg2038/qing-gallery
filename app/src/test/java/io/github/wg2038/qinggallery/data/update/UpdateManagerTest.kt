package io.github.wg2038.qinggallery.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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
