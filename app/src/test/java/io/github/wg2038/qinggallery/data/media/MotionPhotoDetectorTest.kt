package io.github.wg2038.qinggallery.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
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
