package io.github.wg2038.qinggallery.data.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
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
    fun `detects Camera prefix motion photo flag and presentation timestamp`() {
        val xmp = """<x:xmpmeta><rdf:RDF><rdf:Description Camera:MotionPhoto="1" Camera:MotionPhotoPresentationTimestampUs="345000"><Container:Directory><rdf:Seq><rdf:li Container:Item:Semantic="Primary" Container:Item:Mime="image/jpeg"/><rdf:li Container:Item:Semantic="MotionPhoto" Container:Item:Mime="video/mp4" Container:Item:Length="2048"/></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val jpegPrefix = buildFakeJpeg(xmp)
        val mp4Tail = buildFakeMp4Box(totalLen = 2048, brand = "mp42")
        val combined = jpegPrefix + mp4Tail

        val detected = MotionPhotoDetector.detect(combined)
        assertNotNull(detected)
        assertEquals(jpegPrefix.size.toLong(), detected!!.videoOffsetBytes)
        assertEquals(2048L, detected.videoLengthBytes)
        assertEquals(345000L, detected.presentationTimestampUs)

        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong(),
        )
        assertEquals(detected, streamed)
    }

    @Test
    fun `detects multi-item Container Directory with trailing GainMap length and padding`() {
        val xmp = """<x:xmpmeta><rdf:RDF><rdf:Description Camera:MotionPhoto="1" Camera:MotionPhotoPresentationTimestampUs="500000"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="2048" Item:Padding="0"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="512" Item:Padding="16"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val jpegPrefix = buildFakeJpeg(xmp)
        val mp4Segment = buildFakeMp4Box(totalLen = 2048, brand = "mp42")
        val trailingGainMapAndPadding = ByteArray(512 + 16) { 0x5A }
        val combined = jpegPrefix + mp4Segment + trailingGainMapAndPadding

        val detected = MotionPhotoDetector.detect(combined)
        assertNotNull(detected)
        assertEquals(jpegPrefix.size.toLong(), detected!!.videoOffsetBytes)
        assertEquals(2048L, detected.videoLengthBytes)
        assertEquals(500000L, detected.presentationTimestampUs)

        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong(),
        )
        assertEquals(detected, streamed)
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

    @Test
    fun `pruneMotionPreviewCache deletes stale orphaned tmp files and keeps recent ones`() {
        val dir = Files.createTempDirectory("motion_preview_prune_tmp_").toFile()
        try {
            val now = 1_700_000_000_000L
            val staleTmp = File(dir, "motion_1_100.mp4.stale.tmp").apply {
                writeBytes(ByteArray(16))
                setLastModified(now - MAX_MOTION_PREVIEW_TMP_AGE_MS - 1_000L)
            }
            val recentTmp = File(dir, "motion_2_200.mp4.active.tmp").apply {
                writeBytes(ByteArray(16))
                setLastModified(now - 60_000L)
            }
            val unrelatedTmp = File(dir, "other.tmp").apply {
                writeBytes(ByteArray(16))
                setLastModified(now - MAX_MOTION_PREVIEW_TMP_AGE_MS - 10_000L)
            }

            pruneMotionPreviewCache(dir, nowMs = now)

            assertFalse(staleTmp.exists())
            assertTrue(recentTmp.exists())
            assertTrue(unrelatedTmp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `streaming detection matches array detection for xmp length`() {
        val xmp = """<x:xmpmeta><rdf:RDF><rdf:Description GCamera:MotionPhoto="1" GCamera:MotionPhotoPresentationTimestampUs="125000"><Container:Directory><rdf:Seq><rdf:li Container:Item:Semantic="MotionPhoto" Container:Item:Length="2048"/></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val combined = buildFakeJpeg(xmp) + buildFakeMp4Box(totalLen = 2048, brand = "mp42")

        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong(),
        )
        assertNotNull(streamed)
        assertEquals(MotionPhotoDetector.detect(combined), streamed)
    }

    @Test
    fun `streaming detection matches array detection across many chunks`() {
        val jpegPrefix = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0xD8)
            write(ByteArray(200_000) { 0x11 })
            write(0xFF)
            write(0xD9)
        }.toByteArray()
        val combined = jpegPrefix + buildFakeMp4Box(totalLen = 2048, brand = "isom")

        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong(),
        )
        assertNotNull(streamed)
        assertEquals(MotionPhotoDetector.detect(combined), streamed)
        assertEquals(jpegPrefix.size.toLong(), streamed!!.videoOffsetBytes)
    }

    @Test
    fun `streaming detection finds samsung marker straddling a chunk boundary`() {
        val out = ByteArrayOutputStream()
        out.write(0xFF)
        out.write(0xD8)
        // Marker starts at 65530, four bytes before the first 64 KiB chunk ends.
        out.write(ByteArray(65528) { 0x43 })
        out.write("MotionPhoto_Data".toByteArray(Charsets.US_ASCII))
        out.write(buildFakeMp4Box(totalLen = 1200, brand = "mp42"))
        val combined = out.toByteArray()

        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong(),
        )
        assertNotNull(streamed)
        assertEquals(MotionPhotoDetector.detect(combined), streamed)
        assertEquals(65530L + "MotionPhoto_Data".length, streamed!!.videoOffsetBytes)
    }

    @Test
    fun `streaming detection prefers actual read length over stale reported total`() {
        val jpegPrefix = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0xD8)
            // Past the 256 KB header window so the reported total length is used
            // for candidate bounds, while the scan still reads the whole stream.
            write(ByteArray(300_000) { 0x11 })
            write(0xFF)
            write(0xD9)
        }.toByteArray()
        val combined = jpegPrefix + buildFakeMp4Box(totalLen = 2048, brand = "isom")

        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong() + 50_000L,
        )

        assertNotNull(streamed)
        assertEquals(jpegPrefix.size.toLong(), streamed!!.videoOffsetBytes)
        assertEquals(2048L, streamed.videoLengthBytes)
    }

    @Test
    fun `streaming detection returns null without a motion payload`() {
        val combined = buildFakeJpeg(extraText = "normal photo metadata") + ByteArray(256)
        val streamed = MotionPhotoDetector.detectStreaming(
            { ByteArrayInputStream(combined) },
            combined.size.toLong(),
        )
        assertNull(streamed)
    }

    @Test
    fun `writeMotionSlice writes only the bounded slice`() {
        val output = ByteArrayOutputStream()
        val written = writeMotionSlice(
            ByteArrayInputStream(byteArrayOf(9, 9, 1, 2, 3, 4, 9)),
            output,
            offset = 2,
            length = 4,
        )
        assertEquals(4L, written)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), output.toByteArray())
    }

    @Test
    fun `writeMotionSlice rejects null streams and empty slices`() {
        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            writeMotionSlice(null, output, offset = 0, length = 8)
        }
        assertThrows(IllegalStateException::class.java) {
            writeMotionSlice(ByteArrayInputStream(ByteArray(8)), null, offset = 0, length = 8)
        }
        assertThrows(IllegalStateException::class.java) {
            writeMotionSlice(ByteArrayInputStream(ByteArray(0)), output, offset = 0, length = 8)
        }
        assertEquals(0, output.size())
    }

    @Test
    fun `writeMotionPrefix writes the prefix and rejects null or empty input`() {
        val output = ByteArrayOutputStream()
        val written = writeMotionPrefix(
            ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5)),
            output,
            length = 3,
        )
        assertEquals(3L, written)
        assertArrayEquals(byteArrayOf(1, 2, 3), output.toByteArray())

        assertThrows(IllegalStateException::class.java) {
            writeMotionPrefix(null, output, length = 3)
        }
        assertThrows(IllegalStateException::class.java) {
            writeMotionPrefix(ByteArrayInputStream(ByteArray(3)), null, length = 3)
        }
        assertThrows(IllegalStateException::class.java) {
            writeMotionPrefix(ByteArrayInputStream(ByteArray(0)), output, length = 3)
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
