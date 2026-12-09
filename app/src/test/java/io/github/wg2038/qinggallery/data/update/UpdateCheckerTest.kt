package io.github.wg2038.qinggallery.data.update

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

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
}
