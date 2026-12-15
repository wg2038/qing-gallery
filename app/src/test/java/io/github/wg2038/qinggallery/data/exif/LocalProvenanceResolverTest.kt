package io.github.wg2038.qinggallery.data.exif

import io.github.wg2038.qinggallery.domain.model.AiMediaKind
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaProvenance
import io.github.wg2038.qinggallery.ui.viewer.components.formatAiProvenanceSubtitle
import io.github.wg2038.qinggallery.ui.viewer.components.formatDimensionSubtitle
import io.github.wg2038.qinggallery.ui.viewer.components.formatStorageDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class LocalProvenanceResolverTest {

    @Test
    fun `jpeg app11 c2pa with trainedAlgorithmicMedia and Google LLC is parsed`() {
        val c2paPayload = (
            "JP\u0000\u0001\u0000\u0000\u0000\u0001" +
                "jumbc2pa" +
                "claim_generator=\"Google LLC\"" +
                "http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
            ).toByteArray(Charsets.UTF_8)
        val jpegBytes = buildJpeg(
            segments = listOf(
                0xEB to c2paPayload,
            ),
            sosPayload = byteArrayOf(0x00, 0x11, 0x22, 0x33),
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(jpegBytes))
        val merged = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(),
            container = container,
        )

        assertNotNull(merged)
        assertTrue(merged!!.hasContentCredentials)
        assertEquals(AiMediaKind.GENERATED, merged.aiKind)
        assertEquals("Google", merged.generatorName)
    }

    @Test
    fun `jpeg app1 xmp parses attribute and element DigitalSourceType including edited composite`() {
        val xmpAttributeXml = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:iptcExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:xmp="http://ns.adobe.com/xap/1.0/"
                  iptcExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia"
                  xmp:CreatorTool="Adobe Photoshop 26.0" />
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val app1XmpPayload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII) +
            xmpAttributeXml.toByteArray(Charsets.UTF_8)
        val jpegBytes = buildJpeg(segments = listOf(0xE1 to app1XmpPayload))

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(jpegBytes))
        assertEquals(AiMediaKind.EDITED, container.xmpAiKind)
        assertEquals("Adobe Photoshop", container.xmpGenerator)
        assertFalse(container.hasContentCredentials)

        val xmpElementXml = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:Iptc4xmpExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <Iptc4xmpExt:DigitalSourceType>http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia</Iptc4xmpExt:DigitalSourceType>
                  <dc:creator><rdf:Seq><rdf:li>Google AI</rdf:li></rdf:Seq></dc:creator>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val elementParsed = LocalProvenanceResolver.parseXmpProvenance(xmpElementXml)
        assertEquals(AiMediaKind.GENERATED, elementParsed.aiKind)
        assertEquals("Google", elementParsed.generatorName)
    }

    @Test
    fun `png caBX after IDAT for ChatGPT scenario is detected while skipping IDAT`() {
        val cborClaim = ByteArrayOutputStream().apply {
            write("jumbc2pa".toByteArray(Charsets.US_ASCII))
            write("claim_generator_info".toByteArray(Charsets.US_ASCII))
            write("name".toByteArray(Charsets.US_ASCII))
            val appName = "ChatGPT".toByteArray(Charsets.UTF_8)
            write(0x60 + appName.size)
            write(appName)
            write("http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia".toByteArray(Charsets.US_ASCII))
        }.toByteArray()

        val fakeLargeIdat = ByteArray(16_384) { 0x55 }
        val pngBytes = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "IDAT" to fakeLargeIdat,
                "caBX" to cborClaim,
                "IEND" to ByteArray(0),
            ),
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(pngBytes))
        val merged = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(),
            container = container,
        )

        assertNotNull(merged)
        assertTrue(merged!!.hasContentCredentials)
        assertEquals(AiMediaKind.GENERATED, merged.aiKind)
        assertEquals("ChatGPT", merged.generatorName)
    }

    @Test
    fun `png iTXt XMP and tEXt parameters prompt and NovelAI Midjourney tags are detected`() {
        val compressedXmpXml = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:iptcExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/"
                  iptcExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/compositeSynthetic"
                  photoshop:Credit="Adobe Firefly" />
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val itxtPayload = buildPngItxtChunk(
            keyword = "XML:com.adobe.xmp",
            text = compressedXmpXml,
            compressed = true,
        )
        val xmpPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "iTXt" to itxtPayload,
                "IDAT" to byteArrayOf(1, 2, 3, 4),
                "IEND" to ByteArray(0),
            ),
        )
        val xmpResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(xmpPng))
        assertEquals(AiMediaKind.EDITED, xmpResult.xmpAiKind)
        assertEquals("Adobe Firefly", xmpResult.xmpGenerator)

        val sdPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "tEXt" to "parameters\u0000masterpiece, best quality\nSteps: 20, Sampler: Euler a".toByteArray(Charsets.UTF_8),
                "IDAT" to byteArrayOf(1, 2),
                "IEND" to ByteArray(0),
            ),
        )
        val sdResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(sdPng))
        assertEquals(AiMediaKind.GENERATED, sdResult.pngToolAiKind)
        assertEquals("Stable Diffusion WebUI", sdResult.pngToolGenerator)

        val comfyPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "IDAT" to byteArrayOf(1, 2),
                "tEXt" to "prompt\u0000{\"3\":{\"class_type\":\"KSampler\",\"inputs\":{\"seed\":42}}}".toByteArray(Charsets.UTF_8),
                "IEND" to ByteArray(0),
            ),
        )
        val comfyResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(comfyPng))
        assertEquals(AiMediaKind.GENERATED, comfyResult.pngToolAiKind)
        assertEquals("ComfyUI", comfyResult.pngToolGenerator)

        val comfyWorkflowPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "IDAT" to byteArrayOf(1, 2),
                "tEXt" to "workflow\u0000{\"nodes\":[{\"id\":1}],\"links\":[[1,0,2,0]]}".toByteArray(Charsets.UTF_8),
                "IEND" to ByteArray(0),
            ),
        )
        val comfyWorkflowResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(comfyWorkflowPng))
        assertEquals(AiMediaKind.GENERATED, comfyWorkflowResult.pngToolAiKind)
        assertEquals("ComfyUI", comfyWorkflowResult.pngToolGenerator)

        val archivalNotePng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "tEXt" to "workflow\u0000reviewed by editorial team".toByteArray(Charsets.UTF_8),
                "tEXt" to "prompt\u0000holiday sunset archive".toByteArray(Charsets.UTF_8),
                "tEXt" to "parameters\u0000export=srgb, quality=high".toByteArray(Charsets.UTF_8),
                "IDAT" to byteArrayOf(1, 2),
                "IEND" to ByteArray(0),
            ),
        )
        val archivalResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(archivalNotePng))
        assertNull(archivalResult.pngToolAiKind)
        assertNull(archivalResult.pngToolGenerator)

        val novelAiPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "tEXt" to "Software\u0000NovelAI".toByteArray(Charsets.UTF_8),
                "IDAT" to byteArrayOf(1, 2),
                "IEND" to ByteArray(0),
            ),
        )
        val novelAiResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(novelAiPng))
        assertEquals(AiMediaKind.GENERATED, novelAiResult.pngToolAiKind)
        assertEquals("NovelAI", novelAiResult.pngToolGenerator)

        val midjourneyPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "tEXt" to "Description\u0000a serene lake --v 6.0 --ar 16:9 Job ID: abc-123".toByteArray(Charsets.UTF_8),
                "IDAT" to byteArrayOf(1, 2),
                "IEND" to ByteArray(0),
            ),
        )
        val mjResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(midjourneyPng))
        assertEquals(AiMediaKind.GENERATED, mjResult.pngToolAiKind)
        assertEquals("Midjourney", mjResult.pngToolGenerator)
    }

    @Test
    fun `webp C2PA and XMP chunks are parsed`() {
        val c2paBytes = (
            "jumbc2pa" +
                "claim_generator=\"OpenAI\"" +
                "http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
            ).toByteArray(Charsets.UTF_8)
        val xmpBytes = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:iptcExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/"
                  iptcExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
                  photoshop:Credit="OpenAI" />
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val webpWithC2paAndXmp = buildWebp(
            listOf(
                "VP8 " to byteArrayOf(0x10, 0x20, 0x30),
                "XMP " to xmpBytes,
                "C2PA" to c2paBytes,
            ),
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(webpWithC2paAndXmp))
        assertTrue(container.hasContentCredentials)
        assertEquals(AiMediaKind.GENERATED, container.c2paAiKind)
        assertEquals("OpenAI", container.c2paGenerator)
        assertEquals(AiMediaKind.GENERATED, container.xmpAiKind)
        assertEquals("OpenAI", container.xmpGenerator)
    }

    @Test
    fun `malformed truncated and oversized chunk lengths do not throw or oom`() {
        // Truncated JPEG with huge APP11 segment length (0xFFFF) and short body
        val truncatedJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xEB.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0x63, 0x32, 0x70, 0x61,
        )
        val jpegResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(truncatedJpeg))
        assertFalse(jpegResult.hasContentCredentials)

        // PNG with huge caBX length (0x7FFF_FFFF) followed by EOF
        val hugeLengthPng = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            write(byteArrayOf(0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
            write("caBX".toByteArray(Charsets.US_ASCII))
            write(byteArrayOf(1, 2, 3, 4))
        }.toByteArray()
        val pngResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(hugeLengthPng))
        assertFalse(pngResult.hasContentCredentials)

        // PNG with chunk length 2_000_000 (within 4MB scan cap) on truncated 10-byte payload
        val truncated2MbPng = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            write(byteArrayOf(0x00, 0x1E, 0x84.toByte(), 0x80.toByte())) // 2,000,000
            write("tEXt".toByteArray(Charsets.US_ASCII))
            write("parameters\u0000abc".toByteArray(Charsets.US_ASCII))
        }.toByteArray()
        val truncated2MbResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(truncated2MbPng))
        assertNull(truncated2MbResult.pngToolAiKind)

        // Malformed WebP with oversized chunk length and truncated RIFF body
        val malformedWebp = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray(Charsets.US_ASCII))
            writeIntLE(0x7FFF_FFFF)
            write("WEBP".toByteArray(Charsets.US_ASCII))
            write("C2PA".toByteArray(Charsets.US_ASCII))
            writeIntLE(0x7FFF_FFFF)
            write(byteArrayOf(1, 2, 3))
        }.toByteArray()
        val webpResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(malformedWebp))
        assertFalse(webpResult.hasContentCredentials)
    }

    @Test
    fun `picasa is filtered when Gemini AI info is present while ordinary non-AI photos keep software`() {
        val geminiXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:iptcExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:xmp="http://ns.adobe.com/xap/1.0/"
                  xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/"
                  iptcExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
                  xmp:CreatorTool="Picasa"
                  photoshop:Credit="Made with Google AI" />
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val geminiXmpParsed = LocalProvenanceResolver.parseXmpProvenance(geminiXmp)
        assertEquals(AiMediaKind.GENERATED, geminiXmpParsed.aiKind)
        assertEquals("Google", geminiXmpParsed.generatorName)

        val geminiProvenance = MediaProvenance(
            aiKind = AiMediaKind.GENERATED,
            hasContentCredentials = true,
            generatorName = "Google",
        )
        assertNull(LocalExifResolver.sanitizeSoftwareForProvenance("Picasa", geminiProvenance))
        assertNull(LocalExifResolver.sanitizeSoftwareForProvenance("picasa", geminiProvenance))

        // Dirty EXIF software (Picasa / Android build fingerprint) is filtered while real editors stay intact
        assertNull(LocalExifResolver.sanitizeSoftwareForProvenance("Picasa", null))
        assertNull(
            LocalExifResolver.sanitizeSoftwareForProvenance(
                "Android CP2A.260605.016.A1",
                null,
            ),
        )
        assertEquals(
            "Lightroom 9.0",
            LocalExifResolver.sanitizeSoftwareForProvenance(
                "Lightroom 9.0",
                MediaProvenance(sourceAppName = "Lightroom"),
            ),
        )
        assertEquals(
            "Snapseed",
            LocalExifResolver.sanitizeSoftwareForProvenance("Snapseed", null),
        )

        val ordinaryJpeg = buildJpeg(segments = emptyList(), sosPayload = byteArrayOf(0x01, 0x02))
        val ordinaryContainer = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(ordinaryJpeg))
        val ordinaryProvenance = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(),
            container = ordinaryContainer,
        )
        assertNull(ordinaryProvenance)

        val ordinaryPng = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "tEXt" to "Software\u0000GIMP 2.10".toByteArray(Charsets.UTF_8),
                "IDAT" to byteArrayOf(1, 2),
                "IEND" to ByteArray(0),
            ),
        )
        val ordinaryPngResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(ordinaryPng))
        assertNull(ordinaryPngResult.pngToolAiKind)
        assertNull(ordinaryPngResult.pngToolGenerator)

        // Generic JPEG XT JUMBF APP11 box without C2PA marker must not claim Content Credentials
        val genericJumbfJpeg = buildJpeg(
            segments = listOf(0xEB to "JP\u0000\u0001\u0000\u0000\u0000\u0001jumbhdr_gainmap".toByteArray(Charsets.UTF_8)),
        )
        val genericJumbfResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(genericJumbfJpeg))
        assertFalse(genericJumbfResult.hasContentCredentials)
    }

    @Test
    fun `source package filter ignores self and system screenshot or framework packages`() {
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "io.github.wg2038.qinggallery.debug",
                ownPackageName = "io.github.wg2038.qinggallery.debug",
            ),
        )
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.android.providers.media.module",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.android.systemui",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.sec.android.app.smartcapture",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.miui.screenshot",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.coloros.screenshot",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
        assertTrue(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.oplus.screenshot",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
        assertFalse(
            LocalProvenanceResolver.isIgnoredSourcePackage(
                packageName = "com.openai.chatgpt",
                ownPackageName = "io.github.wg2038.qinggallery",
            ),
        )
    }

    @Test
    fun `dimension subtitle appends software after aspect ratio for photos only`() {
        val base = ExifMetadata(
            mediaId = 1L,
            displayName = "sample.jpg",
            mimeType = "image/jpeg",
            dateTimeFormatted = "2026-12-15",
            resolutionText = "3024 × 4032",
            aspectRatioText = "3:4",
            megapixelsText = "12.2 MP",
            fileSizeFormatted = "2.4 MB",
            cameraName = "Google Pixel 8",
            apertureFormatted = "f/1.7",
            shutterSpeedFormatted = "1/120 s",
            isoFormatted = "ISO 100",
            focalLengthFormatted = "24 mm",
            latitude = null,
            longitude = null,
            coordinatesFormatted = null,
            resolvedLocation = null,
            storagePathText = "DCIM/Camera/sample.jpg",
            isUltraHdr = true,
            ultraHdrGainFormatted = "+2.3 EV",
            software = "HDR+ 1.0.773153310zd",
            provenance = MediaProvenance(sourceAppName = "ChatGPT"),
        )

        assertEquals(
            "Display P3 · 3:4 · HDR+ 1.0.773153310zd",
            formatDimensionSubtitle(
                base.copy(
                    colorSpaceLabel = "Display P3",
                    aspectRatioText = "3:4",
                ),
            ),
        )
        assertEquals(
            "sRGB · 3:4",
            formatDimensionSubtitle(
                base.copy(
                    colorSpaceLabel = "sRGB",
                    aspectRatioText = "3:4",
                    software = null,
                ),
            ),
        )
        assertEquals(
            "sRGB",
            formatDimensionSubtitle(
                base.copy(
                    colorSpaceLabel = "sRGB",
                    aspectRatioText = null,
                    software = null,
                ),
            ),
        )
        assertEquals(
            "BT.709 · 9:16",
            formatDimensionSubtitle(
                base.copy(
                    isVideo = true,
                    colorSpaceLabel = "BT.709",
                    aspectRatioText = "9:16",
                    software = "Lavf",
                ),
            ),
        )
        assertEquals(
            "BT.2020",
            formatDimensionSubtitle(
                base.copy(
                    isVideo = true,
                    colorSpaceLabel = "BT.2020",
                    aspectRatioText = null,
                    software = "Lavf",
                ),
            ),
        )
        assertEquals(
            "9:16",
            formatDimensionSubtitle(
                base.copy(
                    isVideo = true,
                    colorSpaceLabel = null,
                    aspectRatioText = "9:16",
                ),
            ),
        )
    }

    @Test
    fun `storage directory formatter extracts folder without repeating filename`() {
        assertEquals("Pictures", formatStorageDirectory("Pictures/file_000000005ef8.jpg"))
        assertEquals("DCIM/Screenshots", formatStorageDirectory("DCIM/Screenshots/Screenshot_2026.png"))
        assertEquals("Download", formatStorageDirectory("Download/video.mp4"))
        assertNull(formatStorageDirectory("file_only.jpg"))
    }

    @Test
    fun `generator name normalization strips sdk suffixes and maps known brands`() {
        assertEquals(
            "Google",
            LocalProvenanceResolver.normalizeGeneratorName("Google C2PA Core Generator Library"),
        )
        assertEquals(
            "Google",
            LocalProvenanceResolver.normalizeGeneratorName("Google LLC"),
        )
        assertEquals(
            "ChatGPT",
            LocalProvenanceResolver.normalizeGeneratorName("ChatGPT/1.0"),
        )
        assertEquals(
            "OpenAI",
            LocalProvenanceResolver.normalizeGeneratorName("OpenAI DALL-E 3"),
        )
        assertEquals(
            "Adobe Photoshop",
            LocalProvenanceResolver.normalizeGeneratorName("Adobe_Photoshop/25.0"),
        )
        assertEquals(
            "Adobe",
            LocalProvenanceResolver.normalizeGeneratorName("Adobe C2PA Core Generator Library"),
        )
        assertEquals(
            "Midjourney",
            LocalProvenanceResolver.normalizeGeneratorName("Midjourney v6.1"),
        )
        assertEquals(
            "AcmeStudio",
            LocalProvenanceResolver.normalizeGeneratorName("AcmeStudio C2PA Core Generator Library/1.4.2"),
        )
        assertNull(LocalProvenanceResolver.normalizeGeneratorName("C2PA Core Generator Library"))
        assertNull(LocalProvenanceResolver.normalizeGeneratorName("c2pa-rs/0.31.0"))
        assertNull(LocalProvenanceResolver.normalizeGeneratorName("Picasa"))
    }

    @Test
    fun `ai provenance subtitle stays concise without Info from prefix`() {
        assertEquals(
            "Google · Content Credentials",
            formatAiProvenanceSubtitle(
                MediaProvenance(
                    aiKind = AiMediaKind.GENERATED,
                    hasContentCredentials = true,
                    generatorName = "Google",
                ),
            ),
        )
        assertEquals(
            "ComfyUI",
            formatAiProvenanceSubtitle(
                MediaProvenance(
                    aiKind = AiMediaKind.GENERATED,
                    hasContentCredentials = false,
                    generatorName = "ComfyUI",
                ),
            ),
        )
        assertEquals(
            "Content Credentials",
            formatAiProvenanceSubtitle(
                MediaProvenance(
                    aiKind = AiMediaKind.GENERATED,
                    hasContentCredentials = true,
                    generatorName = null,
                ),
            ),
        )
        assertNull(
            formatAiProvenanceSubtitle(
                MediaProvenance(
                    aiKind = null,
                    hasContentCredentials = true,
                    generatorName = null,
                ),
            ),
        )
    }

    private fun buildJpeg(
        segments: List<Pair<Int, ByteArray>>,
        sosPayload: ByteArray = byteArrayOf(0x00, 0x01),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF)
        out.write(0xD8)
        for ((marker, payload) in segments) {
            val length = payload.size + 2
            out.write(0xFF)
            out.write(marker)
            out.write((length ushr 8) and 0xFF)
            out.write(length and 0xFF)
            out.write(payload)
        }
        // SOS (0xFFDA) + EOI (0xFFD9)
        val sosLen = sosPayload.size + 2
        out.write(0xFF)
        out.write(0xDA)
        out.write((sosLen ushr 8) and 0xFF)
        out.write(sosLen and 0xFF)
        out.write(sosPayload)
        out.write(0xFF)
        out.write(0xD9)
        return out.toByteArray()
    }

    private fun buildPng(chunks: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        for ((type, data) in chunks) {
            out.writeIntBE(data.size)
            out.write(type.toByteArray(Charsets.US_ASCII))
            out.write(data)
            out.writeIntBE(0) // dummy CRC (scanner skips CRC cleanly)
        }
        return out.toByteArray()
    }

    private fun buildPngItxtChunk(
        keyword: String,
        text: String,
        compressed: Boolean,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(keyword.toByteArray(Charsets.ISO_8859_1))
        out.write(0)
        out.write(if (compressed) 1 else 0)
        out.write(0) // compression method
        out.write(0) // language tag terminator
        out.write(0) // translated keyword terminator
        val textBytes = text.toByteArray(Charsets.UTF_8)
        if (compressed) {
            val deflater = Deflater()
            deflater.setInput(textBytes)
            deflater.finish()
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                out.write(buf, 0, count)
            }
            deflater.end()
        } else {
            out.write(textBytes)
        }
        return out.toByteArray()
    }

    private fun buildWebp(chunks: List<Pair<String, ByteArray>>): ByteArray {
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray(Charsets.US_ASCII))
        for ((fourCC, payload) in chunks) {
            body.write(fourCC.toByteArray(Charsets.US_ASCII))
            body.writeIntLE(payload.size)
            body.write(payload)
            if ((payload.size and 1) != 0) {
                body.write(0)
            }
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.writeIntLE(bodyBytes.size)
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeIntBE(value: Int) {
        write((value ushr 24) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeIntLE(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 24) and 0xFF)
    }
}
