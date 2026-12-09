package io.github.wg2038.qinggallery.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MotionPhotoDetectorTest {

    @Test
    fun `detects jpeg with appended mp4 ftyp box via xmp length`() {
        val xmp = """<x:xmpmeta><rdf:RDF><rdf:Description GCamera:MotionPhoto="1" GCamera:MotionPhotoPresentationTimestampUs="125000"><Container:Directory><rdf:Seq><rdf:li Container:Item:Semantic="MotionPhoto" Container:Item:Length="2048"/></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val jpegPrefix = buildFakeJpeg(xmp)
        val mp4Tail = buildFakeMp4Box(totalLen = 2048, brand = "mp42")
        val combined = jpegPrefix + mp4Tail

        val detected = MotionPhotoDetector.detect(combined)
        assertNotNull(detected)
        assertEquals(jpegPrefix.size.toLong(), detected!!.videoOffsetBytes)
        assertEquals(2048L, detected.videoLengthBytes)
        assertEquals(125000L, detected.presentationTimestampUs)
    }

    @Test
    fun `detects generic jpeg eoi followed by ftyp mp4 without xmp`() {
        val jpegPrefix = buildFakeJpeg(extraText = "")
        val mp4Tail = buildFakeMp4Box(totalLen = 1500, brand = "isom")
        val combined = jpegPrefix + mp4Tail

        val detected = MotionPhotoDetector.detect(combined)
        assertNotNull(detected)
        assertEquals(jpegPrefix.size.toLong(), detected!!.videoOffsetBytes)
        assertEquals(1500L, detected.videoLengthBytes)
    }

    @Test
    fun `returns null for standard jpeg without embedded video`() {
        val plainJpeg = buildFakeJpeg(extraText = "normal photo metadata") + ByteArray(256)
        assertNull(MotionPhotoDetector.detect(plainJpeg))
    }

    @Test
    fun `pruneMotionPreviewCache keeps the newest previews within the count bound`() {
        val dir = Files.createTempDirectory("motion_preview_prune_").toFile()
        try {
            val now = System.currentTimeMillis()
            val files = (1..MAX_MOTION_PREVIEW_FILES + 2).map { index ->
                File(dir, "motion_$index.mp4").apply {
                    writeBytes(ByteArray(10))
                    setLastModified(now - index * 1_000L)
                }
            }
            val unrelated = File(dir, "notes.txt").apply { writeBytes(ByteArray(4)) }
            val newest = files.first()

            pruneMotionPreviewCache(dir, keepFile = newest)

            assertTrue(newest.exists())
            assertEquals(MAX_MOTION_PREVIEW_FILES, files.count { it.exists() })
            assertFalse(files.last().exists())
            assertTrue(unrelated.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `pruneMotionPreviewCache enforces the byte bound and always keeps the requested file`() {
        val dir = Files.createTempDirectory("motion_preview_prune_bytes_").toFile()
        try {
            val now = System.currentTimeMillis()
            val newest = File(dir, "motion_new.mp4").apply {
                writeBytes(ByteArray(100))
                setLastModified(now - 1_000L)
            }
            val middle = File(dir, "motion_mid.mp4").apply {
                writeBytes(ByteArray(100))
                setLastModified(now - 2_000L)
            }
            val oldestKept = File(dir, "motion_old.mp4").apply {
                writeBytes(ByteArray(100))
                setLastModified(now - 3_000L)
            }

            // Byte bound admits only the newest 100-byte preview; the explicitly
            // kept oldest file survives regardless.
            pruneMotionPreviewCache(dir, keepFile = oldestKept, maxFiles = 10, maxBytes = 150L)

            assertTrue(newest.exists())
            assertFalse(middle.exists())
            assertTrue(oldestKept.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun buildFakeJpeg(extraText: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF)
        out.write(0xD8) // SOI
        out.write(0xFF)
        out.write(0xE1) // APP1
        val payload = extraText.toByteArray(Charsets.ISO_8859_1)
        val len = payload.size + 2
        out.write((len ushr 8) and 0xFF)
        out.write(len and 0xFF)
        out.write(payload)
        out.write(ByteArray(128) { 0x11 })
        out.write(0xFF)
        out.write(0xD9) // EOI
        return out.toByteArray()
    }

    private fun buildFakeMp4Box(totalLen: Int, brand: String): ByteArray {
        val bytes = ByteArray(totalLen)
        ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(24)
        "ftyp".toByteArray(Charsets.US_ASCII).copyInto(bytes, 4)
        brand.toByteArray(Charsets.US_ASCII).copyInto(bytes, 8)
        return bytes
    }
}
