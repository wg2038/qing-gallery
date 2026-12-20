package io.github.wg2038.qinggallery.data.exif

import io.github.wg2038.qinggallery.domain.model.AiMediaKind
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaProvenance
import io.github.wg2038.qinggallery.domain.model.ProvenanceSignal
import io.github.wg2038.qinggallery.domain.model.ProvenanceTrust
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

        assertNull(LocalExifResolver.sanitizeSoftwareForProvenance("Picasa"))
        assertNull(LocalExifResolver.sanitizeSoftwareForProvenance("picasa"))

        // Dirty EXIF software (Picasa / Android build fingerprint) is filtered while real editors stay intact
        assertNull(LocalExifResolver.sanitizeSoftwareForProvenance("Android CP2A.260605.016.A1"))
        assertEquals(
            "Lightroom 9.0",
            LocalExifResolver.sanitizeSoftwareForProvenance("Lightroom 9.0"),
        )
        assertEquals(
            "Snapseed",
            LocalExifResolver.sanitizeSoftwareForProvenance("Snapseed"),
        )
        assertEquals(
            "iOS 15.3.1",
            LocalExifResolver.formatSoftwareForDisplay("15.3.1", make = "Apple", model = "iPhone 15 Pro"),
        )
        assertEquals(
            "iOS 27.1.1",
            LocalExifResolver.formatSoftwareForDisplay("27.1.1"),
        )
        assertEquals(
            "iOS 18.4.1",
            LocalExifResolver.formatSoftwareForDisplay("iOS 18.4.1", make = "Apple"),
        )
        assertEquals(
            "iPadOS 18.4.1",
            LocalExifResolver.formatSoftwareForDisplay("18.4.1", make = "Apple", model = "iPad Pro"),
        )
        assertEquals(
            "iPadOS 18.4.1",
            LocalExifResolver.formatSoftwareForDisplay("iPadOS 18.4.1", make = "Apple", model = "iPad Pro"),
        )
        assertEquals(
            "Pixel Camera",
            LocalExifResolver.formatSoftwareForDisplay("HDR+ 1.0.773153310zd", make = "Google", model = "Pixel 9"),
        )
        assertEquals(
            "Pixel Camera",
            LocalExifResolver.formatSoftwareForDisplay("hdr+ 1.0.520637250zy"),
        )
        assertEquals(
            "Lightroom 9.0",
            LocalExifResolver.formatSoftwareForDisplay("Lightroom 9.0", make = "Apple"),
        )
        assertEquals(
            "Snapseed",
            LocalExifResolver.formatSoftwareForDisplay("Snapseed", make = "Apple"),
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

    @Test
    fun `generator catalog resolves modern brands with longest match and word boundaries`() {
        fun display(value: String?) = AiGeneratorCatalog.find(value)?.displayName

        assertEquals("ChatGPT", display("ChatGPT"))
        assertEquals("OpenAI", display("OpenAI DALL·E 3"))
        assertEquals("Sora", display("Sora"))
        assertEquals("Google", display("Google LLC"))
        assertEquals("Gemini", display("Google Gemini 2.5"))
        assertEquals("Gemini", display("Nano Banana"))
        assertEquals("Imagen", display("Google Imagen 3"))
        assertEquals("Veo", display("Veo 3"))
        assertEquals("Midjourney", display("Midjourney v7"))
        assertEquals("Stable Diffusion WebUI", display("AUTOMATIC1111 webui"))
        assertEquals("Stable Diffusion", display("Stable Diffusion XL"))
        assertEquals("ComfyUI", display("ComfyUI"))
        assertEquals("FLUX", display("FLUX.1-dev"))
        assertEquals("Runway", display("Runway Gen-3"))
        assertEquals("Kling", display("可灵 1.6"))
        assertEquals("Hailuo", display("海螺 02"))
        assertEquals("豆包", display("豆包"))
        assertEquals("即梦", display("Dreamina"))
        assertEquals("Adobe Firefly", display("Adobe Firefly"))
        assertEquals("Adobe Photoshop", display("Adobe Photoshop 27.0"))
        assertEquals("Adobe Lightroom", display("Adobe Lightroom 14"))
        assertEquals("Adobe", display("Adobe C2PA Core Generator Library"))
        assertEquals("Microsoft Designer", display("Microsoft Designer"))
        assertEquals("Copilot", display("Copilot"))
        assertEquals("Meta AI", display("Meta AI"))
        assertEquals("Grok", display("Grok Imagine"))
        assertEquals("Apple Intelligence", display("Image Playground"))
        assertEquals("Galaxy AI", display("Galaxy AI"))
        assertEquals("GIMP", display("GIMP 2.10"))

        // Word boundaries keep ordinary words out of the catalog.
        assertNull(display("Googleplex"))
        assertNull(display("Metaverse"))
        assertNull(display("Pikachu"))
        assertNull(display("Canonical Ltd"))
        assertNull(display("Canvas export"))
        assertNull(display("LumaFusion"))
        assertNull(display("Fluxcapacitor"))

        // Editors and ordinary software must never prove generation on a bare name.
        assertNull(AiGeneratorCatalog.findGenerativeTool("Adobe Photoshop 27.0"))
        assertNull(AiGeneratorCatalog.findGenerativeTool("GIMP 2.10"))
        assertEquals(
            "Adobe Firefly",
            AiGeneratorCatalog.findGenerativeTool("Adobe Firefly")?.displayName,
        )
    }

    @Test
    fun `jpeg com segment surfaces generator notes but not plain editors`() {
        val fireflyJpeg = buildJpeg(
            segments = listOf(
                0xFE to "Generated with Adobe Firefly".toByteArray(Charsets.UTF_8),
            ),
        )
        val firefly = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(fireflyJpeg))
        assertEquals(AiMediaKind.GENERATED, firefly.pngToolAiKind)
        assertEquals("Adobe Firefly", firefly.pngToolGenerator)

        val editorJpeg = buildJpeg(
            segments = listOf(
                0xFE to "Edited in Adobe Photoshop".toByteArray(Charsets.UTF_8),
            ),
        )
        val editor = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(editorJpeg))
        assertNull(editor.pngToolAiKind)
        assertNull(editor.pngToolGenerator)
    }

    @Test
    fun `xmp history software agent is used when creator tool is missing`() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:Iptc4xmpExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:xmpMM="http://ns.adobe.com/xap/1.0/mm/"
                  xmlns:stEvt="http://ns.adobe.com/xap/1.0/sType/ResourceEvent#"
                  Iptc4xmpExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia">
                  <xmpMM:History>
                    <rdf:Seq>
                      <rdf:li stEvt:action="saved" stEvt:softwareAgent="Adobe Photoshop 26.0 (Windows)" />
                    </rdf:Seq>
                  </xmpMM:History>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val parsed = LocalProvenanceResolver.parseXmpProvenance(xmp)
        assertEquals(AiMediaKind.EDITED, parsed.aiKind)
        assertEquals("Adobe Photoshop", parsed.generatorName)
    }

    @Test
    fun `mp4 uuid c2pa manifest yields generator and kind`() {
        val c2paPayload = ByteArray(16) { 0x11 } +
            "jumbc2pa".toByteArray(Charsets.US_ASCII) +
            "claim_generator=\"Sora\"".toByteArray(Charsets.US_ASCII) +
            "http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
                .toByteArray(Charsets.US_ASCII)
        val mp4 = buildIsoFile(
            buildIsoBmffBox("ftyp", "isom\u0000\u0000\u0002\u0000isomiso2".toByteArray(Charsets.ISO_8859_1)),
            buildIsoBmffBox("mdat", ByteArray(4096) { 0x55 }),
            buildIsoBmffBox("uuid", c2paPayload),
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(mp4))
        assertTrue(container.hasContentCredentials)
        assertEquals(AiMediaKind.GENERATED, container.c2paAiKind)
        assertEquals("Sora", container.c2paGenerator)

        val merged = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(),
            container = container,
        )
        assertNotNull(merged)
        assertEquals("Sora", merged!!.generatorName)
        assertEquals(ProvenanceSignal.CONTENT_CREDENTIALS, merged.signal)
    }

    @Test
    fun `heic meta box xmp is detected`() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:iptcExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:xmp="http://ns.adobe.com/xap/1.0/"
                  iptcExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
                  xmp:CreatorTool="Gemini" />
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val heic = buildIsoFile(
            buildIsoBmffBox("ftyp", "heic\u0000\u0000\u0000\u0000heicmif1".toByteArray(Charsets.ISO_8859_1)),
            buildIsoBmffBox("meta", xmp.toByteArray(Charsets.UTF_8)),
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(heic))
        assertEquals(AiMediaKind.GENERATED, container.xmpAiKind)
        assertEquals("Gemini", container.xmpGenerator)
        assertFalse(container.hasContentCredentials)
    }

    @Test
    fun `mp4 movie software atom names the generating tool`() {
        val dataBox = buildIsoBmffBox(
            "data",
            ByteArray(8) + "Sora".toByteArray(Charsets.UTF_8),
        )
        val moov = buildIsoBmffBox(
            "moov",
            buildIsoBmffBox("udta", buildIsoBmffBox("©swr", dataBox)),
        )
        val mp4 = buildIsoFile(
            buildIsoBmffBox("ftyp", "isom\u0000\u0000\u0002\u0000isomiso2".toByteArray(Charsets.ISO_8859_1)),
            moov,
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(mp4))
        assertEquals("Sora", container.pngToolGenerator)
        assertEquals(AiMediaKind.GENERATED, container.pngToolAiKind)
    }

    @Test
    fun `malformed isobmff boxes do not throw`() {
        val hugeBox = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
            write("ftyp".toByteArray(Charsets.US_ASCII))
            write(byteArrayOf(1, 2, 3))
        }.toByteArray()
        val hugeResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(hugeBox))
        assertFalse(hugeResult.hasContentCredentials)

        val truncatedUuid = ByteArrayOutputStream().apply {
            write(buildIsoBmffBox("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray(Charsets.ISO_8859_1)))
            write(byteArrayOf(0x00, 0x00, 0x40, 0x00))
            write("uuid".toByteArray(Charsets.US_ASCII))
            write(ByteArray(16))
        }.toByteArray()
        val truncatedResult = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(truncatedUuid))
        assertFalse(truncatedResult.hasContentCredentials)
        assertNull(truncatedResult.pngToolGenerator)
    }

    @Test
    fun `merge provenance reports the winning signal channel`() {
        val xmpMerged = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(
                aiKind = AiMediaKind.GENERATED,
                generatorName = "Gemini",
            ),
            container = LocalProvenanceResolver.ContainerProvenance(),
        )
        assertEquals(ProvenanceSignal.XMP, xmpMerged!!.signal)

        val parametersMerged = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(),
            container = LocalProvenanceResolver.ContainerProvenance(
                pngToolAiKind = AiMediaKind.GENERATED,
                pngToolGenerator = "ComfyUI",
            ),
        )
        assertEquals(ProvenanceSignal.GENERATION_PARAMETERS, parametersMerged!!.signal)

        assertEquals(
            "ComfyUI · Generation parameters",
            formatAiProvenanceSubtitle(
                MediaProvenance(
                    aiKind = AiMediaKind.GENERATED,
                    generatorName = "ComfyUI",
                    signal = ProvenanceSignal.GENERATION_PARAMETERS,
                ),
            ),
        )
        assertEquals(
            "Gemini · XMP metadata",
            formatAiProvenanceSubtitle(
                MediaProvenance(
                    aiKind = AiMediaKind.GENERATED,
                    generatorName = "Gemini",
                    signal = ProvenanceSignal.XMP,
                ),
            ),
        )
    }

    @Test
    fun `real openai manifest verifies against the bundled trust anchors`() {
        C2paTrustStore.loadFrom(anchorStream())
        val anchors = C2paTrustStore.anchors()
        assertTrue("expected bundled C2PA anchors", anchors.size > 20)

        // Without an asset stream, hard binding is NOT_APPLICABLE so trust stays SIGNED (never TRUSTED).
        val result = C2paVerifier.verify(manifestBytes(), anchors, nowMillis = FIXTURE_NOW_MILLIS)
        assertEquals(ProvenanceTrust.SIGNED, result.trust)
        assertEquals("OpenAI OpCo, LLC", result.signerName)
        assertEquals("OpenAI", result.signerBrandName)

        // Verify the fixture's real certificate chain itself passes leaf non-CA, KeyUsage and EKU checks.
        val active = JumbfParser.findManifests(manifestBytes()).last()
        val cose = CborDecoder(active.signature).decode().untagged() as CborValue.ArrayValue
        val header = CborDecoder(cose.items[0].asBytes()!!).decode() as CborValue.MapValue
        val x5chain = (header.value(33L)?.untagged() as CborValue.ArrayValue).items.map {
            java.security.cert.CertificateFactory.getInstance("X.509")
                .generateCertificate(it.asBytes()!!.inputStream()) as java.security.cert.X509Certificate
        }
        assertTrue(C2paVerifier.verifyCertificateChain(x5chain, anchors, FIXTURE_NOW_MILLIS))
    }

    @Test
    fun `valid signature without a trust anchor is signed but untrusted`() {
        val result = C2paVerifier.verify(
            manifestBytes(),
            emptyList(),
            nowMillis = FIXTURE_NOW_MILLIS,
        )
        assertEquals(ProvenanceTrust.SIGNED, result.trust)
        assertEquals("OpenAI OpCo, LLC", result.signerName)
    }

    @Test
    fun `expired signing certificate is not reported as trusted`() {
        C2paTrustStore.loadFrom(anchorStream())
        val expiredNow = FIXTURE_NOW_MILLIS + 730L * 24L * 60L * 60L * 1000L
        val result = C2paVerifier.verify(
            manifestBytes(),
            C2paTrustStore.anchors(),
            nowMillis = expiredNow,
        )
        assertEquals(ProvenanceTrust.SIGNED, result.trust)
    }

    @Test
    fun `tampered claim fails verification and hides the signer`() {
        val tampered = manifestBytes()
        // The claim lives at a fixed offset inside this fixture; flip one payload byte.
        tampered[3400] = (tampered[3400].toInt() xor 0x01).toByte()

        val result = C2paVerifier.verify(
            tampered,
            C2paTrustStore.anchors(),
            nowMillis = FIXTURE_NOW_MILLIS,
        )
        assertEquals(ProvenanceTrust.INVALID, result.trust)
        assertNull(result.signerName)
    }

    @Test
    fun `tampered assertion fails claim assertion hash binding`() {
        C2paTrustStore.loadFrom(anchorStream())
        val tampered = manifestBytes()
        // Flip a byte inside the c2pa.actions.v2 assertion payload: the claim signature is still
        // intact, but the signed hashed URI for that assertion no longer matches.
        tampered[3100] = (tampered[3100].toInt() xor 0x01).toByte()

        val result = C2paVerifier.verify(
            tampered,
            C2paTrustStore.anchors(),
            nowMillis = FIXTURE_NOW_MILLIS,
        )
        assertEquals(ProvenanceTrust.INVALID, result.trust)
        assertNull(result.signerName)
    }

    @Test
    fun `older parent manifests do not invalidate the active manifest`() {
        C2paTrustStore.loadFrom(anchorStream())
        val base = manifestBytes()
        val storeHeader = base.copyOfRange(0, 38)
        val manifestBox = base.copyOfRange(38, base.size)
        val tamperedParent = manifestBox.copyOf()
        // Corrupt a claim byte in the earlier (parent) manifest; the last manifest is active.
        tamperedParent[3400 - 38] = (tamperedParent[3400 - 38].toInt() xor 0x01).toByte()
        val totalSize = 38 + manifestBox.size * 2
        val multiStore = ByteArray(totalSize)
        multiStore[0] = ((totalSize ushr 24) and 0xFF).toByte()
        multiStore[1] = ((totalSize ushr 16) and 0xFF).toByte()
        multiStore[2] = ((totalSize ushr 8) and 0xFF).toByte()
        multiStore[3] = (totalSize and 0xFF).toByte()
        storeHeader.copyInto(multiStore, 4, 4, storeHeader.size)
        tamperedParent.copyInto(multiStore, 38)
        manifestBox.copyInto(multiStore, 38 + manifestBox.size)

        val result = C2paVerifier.verify(
            multiStore,
            C2paTrustStore.anchors(),
            nowMillis = FIXTURE_NOW_MILLIS,
        )
        assertEquals(ProvenanceTrust.SIGNED, result.trust)
        assertEquals("OpenAI OpCo, LLC", result.signerName)
    }

    @Test
    fun `unsupported claim CBOR encoding is not reported as tampering`() {
        // Indefinite-length CBOR map (0xbf ... 0xff): valid C2PA v1 claims can use this encoding
        // that the minimal decoder rejects, and it must not flip trust to INVALID.
        val indefiniteClaim = byteArrayOf(0xbf.toByte(), 0x61, 0x61, 0x01, 0xff.toByte())
        assertEquals(
            C2paVerifier.AssertionHashCheck.UNVERIFIED,
            C2paVerifier.evaluateClaimAssertionHashes(
                C2paVerifier.Manifest(
                    claim = indefiniteClaim,
                    signature = ByteArray(0),
                ),
            ),
        )
    }

    @Test
    fun `store relative own assertion URL detects tampered assertion`() {
        val content = "c2pa assertion payload".toByteArray(Charsets.UTF_8)
        val label = "urn:c2pa:11111111-2222-3333-4444-555555555555"
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(content)
        val url = "self#jumbf=/c2pa/$label/c2pa.assertions/c2pa.hash.data"
        val claim = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("created_assertions") to cborArray(
                    listOf(
                        cborMap(
                            listOf(
                                cborText("url") to cborText(url),
                                cborText("hash") to cborBytes(expected),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val manifest = C2paVerifier.Manifest(
            claim = claim,
            signature = ByteArray(0),
            assertions = listOf(
                C2paVerifier.Assertion("c2pa.hash.data", null, content),
            ),
            label = label,
        )

        assertTrue(C2paVerifier.verifyClaimAssertionHashes(manifest))
        assertFalse(
            C2paVerifier.verifyClaimAssertionHashes(
                manifest.copy(
                    assertions = listOf(
                        C2paVerifier.Assertion(
                            "c2pa.hash.data",
                            null,
                            content + 0x01.toByte(),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `v1 claim assertions array hashes are verified`() {
        val content = "v1 assertion payload".toByteArray(Charsets.UTF_8)
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(content)
        val claim = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("assertions") to cborArray(
                    listOf(
                        cborMap(
                            listOf(
                                cborText("url") to cborText(
                                    "self#jumbf=c2pa.assertions/c2pa.hash.data",
                                ),
                                cborText("hash") to cborBytes(expected),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val manifest = C2paVerifier.Manifest(
            claim = claim,
            signature = ByteArray(0),
            assertions = listOf(
                C2paVerifier.Assertion("c2pa.hash.data", null, content),
            ),
        )

        assertTrue(C2paVerifier.verifyClaimAssertionHashes(manifest))
        assertFalse(
            C2paVerifier.verifyClaimAssertionHashes(
                manifest.copy(
                    assertions = listOf(
                        C2paVerifier.Assertion(
                            "c2pa.hash.data",
                            null,
                            content + 0x01.toByte(),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `absolute assertion URL for another manifest is not treated as own`() {
        val content = "own assertion".toByteArray(Charsets.UTF_8)
        val foreignHash = ByteArray(32) { 0x7F }
        val claim = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("created_assertions") to cborArray(
                    listOf(
                        cborMap(
                            listOf(
                                cborText("url") to cborText(
                                    "self#jumbf=/c2pa/urn:c2pa:other/c2pa.assertions/c2pa.hash.data",
                                ),
                                cborText("hash") to cborBytes(foreignHash),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val manifest = C2paVerifier.Manifest(
            claim = claim,
            signature = ByteArray(0),
            assertions = listOf(
                C2paVerifier.Assertion("c2pa.hash.data", null, content),
            ),
            label = "urn:c2pa:this",
        )

        // Foreign-only references verify zero own assertions, so it must not return VERIFIED or MISMATCH.
        assertEquals(
            C2paVerifier.AssertionHashCheck.UNVERIFIED,
            C2paVerifier.evaluateClaimAssertionHashes(manifest),
        )
        assertFalse(C2paVerifier.verifyClaimAssertionHashes(manifest))

        // Once a valid own assertion hash is also present, the foreign URL is skipped cleanly.
        val ownHash = java.security.MessageDigest.getInstance("SHA-256").digest(content)
        val claimWithOwnAndForeign = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("created_assertions") to cborArray(
                    listOf(
                        cborMap(
                            listOf(
                                cborText("url") to cborText(
                                    "self#jumbf=/c2pa/urn:c2pa:other/c2pa.assertions/c2pa.hash.data",
                                ),
                                cborText("hash") to cborBytes(foreignHash),
                            ),
                        ),
                        cborMap(
                            listOf(
                                cborText("url") to cborText(
                                    "self#jumbf=/c2pa/urn:c2pa:this/c2pa.assertions/c2pa.hash.data",
                                ),
                                cborText("hash") to cborBytes(ownHash),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertTrue(
            C2paVerifier.verifyClaimAssertionHashes(
                manifest.copy(claim = claimWithOwnAndForeign),
            ),
        )
    }

    @Test
    fun `manifest transplanted onto a different asset fails hard binding`() {
        C2paTrustStore.loadFrom(anchorStream())
        val result = C2paVerifier.verify(
            manifest = manifestBytes(),
            anchors = C2paTrustStore.anchors(),
            nowMillis = FIXTURE_NOW_MILLIS,
            assetSource = { ByteArrayInputStream(ByteArray(128) { 0x42 }) },
        )
        assertEquals(ProvenanceTrust.INVALID, result.trust)
        assertNull(result.signerName)
    }

    @Test
    fun `png c2pa manifest surfaces signer trust and generator`() {
        C2paTrustStore.loadFrom(anchorStream())
        val png = buildPng(
            listOf(
                "IHDR" to ByteArray(13),
                "caBX" to manifestBytes(),
                "IDAT" to byteArrayOf(1, 2, 3),
                "IEND" to ByteArray(0),
            ),
        )

        val container = LocalProvenanceResolver.scanContainer(ByteArrayInputStream(png))
        assertTrue(container.hasContentCredentials)
        assertEquals(AiMediaKind.GENERATED, container.c2paAiKind)
        assertEquals("OpenAI OpCo, LLC", container.c2paSigner)
        assertEquals(ProvenanceTrust.SIGNED, container.c2paTrust)
        assertEquals("OpenAI", container.c2paGenerator)

        val merged = LocalProvenanceResolver.mergeProvenance(
            sourceAppName = null,
            externalXmp = LocalProvenanceResolver.XmpProvenance(),
            container = container,
        )
        assertNotNull(merged)
        assertEquals("OpenAI OpCo, LLC", merged!!.signerName)
        assertEquals(ProvenanceTrust.SIGNED, merged.trust)
        assertEquals(
            "OpenAI OpCo, LLC",
            formatAiProvenanceSubtitle(
                merged,
                signerLabel = "OpenAI OpCo, LLC",
                signerBrand = "OpenAI",
            ),
        )
    }

    @Test
    fun `subtitle drops a generator brand that repeats the signer brand`() {
        val provenance = MediaProvenance(
            aiKind = AiMediaKind.GENERATED,
            hasContentCredentials = true,
            generatorName = "OpenAI",
            signerName = "OpenAI OpCo, LLC",
            trust = ProvenanceTrust.TRUSTED,
        )

        assertEquals(
            "OpenAI OpCo, LLC",
            formatAiProvenanceSubtitle(
                provenance,
                signerLabel = "OpenAI OpCo, LLC",
                signerBrand = "OpenAI",
            ),
        )
        assertEquals(
            "Adobe Firefly · Adobe Inc.",
            formatAiProvenanceSubtitle(
                provenance.copy(generatorName = "Adobe Firefly", signerName = "Adobe Inc."),
                signerLabel = "Adobe Inc.",
                signerBrand = "Adobe",
            ),
        )
        assertEquals(
            "signature check failed",
            formatAiProvenanceSubtitle(
                provenance.copy(trust = ProvenanceTrust.INVALID),
                signerLabel = "signature check failed",
                signerBrand = "OpenAI",
            ),
        )
    }

    @Test
    fun `jpeg xt packets are reassembled before signature verification`() {
        C2paTrustStore.loadFrom(anchorStream())
        val manifest = manifestBytes()

        fun packet(instance: Int, sequence: Int, body: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write("JP".toByteArray(Charsets.US_ASCII))
            out.write((instance ushr 8) and 0xFF)
            out.write(instance and 0xFF)
            out.write((sequence ushr 24) and 0xFF)
            out.write((sequence ushr 16) and 0xFF)
            out.write((sequence ushr 8) and 0xFF)
            out.write(sequence and 0xFF)
            out.write(body)
            return out.toByteArray()
        }

        val single = LocalProvenanceResolver.scanContainer(
            ByteArrayInputStream(buildJpeg(listOf(0xEB to packet(1, 1, manifest)))),
        )
        assertTrue(single.hasContentCredentials)
        assertEquals(ProvenanceTrust.SIGNED, single.c2paTrust)
        assertEquals("OpenAI OpCo, LLC", single.c2paSigner)

        val half = manifest.size / 2
        val split = LocalProvenanceResolver.scanContainer(
            ByteArrayInputStream(
                buildJpeg(
                    listOf(
                        0xEB to packet(1, 1, manifest.copyOfRange(0, half)),
                        0xEB to packet(1, 2, manifest.copyOfRange(half, manifest.size)),
                    ),
                ),
            ),
        )
        assertEquals(ProvenanceTrust.SIGNED, split.c2paTrust)
        assertEquals("OpenAI OpCo, LLC", split.c2paSigner)
    }

    @Test
    fun `jpeg xt library suffix is stripped from generator names`() {
        assertEquals(
            "AcmeStudio",
            LocalProvenanceResolver.normalizeGeneratorName("AcmeStudio c2pa-rs/1.2.3"),
        )
    }

    @Test
    fun `long device models are dropped when the subtitle would overflow`() {
        val provenance = MediaProvenance(
            aiKind = AiMediaKind.GENERATED,
            hasContentCredentials = true,
            generatorName = "Galaxy S25 Edge",
            signerName = "Samsung Galaxy",
            trust = ProvenanceTrust.SIGNED,
        )

        // 15 + 3 + 14 columns does not fit, so the model goes and the signer stays.
        assertEquals(
            "Samsung Galaxy",
            formatAiProvenanceSubtitle(
                provenance,
                signerLabel = "Samsung Galaxy",
                signerBrand = "Samsung",
            ),
        )
        // Short pairs keep both halves.
        assertEquals(
            "Pixel Camera · Google LLC",
            formatAiProvenanceSubtitle(
                provenance.copy(generatorName = "Pixel Camera", signerName = "Google LLC"),
                signerLabel = "Google LLC",
                signerBrand = "Google",
            ),
        )
        // Without a signer the generator is all we have, overflowing or not.
        assertEquals(
            "Galaxy S25 Edge",
            formatAiProvenanceSubtitle(
                provenance.copy(hasContentCredentials = false, signerName = null),
            ),
        )
    }

    @Test
    fun `cose ecdsa signatures are converted from raw r s to der`() {
        val keyPair = java.security.KeyPairGenerator.getInstance("EC").apply {
            initialize(256)
        }.generateKeyPair()
        val message = "c2pa claim bytes".toByteArray(Charsets.UTF_8)

        val signer = java.security.Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(message)
        }
        val derSignature = signer.sign()
        // COSE transmits ECDSA as raw r||s; JCA produces DER.
        val rawSignature = derToRawSignature(derSignature, 32)
        assertEquals(64, rawSignature.size)

        val verifier = java.security.Signature.getInstance("SHA256withECDSA").apply {
            initVerify(keyPair.public)
            update(message)
        }
        assertTrue(verifier.verify(C2paVerifier.ecdsaSignatureToDer(rawSignature)))
    }

    private fun derToRawSignature(der: ByteArray, size: Int): ByteArray {
        var index = 0
        fun readLength(): Int {
            var length = der[index++].toInt() and 0xFF
            if (length and 0x80 != 0) {
                val count = length and 0x7F
                length = 0
                repeat(count) { length = (length shl 8) or (der[index++].toInt() and 0xFF) }
            }
            return length
        }
        index++ // SEQUENCE tag
        readLength()
        index++ // INTEGER tag
        val rLength = readLength()
        val r = der.copyOfRange(index, index + rLength)
        index += rLength
        index++ // INTEGER tag
        val sLength = readLength()
        val s = der.copyOfRange(index, index + sLength)

        fun pad(value: ByteArray): ByteArray {
            var bytes = value
            while (bytes.size > size && bytes[0] == 0.toByte()) bytes = bytes.copyOfRange(1, bytes.size)
            if (bytes.size < size) bytes = ByteArray(size - bytes.size) + bytes
            return bytes
        }
        return pad(r) + pad(s)
    }

    @Test
    fun `cose signer name falls back to common name and parses escaped dns`() {
        assertEquals(
            "OpenAI OpCo, LLC",
            C2paVerifier.dnAttribute("CN=OpenAI Media Service,O=OpenAI OpCo\\, LLC,C=US", "O"),
        )
        assertNull(C2paVerifier.dnAttribute("CN=Only Common Name,C=US", "O"))
        assertEquals(
            "Only Common Name",
            C2paVerifier.dnAttribute("CN=Only Common Name,C=US", "CN"),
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

    private companion object {
        /** Fixed validation clock inside the fixture certificates' validity window. */
        const val FIXTURE_NOW_MILLIS = 1_797_292_800_000L
    }

    private fun manifestBytes(): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("c2pa/openai-manifest.bin")!!
            .use { it.readBytes() }

    private fun anchorStream(): java.io.InputStream =
        java.io.File("src/main/assets/c2pa_trust_anchors.txt").inputStream()

    private fun buildIsoBmffBox(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.writeIntBE(payload.size + 8)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun buildIsoFile(vararg boxes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (box in boxes) {
            out.write(box)
        }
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

    private fun cborHeader(major: Int, length: Int): ByteArray = when {
        length < 24 -> byteArrayOf((major or length).toByte())
        length < 0x100 -> byteArrayOf((major or 24).toByte(), length.toByte())
        else -> byteArrayOf(
            (major or 25).toByte(),
            ((length ushr 8) and 0xFF).toByte(),
            (length and 0xFF).toByte(),
        )
    }

    private fun cborText(value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return cborHeader(0x60, bytes.size) + bytes
    }

    private fun cborBytes(value: ByteArray): ByteArray =
        cborHeader(0x40, value.size) + value

    private fun cborArray(items: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(cborHeader(0x80, items.size))
        items.forEach(out::write)
        return out.toByteArray()
    }

    @Test
    fun `duplicate assertion labels are rejected as mismatch`() {
        val content1 = "legitimate hash data".toByteArray(Charsets.UTF_8)
        val content2 = "forged hash data".toByteArray(Charsets.UTF_8)
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(content2)
        val claim = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("created_assertions") to cborArray(
                    listOf(
                        cborMap(
                            listOf(
                                cborText("url") to cborText("self#jumbf=c2pa.assertions/c2pa.hash.data"),
                                cborText("hash") to cborBytes(expected),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val manifest = C2paVerifier.Manifest(
            claim = claim,
            signature = ByteArray(0),
            assertions = listOf(
                C2paVerifier.Assertion("c2pa.hash.data", null, content1),
                C2paVerifier.Assertion("c2pa.hash.data", null, content2),
            ),
        )

        assertEquals(
            C2paVerifier.AssertionHashCheck.MISMATCH,
            C2paVerifier.evaluateClaimAssertionHashes(manifest),
        )
        assertFalse(C2paVerifier.verifyClaimAssertionHashes(manifest))
    }

    @Test
    fun `malformed claim assertion entries fail closed as mismatch`() {
        val content = "payload".toByteArray(Charsets.UTF_8)
        val claimWithBadEntry = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("created_assertions") to cborArray(
                    listOf(cborText("not-a-map")),
                ),
            ),
        )
        val manifest = C2paVerifier.Manifest(
            claim = claimWithBadEntry,
            signature = ByteArray(0),
            assertions = listOf(C2paVerifier.Assertion("c2pa.hash.data", null, content)),
        )
        assertEquals(
            C2paVerifier.AssertionHashCheck.MISMATCH,
            C2paVerifier.evaluateClaimAssertionHashes(manifest),
        )
    }

    @Test
    fun `ecdsa signatureCandidates handles raw r s starting with 0x30`() {
        val raw64 = ByteArray(64) { 0x11 }.also { it[0] = 0x30 }
        val es256 = C2paVerifier.signatureCandidates(-7L, raw64)
        assertEquals(2, es256.size)
        assertTrue(es256[0].contentEquals(C2paVerifier.ecdsaSignatureToDer(raw64)))
        assertTrue(es256[1].contentEquals(raw64))

        val raw96 = ByteArray(96) { 0x22 }.also { it[0] = 0x30 }
        val es384 = C2paVerifier.signatureCandidates(-35L, raw96)
        assertEquals(2, es384.size)
        assertTrue(es384[0].contentEquals(C2paVerifier.ecdsaSignatureToDer(raw96)))

        val raw132 = ByteArray(132) { 0x33 }.also { it[0] = 0x30 }
        val es512 = C2paVerifier.signatureCandidates(-36L, raw132)
        assertEquals(2, es512.size)
        assertTrue(es512[0].contentEquals(C2paVerifier.ecdsaSignatureToDer(raw132)))
    }

    @Test
    fun `exclusion overflow is rejected and hashed asset cap returns null consistently`() {
        val overflowCbor = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("hash") to cborBytes(ByteArray(32)),
                cborText("exclusions") to cborArray(
                    listOf(
                        cborMap(
                            listOf(
                                cborText("start") to cborUnsignedLong(Long.MAX_VALUE - 5L),
                                cborText("length") to cborUnsignedLong(10L),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertNull(C2paVerifier.parseHashDataSpec(overflowCbor))

        val merged = C2paVerifier.mergeExclusions(
            listOf(
                C2paVerifier.Exclusion(start = -1L, length = 10L),
                C2paVerifier.Exclusion(start = 10L, length = 0L),
                C2paVerifier.Exclusion(start = Long.MAX_VALUE - 5L, length = 10L),
                C2paVerifier.Exclusion(start = 5L, length = 10L),
                C2paVerifier.Exclusion(start = 12L, length = 8L),
            ),
        )
        assertEquals(listOf(C2paVerifier.Exclusion(start = 5L, length = 15L)), merged)

        // Exceeding maxHashedBytes inside hashRange (before an exclusion) must return null (UNVERIFIED),
        // not false (INVALID).
        val asset = ByteArray(256) { 0x5A }
        val specBeforeExclusion = C2paVerifier.HashDataSpec(
            digestName = "SHA-256",
            expectedHash = ByteArray(32),
            exclusions = listOf(C2paVerifier.Exclusion(start = 128L, length = 16L)),
        )
        assertNull(
            C2paVerifier.verifyAssetHash(
                spec = specBeforeExclusion,
                assetSource = { ByteArrayInputStream(asset) },
                maxHashedBytes = 64L,
            ),
        )
    }

    @Test
    fun `pkix enforces nameConstraints and pathLen and bundled anchors drop redundant intermediates`() {
        C2paTrustStore.loadFrom(anchorStream())
        val anchors = C2paTrustStore.anchors()
        assertEquals(24, anchors.size)
        val selfSignedCount = anchors.count { it.subjectX500Principal == it.issuerX500Principal }
        assertEquals(22, selfSignedCount)

        val now = 1_750_000_000_000L
        val kpg = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }
        val rootKp = kpg.generateKeyPair()
        val ncMidKp = kpg.generateKeyPair()
        val leafKp = kpg.generateKeyPair()

        val rootCert = buildSelfSignedOrIssuedCert(
            subjectCn = "PKIX Test Root",
            issuerCn = "PKIX Test Root",
            publicKey = rootKp.public,
            signingKey = rootKp.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06,
            ekuOid = null,
            serial = 0x01,
        )
        // Intermediate with excludedSubtrees forbidding CN=Excluded Signer.
        val constrainedMid = buildSelfSignedOrIssuedCert(
            subjectCn = "PKIX Constrained Mid",
            issuerCn = "PKIX Test Root",
            publicKey = ncMidKp.public,
            signingKey = rootKp.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06,
            ekuOid = null,
            excludedDirNameCn = "Excluded Signer",
            serial = 0x02,
        )
        val allowedLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "Allowed Signer",
            issuerCn = "PKIX Constrained Mid",
            publicKey = leafKp.public,
            signingKey = ncMidKp.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.36",
            serial = 0x03,
        )
        val excludedLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "Excluded Signer",
            issuerCn = "PKIX Constrained Mid",
            publicKey = leafKp.public,
            signingKey = ncMidKp.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.36",
            serial = 0x04,
        )
        assertTrue(C2paVerifier.verifyCertificateChain(listOf(allowedLeaf, constrainedMid), listOf(rootCert), now))
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(excludedLeaf, constrainedMid), listOf(rootCert), now))

        // Intermediate with pathLen:0 must reject a chain with another intermediate below it.
        val pathLen0MidKp = kpg.generateKeyPair()
        val subCaKp = kpg.generateKeyPair()
        val pathLen0Mid = buildSelfSignedOrIssuedCert(
            subjectCn = "PathLen0 Mid",
            issuerCn = "PKIX Test Root",
            publicKey = pathLen0MidKp.public,
            signingKey = rootKp.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06,
            ekuOid = null,
            pathLen = 0,
            serial = 0x05,
        )
        val subCa = buildSelfSignedOrIssuedCert(
            subjectCn = "Nested Sub CA",
            issuerCn = "PathLen0 Mid",
            publicKey = subCaKp.public,
            signingKey = pathLen0MidKp.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06,
            ekuOid = null,
            serial = 0x06,
        )
        val nestedLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "Nested Leaf",
            issuerCn = "Nested Sub CA",
            publicKey = leafKp.public,
            signingKey = subCaKp.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.36",
            serial = 0x07,
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(nestedLeaf, subCa, pathLen0Mid), listOf(rootCert), now))

        // NameConstraints attached directly to a trust anchor must also be enforced.
        val ncRoot = buildSelfSignedOrIssuedCert(
            subjectCn = "PKIX Constrained Root",
            issuerCn = "PKIX Constrained Root",
            publicKey = rootKp.public,
            signingKey = rootKp.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06,
            ekuOid = null,
            excludedDirNameCn = "Excluded Signer",
            serial = 0x08,
        )
        val excludedFromRoot = buildSelfSignedOrIssuedCert(
            subjectCn = "Excluded Signer",
            issuerCn = "PKIX Constrained Root",
            publicKey = leafKp.public,
            signingKey = rootKp.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.36",
            serial = 0x09,
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(excludedFromRoot), listOf(ncRoot), now))
    }

    @Test
    fun `original asset stream provider skips hard binding without media location permission`() {
        val withoutPerm = LocalProvenanceResolver.createOriginalAssetStreamProvider(
            hasMediaLocationPermission = false,
            requireOriginalUri = { error("must not be called") },
            openStream = { error("must not be called") },
        )
        assertNull(withoutPerm)

        val failedOriginal = LocalProvenanceResolver.createOriginalAssetStreamProvider(
            hasMediaLocationPermission = true,
            requireOriginalUri = { null },
            openStream = { error("must not be called") },
        )
        assertNotNull(failedOriginal)
        assertNull(failedOriginal!!.invoke())
    }

    @Test
    fun `synthetic c2pa manifest promotes to TRUSTED only with verified data hard binding and valid leaf constraints`() {
        val now = 1_750_000_000_000L
        val caKeyPair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val leafKeyPair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

        val caCert = buildSelfSignedOrIssuedCert(
            subjectCn = "Test C2PA Root CA",
            issuerCn = "Test C2PA Root CA",
            publicKey = caKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06, // keyCertSign (bit 5) + cRLSign
            ekuOid = null,
        )
        val validLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "Test C2PA Signer",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80, // digitalSignature (bit 0)
            ekuOid = "1.3.6.1.5.5.7.3.4", // id-kp-emailProtection
        )
        assertTrue(C2paVerifier.verifyCertificateChain(listOf(validLeaf), listOf(caCert), now))

        // Leaf marked as CA must fail chain verification.
        val caLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "Bad CA Leaf",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.4",
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(caLeaf), listOf(caCert), now))

        // Leaf missing KeyUsage extension must fail chain verification.
        val noKuLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "No KeyUsage Leaf",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = false,
            includeKeyUsage = false,
            keyUsageBits = 0,
            ekuOid = "1.3.6.1.5.5.7.3.4",
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(noKuLeaf), listOf(caCert), now))

        // Leaf with non-C2PA EKU (serverAuth) must fail chain verification.
        val serverAuthLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "TLS Leaf",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.1", // serverAuth
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(serverAuthLeaf), listOf(caCert), now))

        // Leaf with TSA EKU (timeStamping) or absent EKU must fail chain verification (H-03).
        val tsaLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "TSA Leaf",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.8", // id-kp-timeStamping
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(tsaLeaf), listOf(caCert), now))

        val noEkuLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "No EKU Leaf",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = null,
        )
        assertFalse(C2paVerifier.verifyCertificateChain(listOf(noEkuLeaf), listOf(caCert), now))

        // Build a complete signed JUMBF manifest with c2pa.hash.data binding a sample asset.
        val assetBytes = "verified-c2pa-asset-payload".toByteArray(Charsets.UTF_8)
        val assetDigest = java.security.MessageDigest.getInstance("SHA-256").digest(assetBytes)
        val hashDataCbor = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("hash") to cborBytes(assetDigest),
                cborText("exclusions") to cborArray(emptyList()),
            ),
        )
        val dataManifest = buildSignedJumbfStore(
            assertionBoxes = listOf("c2pa.hash.data" to hashDataCbor),
            leafCert = validLeaf,
            leafPrivateKey = leafKeyPair.private,
        )
        // With matching assetSource -> TRUSTED!
        val trustedResult = C2paVerifier.verify(
            manifest = dataManifest,
            anchors = listOf(caCert),
            nowMillis = now,
            assetSource = { ByteArrayInputStream(assetBytes) },
        )
        assertEquals(ProvenanceTrust.TRUSTED, trustedResult.trust)

        // Without assetSource -> SIGNED (NOT_APPLICABLE never promotes to TRUSTED).
        val noSourceResult = C2paVerifier.verify(
            manifest = dataManifest,
            anchors = listOf(caCert),
            nowMillis = now,
            assetSource = null,
        )
        assertEquals(ProvenanceTrust.SIGNED, noSourceResult.trust)

        // BMFF hard binding (c2pa.hash.bmff) -> NOT_APPLICABLE -> SIGNED (never TRUSTED).
        val bmffManifest = buildSignedJumbfStore(
            assertionBoxes = listOf("c2pa.hash.bmff" to hashDataCbor),
            leafCert = validLeaf,
            leafPrivateKey = leafKeyPair.private,
        )
        val bmffResult = C2paVerifier.verify(
            manifest = bmffManifest,
            anchors = listOf(caCert),
            nowMillis = now,
            assetSource = { ByteArrayInputStream(assetBytes) },
        )
        assertEquals(ProvenanceTrust.SIGNED, bmffResult.trust)
    }

    @Test
    fun `forged unsigned TSTInfo cannot bypass expired certificate check`() {
        val validNow = 1_750_000_000_000L // 2025-06-15, inside 2024..2030 validity window
        val expiredNow = 1_925_000_000_000L // 2031-01-01, past 2030-01-01 expiry
        val caKeyPair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val leafKeyPair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

        val caCert = buildSelfSignedOrIssuedCert(
            subjectCn = "Test C2PA Root CA",
            issuerCn = "Test C2PA Root CA",
            publicKey = caKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = true,
            includeKeyUsage = true,
            keyUsageBits = 0x06,
            ekuOid = null,
        )
        val validLeaf = buildSelfSignedOrIssuedCert(
            subjectCn = "Test C2PA Signer",
            issuerCn = "Test C2PA Root CA",
            publicKey = leafKeyPair.public,
            signingKey = caKeyPair.private,
            isCa = false,
            includeKeyUsage = true,
            keyUsageBits = 0x80,
            ekuOid = "1.3.6.1.5.5.7.3.4",
        )
        val assetBytes = "expired-cert-forged-tst-asset".toByteArray(Charsets.UTF_8)
        val assetDigest = java.security.MessageDigest.getInstance("SHA-256").digest(assetBytes)
        val hashDataCbor = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("hash") to cborBytes(assetDigest),
                cborText("exclusions") to cborArray(emptyList()),
            ),
        )

        var capturedRawSig = ByteArray(0)
        var capturedUnprotectedHeader: CborValue.MapValue? = null
        var capturedForgedCmsDer = ByteArray(0)
        val forgedManifest = buildSignedJumbfStore(
            assertionBoxes = listOf("c2pa.hash.data" to hashDataCbor),
            leafCert = validLeaf,
            leafPrivateKey = leafKeyPair.private,
            unprotectedHeaderBuilder = { rawSig ->
                capturedRawSig = rawSig
                capturedForgedCmsDer = buildForgedUnsignedTstCms(
                    coseSignature = rawSig,
                    genTimeUtc = "20250615000000Z",
                )
                val headerBytes = cborMap(
                    listOf(
                        cborText("sigTst") to cborMap(
                            listOf(
                                cborText("tstTokens") to cborArray(
                                    listOf(
                                        cborMap(
                                            listOf(
                                                cborText("val") to cborBytes(capturedForgedCmsDer),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
                capturedUnprotectedHeader = CborDecoder(headerBytes).decode() as CborValue.MapValue
                headerBytes
            },
        )

        // Confirm the forged payload genuinely matches the unverified TSTInfo layout and imprint.
        assertNotNull(C2paVerifier.parseBoundTstInfoTimeMillis(capturedForgedCmsDer, capturedRawSig))
        // The verifier must refuse to treat an unsigned sigTst token as a bound timestamp.
        assertNull(C2paVerifier.extractBoundTimestampMillis(capturedUnprotectedHeader, capturedRawSig))

        // At validNow (cert genuinely unexpired), the signed manifest is TRUSTED.
        val validResult = C2paVerifier.verify(
            manifest = forgedManifest,
            anchors = listOf(caCert),
            nowMillis = validNow,
            assetSource = { ByteArrayInputStream(assetBytes) },
        )
        assertEquals(ProvenanceTrust.TRUSTED, validResult.trust)
        assertFalse(validResult.verifiedAtSigningTime)

        // At expiredNow, forged genTime inside the validity window must NOT promote to TRUSTED.
        val expiredResult = C2paVerifier.verify(
            manifest = forgedManifest,
            anchors = listOf(caCert),
            nowMillis = expiredNow,
            assetSource = { ByteArrayInputStream(assetBytes) },
        )
        assertEquals(ProvenanceTrust.SIGNED, expiredResult.trust)
        assertFalse(expiredResult.verifiedAtSigningTime)

        // Oversized DER length near Int.MAX_VALUE must fail closed without integer overflow.
        val overflowCms = byteArrayOf(
            0x06, 0x0B,
            0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x09, 0x10, 0x01, 0x04,
            0xA0.toByte(), 0x84.toByte(), 0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFE.toByte(),
        )
        assertNull(C2paVerifier.parseBoundTstInfoTimeMillis(overflowCms, capturedRawSig))
    }

    private fun buildForgedUnsignedTstCms(
        coseSignature: ByteArray,
        genTimeUtc: String,
    ): ByteArray {
        fun derLen(len: Int): ByteArray = when {
            len < 0x80 -> byteArrayOf(len.toByte())
            len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
            else -> byteArrayOf(0x82.toByte(), ((len ushr 8) and 0xFF).toByte(), (len and 0xFF).toByte())
        }
        fun tlv(tag: Int, content: ByteArray): ByteArray =
            byteArrayOf(tag.toByte()) + derLen(content.size) + content

        val idCtTstInfoOid = byteArrayOf(
            0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x09, 0x10, 0x01, 0x04,
        )
        val sha256Oid = byteArrayOf(0x60, 0x86.toByte(), 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01)
        val dummyPolicyOid = byteArrayOf(0x2A, 0x03, 0x04)
        val sigDigest = java.security.MessageDigest.getInstance("SHA-256").digest(coseSignature)
        val messageImprint = tlv(
            0x30,
            tlv(0x30, tlv(0x06, sha256Oid)) + tlv(0x04, sigDigest),
        )
        val tstInfo = tlv(
            0x30,
            tlv(0x02, byteArrayOf(0x01)) + // version
                tlv(0x06, dummyPolicyOid) + // policy
                messageImprint +
                tlv(0x02, byteArrayOf(0x01)) + // serialNumber
                tlv(0x18, genTimeUtc.toByteArray(Charsets.US_ASCII)), // genTime
        )
        // Minimal fake EncapsulatedContentInfo without any valid CMS SignedData signature.
        return tlv(
            0x30,
            tlv(0x06, idCtTstInfoOid) +
                tlv(0xA0, tlv(0x04, tstInfo)),
        )
    }

    private fun buildSignedJumbfStore(
        assertionBoxes: List<Pair<String, ByteArray>>,
        leafCert: java.security.cert.X509Certificate,
        leafPrivateKey: java.security.PrivateKey,
        unprotectedHeaderBuilder: (ByteArray) -> ByteArray = { cborMap(emptyList()) },
    ): ByteArray {
        val assertionNodes = assertionBoxes.map { (label, cbor) ->
            val content = buildJumbfDescriptionBox(label) + buildRawBox("cbor", cbor)
            label to content
        }
        val assertionsSuperBox = buildJumbfSuperBox(
            label = "c2pa.assertions",
            childBoxes = assertionNodes.map { (_, content) -> buildRawBox("jumb", content) },
        )
        val hashedUris = assertionNodes.map { (label, content) ->
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(content)
            cborMap(
                listOf(
                    cborText("url") to cborText("self#jumbf=c2pa.assertions/$label"),
                    cborText("hash") to cborBytes(digest),
                ),
            )
        }
        val claimCbor = cborMap(
            listOf(
                cborText("alg") to cborText("sha256"),
                cborText("created_assertions") to cborArray(hashedUris),
            ),
        )
        val protectedHeaders = cborMap(
            listOf(
                cborInt(1) to cborNegInt(-7),
                cborInt(33) to cborArray(listOf(cborBytes(leafCert.encoded))),
            ),
        )
        val sigStructure = CborEncoder.signatureStructure(protectedHeaders, claimCbor)
        val derSig = java.security.Signature.getInstance("SHA256withECDSA").run {
            initSign(leafPrivateKey)
            update(sigStructure)
            sign()
        }
        val rawSig = derToRawSignature(derSig, 32)
        val coseSign1 = cborArray(
            listOf(
                cborBytes(protectedHeaders),
                unprotectedHeaderBuilder(rawSig),
                byteArrayOf(0xF6.toByte()), // null detached payload
                cborBytes(rawSig),
            ),
        )
        val claimBox = buildJumbfSuperBox("c2pa.claim.v2", listOf(buildRawBox("cbor", claimCbor)))
        val sigBox = buildJumbfSuperBox("c2pa.signature", listOf(buildRawBox("cbor", coseSign1)))
        val manifestBox = buildJumbfSuperBox("urn:c2pa:test-manifest", listOf(assertionsSuperBox, claimBox, sigBox))
        return buildJumbfSuperBox("c2pa", listOf(manifestBox))
    }

    private fun buildRawBox(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.writeIntBE(payload.size + 8)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun buildJumbfDescriptionBox(label: String): ByteArray {
        val payload = ByteArrayOutputStream().apply {
            write(ByteArray(16)) // type UUID
            write(0x02) // label present bit
            write(label.toByteArray(Charsets.UTF_8))
            write(0x00) // NUL terminator
        }.toByteArray()
        return buildRawBox("jumd", payload)
    }

    private fun buildJumbfSuperBox(label: String, childBoxes: List<ByteArray>): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write(buildJumbfDescriptionBox(label))
            childBoxes.forEach(::write)
        }.toByteArray()
        return buildRawBox("jumb", body)
    }

    private fun buildSelfSignedOrIssuedCert(
        subjectCn: String,
        issuerCn: String,
        publicKey: java.security.PublicKey,
        signingKey: java.security.PrivateKey,
        isCa: Boolean,
        includeKeyUsage: Boolean,
        keyUsageBits: Int,
        ekuOid: String?,
        pathLen: Int? = null,
        excludedDirNameCn: String? = null,
        serial: Byte = 0x01,
    ): java.security.cert.X509Certificate {
        fun derLen(len: Int): ByteArray = when {
            len < 0x80 -> byteArrayOf(len.toByte())
            len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
            else -> byteArrayOf(0x82.toByte(), ((len ushr 8) and 0xFF).toByte(), (len and 0xFF).toByte())
        }
        fun tlv(tag: Int, content: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + derLen(content.size) + content
        fun oid(dotted: String): ByteArray {
            val parts = dotted.split(".").map { it.toInt() }
            val out = ByteArrayOutputStream()
            out.write(parts[0] * 40 + parts[1])
            for (i in 2 until parts.size) {
                var v = parts[i]
                val buf = mutableListOf<Int>()
                buf.add(v and 0x7F)
                v = v ushr 7
                while (v > 0) {
                    buf.add((v and 0x7F) or 0x80)
                    v = v ushr 7
                }
                buf.reversed().forEach(out::write)
            }
            return tlv(0x06, out.toByteArray())
        }
        fun name(cn: String): ByteArray {
            val atv = tlv(0x30, oid("2.5.4.3") + tlv(0x0C, cn.toByteArray(Charsets.UTF_8)))
            return tlv(0x30, tlv(0x31, atv))
        }
        fun ext(oidStr: String, critical: Boolean, value: ByteArray): ByteArray {
            val body = ByteArrayOutputStream()
            body.write(oid(oidStr))
            if (critical) body.write(tlv(0x01, byteArrayOf(0xFF.toByte())))
            body.write(tlv(0x04, value))
            return tlv(0x30, body.toByteArray())
        }
        val sigAlgId = tlv(0x30, oid("1.2.840.10045.4.3.2")) // ecdsa-with-SHA256
        val extensions = mutableListOf<ByteArray>()
        if (isCa) {
            val bcContent = if (pathLen != null) {
                tlv(0x01, byteArrayOf(0xFF.toByte())) + tlv(0x02, byteArrayOf(pathLen.toByte()))
            } else {
                tlv(0x01, byteArrayOf(0xFF.toByte()))
            }
            extensions += ext("2.5.29.19", true, tlv(0x30, bcContent))
        } else {
            extensions += ext("2.5.29.19", true, tlv(0x30, ByteArray(0)))
        }
        if (excludedDirNameCn != null) {
            val dirName = tlv(0xA4, name(excludedDirNameCn))
            val generalSubtree = tlv(0x30, dirName)
            val excludedSubtrees = tlv(0xA1, generalSubtree)
            extensions += ext("2.5.29.30", true, tlv(0x30, excludedSubtrees))
        }
        if (includeKeyUsage) {
            // BIT STRING: unusedBits=0, single byte of flags
            extensions += ext("2.5.29.15", true, tlv(0x03, byteArrayOf(0x00, keyUsageBits.toByte())))
        }
        if (ekuOid != null) {
            extensions += ext("2.5.29.37", false, tlv(0x30, oid(ekuOid)))
        }
        val validity = tlv(
            0x30,
            tlv(0x17, "240101000000Z".toByteArray(Charsets.US_ASCII)) +
                tlv(0x17, "300101000000Z".toByteArray(Charsets.US_ASCII)),
        )
        val tbsBody = ByteArrayOutputStream().apply {
            write(tlv(0xA0, tlv(0x02, byteArrayOf(0x02)))) // v3
            write(tlv(0x02, byteArrayOf(serial))) // serial
            write(sigAlgId)
            write(name(issuerCn))
            write(validity)
            write(name(subjectCn))
            write(publicKey.encoded)
            write(tlv(0xA3, tlv(0x30, extensions.fold(ByteArray(0)) { a, b -> a + b })))
        }.toByteArray()
        val tbs = tlv(0x30, tbsBody)
        val sig = java.security.Signature.getInstance("SHA256withECDSA").run {
            initSign(signingKey)
            update(tbs)
            sign()
        }
        val certDer = tlv(0x30, tbs + sigAlgId + tlv(0x03, byteArrayOf(0x00) + sig))
        return java.security.cert.CertificateFactory.getInstance("X.509")
            .generateCertificate(certDer.inputStream()) as java.security.cert.X509Certificate
    }

    private fun cborInt(value: Int): ByteArray = cborHeader(0x00, value)

    private fun cborNegInt(value: Int): ByteArray = cborHeader(0x20, -1 - value)

    private fun cborUnsignedLong(value: Long): ByteArray = byteArrayOf(
        0x1B.toByte(),
        ((value ushr 56) and 0xFF).toByte(),
        ((value ushr 48) and 0xFF).toByte(),
        ((value ushr 40) and 0xFF).toByte(),
        ((value ushr 32) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    private fun cborMap(entries: List<Pair<ByteArray, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(cborHeader(0xA0, entries.size))
        entries.forEach { (key, value) ->
            out.write(key)
            out.write(value)
        }
        return out.toByteArray()
    }
}
