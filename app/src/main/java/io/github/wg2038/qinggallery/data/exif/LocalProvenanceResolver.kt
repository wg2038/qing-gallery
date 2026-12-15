package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import io.github.wg2038.qinggallery.domain.model.AiMediaKind
import io.github.wg2038.qinggallery.domain.model.MediaProvenance
import kotlinx.coroutines.CancellationException
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.InflaterInputStream

/**
 * Purely offline, zero-dependency resolver for image provenance:
 * 1. MediaStore `OWNER_PACKAGE_NAME` -> PackageManager application label.
 * 2. XMP / IPTC `DigitalSourceType`, `xmp:CreatorTool`, `photoshop:Credit`, `dc:creator`.
 * 3. Bounded binary container scan for JPEG (APP11 C2PA/JUMBF, APP1 XMP),
 *    PNG (`caBX`, `iTXt`/`tEXt` XMP and SD/ComfyUI/NovelAI/Midjourney chunks),
 *    and WebP (`C2PA` and `XMP ` RIFF chunks).
 */
object LocalProvenanceResolver {

    private const val MAX_METADATA_SCAN_BYTES = 4 * 1024 * 1024
    private const val MAX_INFLATED_ITXT_BYTES = 1024 * 1024
    private const val MAX_CHUNKS_OR_SEGMENTS = 4096
    private const val READ_CHUNK_SIZE = 8192

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private val XMP_APP1_PREFIX = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)

    internal data class XmpProvenance(
        val aiKind: AiMediaKind? = null,
        val generatorName: String? = null,
    )

    internal data class C2paProvenance(
        val hasContentCredentials: Boolean = false,
        val aiKind: AiMediaKind? = null,
        val generatorName: String? = null,
    )

    internal data class ContainerProvenance(
        val hasContentCredentials: Boolean = false,
        val c2paAiKind: AiMediaKind? = null,
        val c2paGenerator: String? = null,
        val xmpAiKind: AiMediaKind? = null,
        val xmpGenerator: String? = null,
        val pngToolAiKind: AiMediaKind? = null,
        val pngToolGenerator: String? = null,
    )

    fun resolve(
        context: Context,
        contentUri: Uri,
        externalXmp: String? = null,
    ): MediaProvenance? {
        val sourceAppName = resolveSourceAppName(context, contentUri)
        val externalXmpProvenance = parseXmpProvenance(externalXmp)
        val containerProvenance = try {
            context.contentResolver.openInputStream(contentUri)?.use { stream ->
                scanContainer(stream, externalXmp = externalXmp)
            } ?: ContainerProvenance()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            ContainerProvenance()
        }

        return mergeProvenance(
            sourceAppName = sourceAppName,
            externalXmp = externalXmpProvenance,
            container = containerProvenance,
        )
    }

    internal fun mergeProvenance(
        sourceAppName: String?,
        externalXmp: XmpProvenance,
        container: ContainerProvenance,
    ): MediaProvenance? {
        val aiKind = container.c2paAiKind
            ?: externalXmp.aiKind
            ?: container.xmpAiKind
            ?: container.pngToolAiKind
        val generatorName = normalizeGeneratorName(
            container.c2paGenerator
                ?: externalXmp.generatorName
                ?: container.xmpGenerator
                ?: container.pngToolGenerator,
        )
        val hasContentCredentials = container.hasContentCredentials

        if (sourceAppName == null &&
            aiKind == null &&
            !hasContentCredentials &&
            generatorName == null
        ) {
            return null
        }

        return MediaProvenance(
            sourceAppName = sourceAppName,
            aiKind = aiKind,
            hasContentCredentials = hasContentCredentials,
            generatorName = generatorName,
        )
    }

    internal fun isIgnoredSourcePackage(packageName: String, ownPackageName: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isEmpty()) return true
        if (pkg.equals(ownPackageName.trim(), ignoreCase = true)) return true
        if (pkg in IGNORED_EXACT_SOURCE_PACKAGES) return true
        return IGNORED_SOURCE_PACKAGE_PREFIXES.any { pkg.startsWith(it) }
    }

    fun resolveSourceAppName(context: Context, contentUri: Uri): String? {
        return try {
            val ownerPackage = context.contentResolver.query(
                contentUri,
                arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                if (index < 0 || cursor.isNull(index)) return@use null
                cursor.getString(index)?.trim()?.takeIf { it.isNotEmpty() }
            } ?: return null

            if (isIgnoredSourcePackage(ownerPackage, context.packageName)) {
                return null
            }

            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(
                ownerPackage,
                PackageManager.ApplicationInfoFlags.of(0),
            )
            pm.getApplicationLabel(appInfo).toString().trim().takeIf { it.isNotEmpty() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseXmpProvenance(xmpXml: String?): XmpProvenance {
        if (xmpXml.isNullOrBlank()) return XmpProvenance()

        var aiKind: AiMediaKind? = null
        for (regex in DIGITAL_SOURCE_TYPE_REGEXES) {
            for (match in regex.findAll(xmpXml)) {
                val rawValue = cleanXmlText(match.groupValues[1]) ?: continue
                val classified = classifyDigitalSourceType(rawValue)
                if (classified != null) {
                    aiKind = classified
                    break
                }
            }
            if (aiKind != null) break
        }

        val generatorName = extractXmpCandidate(xmpXml, XMP_CREATOR_TOOL_NAMES)
            ?: extractXmpCandidate(xmpXml, XMP_CREDIT_NAMES)
            ?: extractXmpCandidate(xmpXml, XMP_DC_CREATOR_NAMES)

        return XmpProvenance(
            aiKind = aiKind,
            generatorName = generatorName,
        )
    }

    internal fun scanContainer(
        stream: InputStream,
        externalXmp: String? = null,
    ): ContainerProvenance {
        return try {
            val buffered = if (stream is BufferedInputStream) {
                stream
            } else {
                BufferedInputStream(stream, READ_CHUNK_SIZE)
            }
            buffered.mark(16)
            val header = ByteArray(12)
            val headerLen = readAtMost(buffered, header)
            buffered.reset()

            when {
                headerLen >= 2 &&
                    header[0] == 0xFF.toByte() &&
                    header[1] == 0xD8.toByte() -> scanJpeg(buffered, externalXmp)
                headerLen >= PNG_SIGNATURE.size &&
                    matchesPrefix(header, PNG_SIGNATURE) -> scanPng(buffered, externalXmp)
                headerLen == 12 &&
                    String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(header, 8, 4, Charsets.US_ASCII) == "WEBP" -> scanWebp(buffered, externalXmp)
                else -> ContainerProvenance()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            ContainerProvenance()
        }
    }

    private fun scanJpeg(
        input: InputStream,
        externalXmp: String?,
    ): ContainerProvenance {
        if (input.read() != 0xFF || input.read() != 0xD8) {
            return ContainerProvenance()
        }

        var metadataBytesRead = 0
        var segments = 0
        var sawC2paApp11 = false
        var c2pa = C2paProvenance()
        var xmp = XmpProvenance()
        val shouldParseEmbeddedXmp = externalXmp.isNullOrBlank()

        while (segments++ < MAX_CHUNKS_OR_SEGMENTS) {
            val marker = readJpegMarker(input)
            if (marker < 0 || marker == 0xDA || marker == 0xD9) {
                break
            }
            if (marker == 0x01 || marker == 0xD8 || marker in 0xD0..0xD7) {
                continue
            }
            val lengthHigh = input.read()
            val lengthLow = input.read()
            if (lengthHigh < 0 || lengthLow < 0) break
            val segmentLength = (lengthHigh shl 8) or lengthLow
            if (segmentLength < 2) break
            val payloadLength = segmentLength - 2
            if (payloadLength == 0) continue

            val isApp11 = marker == 0xEB
            val isApp1XmpCandidate = marker == 0xE1 && shouldParseEmbeddedXmp
            val remainingBudget = MAX_METADATA_SCAN_BYTES - metadataBytesRead

            if ((isApp11 || isApp1XmpCandidate) && payloadLength <= remainingBudget) {
                val payload = readChunkBytesCapped(input, payloadLength) ?: break
                metadataBytesRead += payload.size

                if (isApp11) {
                    if (isC2paApp11Payload(payload) || (sawC2paApp11 && isJpegXtPacket(payload))) {
                        sawC2paApp11 = true
                        c2pa = mergeC2pa(c2pa, parseC2paPayload(payload))
                    }
                } else if (isApp1XmpCandidate &&
                    payload.size > XMP_APP1_PREFIX.size &&
                    matchesPrefix(payload, XMP_APP1_PREFIX)
                ) {
                    val xmpText = decodeUtf8TrimNulls(
                        payload,
                        offset = XMP_APP1_PREFIX.size,
                        length = payload.size - XMP_APP1_PREFIX.size,
                    )
                    xmp = mergeXmp(xmp, parseXmpProvenance(xmpText))
                }
            } else {
                if (!skipExactly(input, payloadLength.toLong())) break
            }
        }

        return ContainerProvenance(
            hasContentCredentials = c2pa.hasContentCredentials,
            c2paAiKind = c2pa.aiKind,
            c2paGenerator = c2pa.generatorName,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
        )
    }

    private fun scanPng(
        input: InputStream,
        externalXmp: String?,
    ): ContainerProvenance {
        val signature = ByteArray(PNG_SIGNATURE.size)
        if (!readFully(input, signature) || !signature.contentEquals(PNG_SIGNATURE)) {
            return ContainerProvenance()
        }

        var metadataBytesRead = 0
        var chunks = 0
        var c2pa = C2paProvenance()
        var xmp = XmpProvenance()
        var pngToolAiKind: AiMediaKind? = null
        var pngToolGenerator: String? = null
        val shouldParseEmbeddedXmp = externalXmp.isNullOrBlank()
        val lengthBytes = ByteArray(4)
        val typeBytes = ByteArray(4)

        while (chunks++ < MAX_CHUNKS_OR_SEGMENTS) {
            if (!readFully(input, lengthBytes) || !readFully(input, typeBytes)) break
            val dataLength = uint32BE(lengthBytes)
            if (dataLength < 0L || dataLength > Int.MAX_VALUE.toLong()) break
            val chunkType = String(typeBytes, Charsets.US_ASCII)

            if (chunkType == "IEND") break

            if (chunkType == "IDAT") {
                if (!skipExactly(input, dataLength + 4L)) break
                continue
            }

            val isMetadataChunk = chunkType == "caBX" || chunkType == "tEXt" || chunkType == "iTXt"
            val remainingBudget = (MAX_METADATA_SCAN_BYTES - metadataBytesRead).toLong()

            if (isMetadataChunk && dataLength <= remainingBudget) {
                val payload = readChunkBytesCapped(input, dataLength.toInt()) ?: break
                metadataBytesRead += payload.size
                if (!skipExactly(input, 4L)) break

                when (chunkType) {
                    "caBX" -> {
                        c2pa = mergeC2pa(c2pa, parseC2paPayload(payload))
                    }
                    "tEXt", "iTXt" -> {
                        val (keyword, text) = if (chunkType == "tEXt") {
                            parsePngTextChunk(payload)
                        } else {
                            parsePngInternationalTextChunk(payload)
                        } ?: continue

                        if (keyword.equals("XML:com.adobe.xmp", ignoreCase = true)) {
                            if (shouldParseEmbeddedXmp) {
                                xmp = mergeXmp(xmp, parseXmpProvenance(text))
                            }
                        } else {
                            val (toolKind, toolGen) = classifyPngTextKeyword(keyword, text)
                            if (pngToolAiKind == null && toolKind != null) {
                                pngToolAiKind = toolKind
                            }
                            if (pngToolGenerator == null && toolGen != null) {
                                pngToolGenerator = toolGen
                            }
                        }
                    }
                }
            } else {
                if (!skipExactly(input, dataLength + 4L)) break
            }
        }

        return ContainerProvenance(
            hasContentCredentials = c2pa.hasContentCredentials,
            c2paAiKind = c2pa.aiKind,
            c2paGenerator = c2pa.generatorName,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
            pngToolAiKind = pngToolAiKind,
            pngToolGenerator = pngToolGenerator,
        )
    }

    private fun scanWebp(
        input: InputStream,
        externalXmp: String?,
    ): ContainerProvenance {
        val header = ByteArray(12)
        if (!readFully(input, header) ||
            String(header, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(header, 8, 4, Charsets.US_ASCII) != "WEBP"
        ) {
            return ContainerProvenance()
        }

        val declaredRiffSize = uint32LE(header, 4)
        if (declaredRiffSize < 4L) return ContainerProvenance()
        val riffEndOffset = 8L + declaredRiffSize

        var bytesRead = 12L
        var metadataBytesRead = 0
        var chunks = 0
        var c2pa = C2paProvenance()
        var xmp = XmpProvenance()
        val shouldParseEmbeddedXmp = externalXmp.isNullOrBlank()
        val chunkHeader = ByteArray(8)

        while (bytesRead < riffEndOffset && chunks++ < MAX_CHUNKS_OR_SEGMENTS) {
            if (riffEndOffset - bytesRead < 8L) break
            if (!readFully(input, chunkHeader)) break
            bytesRead += 8L

            val fourCC = String(chunkHeader, 0, 4, Charsets.US_ASCII)
            val chunkSize = uint32LE(chunkHeader, 4)
            if (chunkSize < 0L) break
            val padding = chunkSize and 1L
            val paddedSize = chunkSize + padding
            if (paddedSize > riffEndOffset - bytesRead) break

            val isC2pa = fourCC.equals("C2PA", ignoreCase = true) ||
                fourCC.equals("JUMB", ignoreCase = true)
            val isXmp = fourCC == "XMP " && shouldParseEmbeddedXmp
            val remainingBudget = (MAX_METADATA_SCAN_BYTES - metadataBytesRead).toLong()

            if ((isC2pa || isXmp) && chunkSize <= remainingBudget) {
                val payload = readChunkBytesCapped(input, chunkSize.toInt()) ?: break
                metadataBytesRead += payload.size
                if (padding > 0L && !skipExactly(input, padding)) break

                if (isC2pa) {
                    c2pa = mergeC2pa(c2pa, parseC2paPayload(payload))
                } else {
                    val xmpText = decodeUtf8TrimNulls(payload, 0, payload.size)
                    xmp = mergeXmp(xmp, parseXmpProvenance(xmpText))
                }
            } else {
                if (!skipExactly(input, paddedSize)) break
            }
            bytesRead += paddedSize
        }

        return ContainerProvenance(
            hasContentCredentials = c2pa.hasContentCredentials,
            c2paAiKind = c2pa.aiKind,
            c2paGenerator = c2pa.generatorName,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
        )
    }

    internal fun parseC2paPayload(payload: ByteArray): C2paProvenance {
        if (payload.isEmpty()) return C2paProvenance(hasContentCredentials = true)
        val text = String(payload, Charsets.UTF_8)
        val aiKind = classifyDigitalSourceType(text)
        val generator = extractC2paClaimGenerator(payload, text)
            ?: detectKnownC2paIssuer(text)

        return C2paProvenance(
            hasContentCredentials = true,
            aiKind = aiKind,
            generatorName = generator,
        )
    }

    internal fun classifyDigitalSourceType(value: String): AiMediaKind? {
        val lower = value.lowercase(Locale.US)
        // Check composite types first because "compositeWithTrainedAlgorithmicMedia"
        // contains "trainedAlgorithmicMedia" as a substring.
        return when {
            lower.contains("compositewithtrainedalgorithmicmedia") ||
                lower.contains("compositesynthetic") -> AiMediaKind.EDITED
            lower.contains("trainedalgorithmicmedia") ||
                lower.contains("algorithmicmedia") -> AiMediaKind.GENERATED
            else -> null
        }
    }

    private fun extractC2paClaimGenerator(payload: ByteArray, text: String): String? {
        val cborClaimGen = extractCborFieldString(payload, "claim_generator")
            ?.let(::cleanGeneratorCandidate)
            ?.takeUnless(::isGenericC2paLibraryName)
        if (cborClaimGen != null) return cborClaimGen

        val claimGenInfoOffset = indexOfBytes(
            payload,
            "claim_generator_info".toByteArray(Charsets.US_ASCII),
            0,
        )
        if (claimGenInfoOffset >= 0) {
            val cborInfoName = extractCborFieldString(payload, "name", startOffset = claimGenInfoOffset)
                ?.let(::cleanGeneratorCandidate)
                ?.takeUnless(::isGenericC2paLibraryName)
            if (cborInfoName != null) return cborInfoName
        }

        for (match in CLAIM_GENERATOR_TEXT_REGEX.findAll(text)) {
            val cleaned = cleanGeneratorCandidate(match.groupValues[1])
            if (cleaned != null && !isGenericC2paLibraryName(cleaned)) {
                return cleaned
            }
        }
        return null
    }

    /**
     * Extracts a CBOR UTF-8 text value immediately following an ASCII field key
     * (such as `claim_generator` or `name`) inside JUMBF/CBOR assertions.
     */
    private fun extractCborFieldString(
        payload: ByteArray,
        fieldKey: String,
        startOffset: Int = 0,
    ): String? {
        val keyBytes = fieldKey.toByteArray(Charsets.US_ASCII)
        var startIndex = startOffset
        while (startIndex <= payload.size - keyBytes.size - 2) {
            val foundAt = indexOfBytes(payload, keyBytes, startIndex)
            if (foundAt < 0) return null
            val valueOffset = foundAt + keyBytes.size
            if (valueOffset < payload.size) {
                val majorAndLen = payload[valueOffset].toInt() and 0xFF
                val strLen: Int
                val strStart: Int
                when (majorAndLen) {
                    in 0x61..0x77 -> {
                        strLen = majorAndLen - 0x60
                        strStart = valueOffset + 1
                    }
                    0x78 -> {
                        if (valueOffset + 1 >= payload.size) return null
                        strLen = payload[valueOffset + 1].toInt() and 0xFF
                        strStart = valueOffset + 2
                    }
                    else -> {
                        strLen = -1
                        strStart = -1
                    }
                }
                if (strLen in 1..256 && strStart + strLen <= payload.size) {
                    return String(payload, strStart, strLen, Charsets.UTF_8)
                }
            }
            startIndex = foundAt + keyBytes.size
        }
        return null
    }

    private fun isGenericC2paLibraryName(value: String): Boolean {
        val lower = value.lowercase(Locale.US)
        return lower.startsWith("c2pa-") ||
            lower.startsWith("cai-") ||
            lower == "c2pa" ||
            lower.startsWith("truepic lens cli")
    }

    private fun detectKnownC2paIssuer(text: String): String? {
        for ((pattern, displayName) in KNOWN_C2PA_ISSUERS) {
            if (text.contains(pattern, ignoreCase = true)) {
                return displayName
            }
        }
        return null
    }

    private fun classifyPngTextKeyword(keyword: String, text: String): Pair<AiMediaKind?, String?> {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return null to null

        return when {
            keyword.equals("parameters", ignoreCase = true) -> {
                val knownGenerator = detectKnownPngAiGenerator(cleanText)
                if (knownGenerator != null || looksLikeSdWebUiParameters(cleanText)) {
                    AiMediaKind.GENERATED to (knownGenerator ?: "Stable Diffusion WebUI")
                } else {
                    null to null
                }
            }
            keyword.equals("prompt", ignoreCase = true) ||
                keyword.equals("workflow", ignoreCase = true) -> {
                if (looksLikeComfyUiPayload(keyword, cleanText)) {
                    AiMediaKind.GENERATED to "ComfyUI"
                } else {
                    null to null
                }
            }
            keyword.equals("Comment", ignoreCase = true) ||
                keyword.equals("Description", ignoreCase = true) ||
                keyword.equals("Software", ignoreCase = true) ||
                keyword.equals("Source", ignoreCase = true) -> {
                val generator = detectKnownPngAiGenerator(cleanText) ?: detectPngAiPattern(cleanText)
                if (generator != null) {
                    AiMediaKind.GENERATED to generator
                } else {
                    null to null
                }
            }
            else -> null to null
        }
    }

    private fun looksLikeSdWebUiParameters(text: String): Boolean {
        if (!text.contains("Steps:", ignoreCase = true)) return false
        return text.contains("Sampler:", ignoreCase = true) ||
            text.contains("CFG scale:", ignoreCase = true) ||
            text.contains("Seed:", ignoreCase = true) ||
            text.contains("Negative prompt:", ignoreCase = true) ||
            text.contains("Model:", ignoreCase = true)
    }

    private fun looksLikeComfyUiPayload(keyword: String, text: String): Boolean {
        if (!text.startsWith("{") || !text.endsWith("}")) return false
        return if (keyword.equals("prompt", ignoreCase = true)) {
            text.contains("\"class_type\"") && text.contains("\"inputs\"")
        } else {
            text.contains("\"nodes\"") &&
                (text.contains("\"links\"") || text.contains("\"last_node_id\"") || text.contains("\"version\""))
        }
    }

    private fun detectKnownPngAiGenerator(text: String): String? {
        for ((pattern, displayName) in KNOWN_PNG_AI_GENERATORS) {
            if (text.contains(pattern, ignoreCase = true)) {
                return displayName
            }
        }
        return null
    }

    private fun detectPngAiPattern(text: String): String? {
        if (text.contains("Job ID:", ignoreCase = true) && text.contains("--")) {
            return "Midjourney"
        }
        if (text.contains("\"steps\"", ignoreCase = true) &&
            text.contains("\"sampler\"", ignoreCase = true) &&
            text.contains("\"uc\"", ignoreCase = true)
        ) {
            return "NovelAI"
        }
        return null
    }

    private fun parsePngTextChunk(payload: ByteArray): Pair<String, String>? {
        val nullIndex = payload.indexOf(0)
        if (nullIndex <= 0) return null
        val keyword = String(payload, 0, nullIndex, Charsets.ISO_8859_1)
        val text = decodeUtf8TrimNulls(payload, nullIndex + 1, payload.size - nullIndex - 1)
        return keyword to text
    }

    private fun parsePngInternationalTextChunk(payload: ByteArray): Pair<String, String>? {
        val keywordEnd = payload.indexOf(0)
        if (keywordEnd <= 0 || keywordEnd + 3 > payload.size) return null
        val keyword = String(payload, 0, keywordEnd, Charsets.ISO_8859_1)
        val compressionFlag = payload[keywordEnd + 1].toInt() and 0xFF
        val langStart = keywordEnd + 3
        val langEnd = indexOfByte(payload, 0, langStart)
        if (langEnd < 0) return null
        val translatedEnd = indexOfByte(payload, 0, langEnd + 1)
        if (translatedEnd < 0) return null
        val textStart = translatedEnd + 1
        if (textStart >= payload.size) return keyword to ""

        val text = if (compressionFlag == 1) {
            inflateBoundedUtf8(payload, textStart, payload.size - textStart) ?: return null
        } else {
            decodeUtf8TrimNulls(payload, textStart, payload.size - textStart)
        }
        return keyword to text
    }

    private fun inflateBoundedUtf8(data: ByteArray, offset: Int, length: Int): String? {
        return try {
            InflaterInputStream(data.inputStream(offset, length)).use { inflater ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (total < MAX_INFLATED_ITXT_BYTES) {
                    val read = inflater.read(buf, 0, minOf(buf.size, MAX_INFLATED_ITXT_BYTES - total))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                out.toString(Charsets.UTF_8.name())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractXmpCandidate(xmpXml: String, tagNames: List<String>): String? {
        val joined = tagNames.joinToString("|") { Regex.escape(it) }
        val attrRegex = Regex("""(?:^|[\s<])(?:$joined)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        attrRegex.find(xmpXml)?.let { match ->
            cleanGeneratorCandidate(cleanXmlText(match.groupValues[1]))?.let { return it }
        }
        val elemRegex = Regex("""<(?:$joined)\b[^>]*>([\s\S]*?)</(?:$joined)>""", RegexOption.IGNORE_CASE)
        elemRegex.find(xmpXml)?.let { match ->
            cleanGeneratorCandidate(cleanXmlText(match.groupValues[1]))?.let { return it }
        }
        return null
    }

    private fun cleanXmlText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val stripped = raw
            .replace(XML_TAG_REGEX, " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        return stripped.takeIf { it.isNotEmpty() }
    }

    private fun cleanGeneratorCandidate(raw: String?): String? = normalizeGeneratorName(raw)

    internal fun normalizeGeneratorName(raw: String?): String? {
        val cleaned = raw
            ?.replace('\u0000', ' ')
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        if (cleaned.equals("Picasa", ignoreCase = true)) return null
        if (cleaned.equals("Android", ignoreCase = true) ||
            cleaned.startsWith("Android ", ignoreCase = true)
        ) {
            return null
        }
        if (isGenericC2paLibraryName(cleaned)) return null

        return when {
            cleaned.contains("Google", ignoreCase = true) -> "Google"
            cleaned.contains("ChatGPT", ignoreCase = true) -> "ChatGPT"
            cleaned.contains("OpenAI", ignoreCase = true) ||
                cleaned.contains("DALL-E", ignoreCase = true) ||
                cleaned.contains("DALL·E", ignoreCase = true) -> "OpenAI"
            cleaned.contains("Photoshop", ignoreCase = true) -> "Adobe Photoshop"
            cleaned.contains("Firefly", ignoreCase = true) -> "Adobe Firefly"
            cleaned.contains("Adobe", ignoreCase = true) -> "Adobe"
            cleaned.contains("Midjourney", ignoreCase = true) -> "Midjourney"
            else -> stripTechnicalGeneratorSuffixes(cleaned)
        }
    }

    private fun stripTechnicalGeneratorSuffixes(value: String): String? {
        val stripped = value
            .replace(GENERATOR_VERSION_SUFFIX_REGEX, "")
            .replace(GENERATOR_SDK_SUFFIX_REGEX, "")
            .replace(GENERATOR_VERSION_SUFFIX_REGEX, "")
            .replace('_', ' ')
            .replace(WHITESPACE_REGEX, " ")
            .trim(' ', '-', '_', '/', ':', ';', ',')
        if (stripped.isEmpty() || isGenericC2paLibraryName(stripped)) return null
        return stripped
    }

    private fun isC2paApp11Payload(payload: ByteArray): Boolean {
        val text = String(payload, Charsets.ISO_8859_1)
        return text.contains("c2pa", ignoreCase = true)
    }

    private fun isJpegXtPacket(payload: ByteArray): Boolean {
        return payload.size >= 2 &&
            payload[0] == 'J'.code.toByte() &&
            payload[1] == 'P'.code.toByte()
    }

    private fun mergeC2pa(first: C2paProvenance, second: C2paProvenance): C2paProvenance {
        return C2paProvenance(
            hasContentCredentials = first.hasContentCredentials || second.hasContentCredentials,
            aiKind = first.aiKind ?: second.aiKind,
            generatorName = first.generatorName ?: second.generatorName,
        )
    }

    private fun mergeXmp(first: XmpProvenance, second: XmpProvenance): XmpProvenance {
        return XmpProvenance(
            aiKind = first.aiKind ?: second.aiKind,
            generatorName = first.generatorName ?: second.generatorName,
        )
    }

    private fun readJpegMarker(input: InputStream): Int {
        while (true) {
            var byte = input.read()
            while (byte >= 0 && byte != 0xFF) byte = input.read()
            if (byte < 0) return -1
            var marker = input.read()
            while (marker == 0xFF) marker = input.read()
            if (marker < 0) return -1
            if (marker != 0x00) return marker
        }
    }

    private fun readChunkBytesCapped(input: InputStream, declaredLength: Int): ByteArray? {
        if (declaredLength < 0 || declaredLength > MAX_METADATA_SCAN_BYTES) return null
        if (declaredLength == 0) return ByteArray(0)
        if (declaredLength <= READ_CHUNK_SIZE) {
            val target = ByteArray(declaredLength)
            return if (readFully(input, target)) target else null
        }
        val buffer = ByteArray(READ_CHUNK_SIZE)
        val out = ByteArrayOutputStream(minOf(declaredLength, 65536))
        var remaining = declaredLength
        while (remaining > 0) {
            val toRead = minOf(remaining, buffer.size)
            val read = input.read(buffer, 0, toRead)
            if (read < 0) return null
            if (read == 0) {
                val single = input.read()
                if (single < 0) return null
                out.write(single)
                remaining--
                continue
            }
            out.write(buffer, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun readAtMost(input: InputStream, target: ByteArray): Int {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) break
            offset += read
        }
        return offset
    }

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun skipExactly(input: InputStream, count: Long): Boolean {
        var remaining = count
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) return false
                remaining--
            }
        }
        return true
    }

    private fun matchesPrefix(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    private fun decodeUtf8TrimNulls(data: ByteArray, offset: Int, length: Int): String {
        var end = offset + length
        while (end > offset && data[end - 1] == 0.toByte()) {
            end--
        }
        return String(data, offset, end - offset, Charsets.UTF_8)
    }

    private fun uint32BE(bytes: ByteArray): Long {
        return ((bytes[0].toInt() and 0xFF).toLong() shl 24) or
            ((bytes[1].toInt() and 0xFF).toLong() shl 16) or
            ((bytes[2].toInt() and 0xFF).toLong() shl 8) or
            (bytes[3].toInt() and 0xFF).toLong()
    }

    private fun uint32LE(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toInt() and 0xFF).toLong() or
            ((bytes[offset + 1].toInt() and 0xFF).toLong() shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF).toLong() shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF).toLong() shl 24)
    }

    private fun indexOfByte(data: ByteArray, target: Byte, startIndex: Int): Int {
        for (i in startIndex until data.size) {
            if (data[i] == target) return i
        }
        return -1
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, startIndex: Int): Int {
        outer@ for (i in startIndex..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private val IGNORED_EXACT_SOURCE_PACKAGES = setOf(
        "android",
        "com.android.shell",
        "com.android.systemui",
        "com.miui.screenshot",
        "com.coloros.screenshot",
        "com.oplus.screenshot",
        "com.vivo.screenshot",
        "com.huawei.screenshot",
        "com.oneplus.screenshot",
        "com.realme.screenshot",
    )

    private val IGNORED_SOURCE_PACKAGE_PREFIXES = listOf(
        "com.android.providers.",
        "com.android.systemui.",
        "com.sec.android.",
        "com.miui.screenshot.",
        "com.coloros.screenshot.",
        "com.oplus.screenshot.",
    )

    private val XML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")

    private val DIGITAL_SOURCE_TYPE_REGEXES = listOf(
        Regex("""(?:^|[\s<])(?:[A-Za-z0-9_-]+:)?DigitalSourceType\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""<(?:[A-Za-z0-9_-]+:)?DigitalSourceType\b[^>]*rdf:resource\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""<(?:[A-Za-z0-9_-]+:)?DigitalSourceType\b[^>]*>([\s\S]*?)</(?:[A-Za-z0-9_-]+:)?DigitalSourceType>""", RegexOption.IGNORE_CASE),
    )

    private val XMP_CREATOR_TOOL_NAMES = listOf("xmp:CreatorTool", "xap:CreatorTool")
    private val XMP_CREDIT_NAMES = listOf("photoshop:Credit")
    private val XMP_DC_CREATOR_NAMES = listOf("dc:creator")

    private val CLAIM_GENERATOR_TEXT_REGEX = Regex(
        """claim_generator["']?\s*[:=]\s*["']?([^"'\r\n,;}]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val GENERATOR_VERSION_SUFFIX_REGEX = Regex(
        """\s*/\s*v?\d+(?:\.\d+)*(?:-[A-Za-z0-9._-]+)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val GENERATOR_SDK_SUFFIX_REGEX = Regex(
        """\b(?:Core\s+Generator\s+Library|Generator\s+Library|Core\s+Generator|C2PA)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val KNOWN_C2PA_ISSUERS = listOf(
        "ChatGPT" to "ChatGPT",
        "OpenAI" to "OpenAI",
        "Google" to "Google",
        "Gemini" to "Gemini",
        "Adobe Firefly" to "Adobe Firefly",
        "Adobe Photoshop" to "Adobe Photoshop",
        "Adobe" to "Adobe",
        "Midjourney" to "Midjourney",
        "Microsoft" to "Microsoft",
        "Canva" to "Canva",
        "ByteDance" to "ByteDance",
    )

    private val KNOWN_PNG_AI_GENERATORS = listOf(
        "NovelAI" to "NovelAI",
        "Midjourney" to "Midjourney",
        "ComfyUI" to "ComfyUI",
        "AUTOMATIC1111" to "Stable Diffusion WebUI",
        "Stable Diffusion" to "Stable Diffusion",
        "Fooocus" to "Fooocus",
        "InvokeAI" to "InvokeAI",
        "ChatGPT" to "ChatGPT",
        "OpenAI" to "OpenAI",
        "DALL-E" to "OpenAI",
        "DALL·E" to "OpenAI",
        "Google" to "Google",
        "Gemini" to "Gemini",
    )
}
