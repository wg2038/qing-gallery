package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.domain.model.AiMediaKind
import io.github.wg2038.qinggallery.domain.model.MediaProvenance
import io.github.wg2038.qinggallery.domain.model.ProvenanceSignal
import io.github.wg2038.qinggallery.domain.model.ProvenanceTrust
import kotlinx.coroutines.CancellationException
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.InflaterInputStream

/**
 * Purely offline, zero-dependency resolver for media provenance:
 * 1. MediaStore `OWNER_PACKAGE_NAME` -> PackageManager application label.
 * 2. XMP / IPTC `DigitalSourceType`, `xmp:CreatorTool`, `photoshop:Credit`,
 *    `xmpMM:History/stEvt:softwareAgent`, `dc:creator`.
 * 3. Bounded binary container scan for
 *    - JPEG (APP11 C2PA/JUMBF, APP1 XMP, COM tool notes),
 *    - PNG (`caBX`, `iTXt`/`tEXt` XMP and SD/ComfyUI/NovelAI/Midjourney chunks),
 *    - WebP (`C2PA` and `XMP ` RIFF chunks),
 *    - ISOBMFF (MP4/MOV/HEIC/AVIF: `uuid` C2PA/XMP boxes, movie metadata atoms).
 *
 * Brand names come from [AiGeneratorCatalog]; this class only decides which metadata
 * channel wins and whether the channel proves AI involvement.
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
        val signerName: String? = null,
        val trust: ProvenanceTrust = ProvenanceTrust.UNVERIFIED,
    )

    internal data class ContainerProvenance(
        val hasContentCredentials: Boolean = false,
        val c2paAiKind: AiMediaKind? = null,
        val c2paGenerator: String? = null,
        val xmpAiKind: AiMediaKind? = null,
        val xmpGenerator: String? = null,
        val pngToolAiKind: AiMediaKind? = null,
        val pngToolGenerator: String? = null,
        val c2paSigner: String? = null,
        val c2paTrust: ProvenanceTrust = ProvenanceTrust.UNVERIFIED,
    )

    private data class IsoBmffMetadata(
        val c2pa: C2paProvenance = C2paProvenance(),
        val xmp: XmpProvenance = XmpProvenance(),
        val toolAiKind: AiMediaKind? = null,
        val toolGenerator: String? = null,
    )

    fun resolve(
        context: Context,
        contentUri: Uri,
        externalXmp: String? = null,
    ): MediaProvenance? {
        C2paTrustStore.ensureLoaded(context)
        val sourceAppName = resolveSourceAppName(context, contentUri)
        val externalXmpProvenance = parseXmpProvenance(externalXmp)
        val resolver = context.contentResolver
        val assetStreamProvider = createOriginalAssetStreamProvider(
            hasMediaLocationPermission = MediaPermissionChecker.hasMediaLocationPermission(context),
            requireOriginalUri = { runCatching { MediaStore.setRequireOriginal(contentUri) }.getOrNull() },
            openStream = { uri -> runCatching { resolver.openInputStream(uri) }.getOrNull() },
        )
        val containerProvenance = try {
            resolver.openInputStream(contentUri)?.use { stream ->
                scanContainer(stream, externalXmp = externalXmp, assetStreamProvider = assetStreamProvider)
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

    /**
     * Only supplies an asset stream for C2PA hard-binding verification when the caller holds
     * `ACCESS_MEDIA_LOCATION` and `MediaStore.setRequireOriginal` succeeds; otherwise returns null
     * (or a provider returning null) so system-redacted streams are never misreported as INVALID.
     */
    internal fun createOriginalAssetStreamProvider(
        hasMediaLocationPermission: Boolean,
        requireOriginalUri: () -> Uri?,
        openStream: (Uri) -> InputStream?,
    ): (() -> InputStream?)? {
        if (!hasMediaLocationPermission) return null
        return {
            val originalUri = requireOriginalUri()
            if (originalUri != null) openStream(originalUri) else null
        }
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

        // Mirrors the field priority above so the UI can name the channel that proved it.
        val signal = when {
            hasContentCredentials -> ProvenanceSignal.CONTENT_CREDENTIALS
            container.c2paAiKind != null || container.c2paGenerator != null ->
                ProvenanceSignal.CONTENT_CREDENTIALS
            externalXmp.aiKind != null || externalXmp.generatorName != null -> ProvenanceSignal.XMP
            container.xmpAiKind != null || container.xmpGenerator != null -> ProvenanceSignal.XMP
            container.pngToolAiKind != null || container.pngToolGenerator != null ->
                ProvenanceSignal.GENERATION_PARAMETERS
            else -> null
        }

        return MediaProvenance(
            sourceAppName = sourceAppName,
            aiKind = aiKind,
            hasContentCredentials = hasContentCredentials,
            generatorName = generatorName,
            signal = signal,
            signerName = if (hasContentCredentials) container.c2paSigner else null,
            trust = if (hasContentCredentials) {
                container.c2paTrust
            } else {
                ProvenanceTrust.UNVERIFIED
            },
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
            ?: extractXmpCandidate(xmpXml, XMP_SOFTWARE_AGENT_NAMES)
            ?: extractXmpCandidate(xmpXml, XMP_DC_CREATOR_NAMES)

        return XmpProvenance(
            aiKind = aiKind,
            generatorName = generatorName,
        )
    }

    internal fun scanContainer(
        stream: InputStream,
        externalXmp: String? = null,
        assetStreamProvider: (() -> InputStream?)? = null,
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
                    header[1] == 0xD8.toByte() -> scanJpeg(buffered, externalXmp, assetStreamProvider)
                headerLen >= PNG_SIGNATURE.size &&
                    matchesPrefix(header, PNG_SIGNATURE) -> scanPng(buffered, externalXmp, assetStreamProvider)
                headerLen == 12 &&
                    String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(header, 8, 4, Charsets.US_ASCII) == "WEBP" ->
                    scanWebp(buffered, externalXmp, assetStreamProvider)
                headerLen == 12 &&
                    String(header, 4, 4, Charsets.US_ASCII) == "ftyp" ->
                    scanIsoBmff(buffered, externalXmp, assetStreamProvider)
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
        assetStreamProvider: (() -> InputStream?)? = null,
    ): ContainerProvenance {
        if (input.read() != 0xFF || input.read() != 0xD8) {
            return ContainerProvenance()
        }

        var metadataBytesRead = 0
        var segments = 0
        var c2paInstance = NO_JPEG_XT_INSTANCE
        val c2paManifest = ByteArrayOutputStream()
        var c2pa = C2paProvenance()
        var xmp = XmpProvenance()
        var toolAiKind: AiMediaKind? = null
        var toolGenerator: String? = null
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
            val isComment = marker == 0xFE
            val remainingBudget = MAX_METADATA_SCAN_BYTES - metadataBytesRead

            if ((isApp11 || isApp1XmpCandidate || isComment) && payloadLength <= remainingBudget) {
                val payload = readChunkBytesCapped(input, payloadLength) ?: break
                metadataBytesRead += payload.size

                when {
                    isApp11 -> {
                        // JPEG XT splits a single JUMBF store over several APP11 packets, each
                        // prefixed with an 8-byte header: "JP", box instance, packet sequence.
                        val isJpegXt = isJpegXtPacket(payload)
                        val instance = if (isJpegXt) jpegXtInstance(payload) else NON_JPEG_XT_INSTANCE
                        val startsManifest = c2paInstance == NO_JPEG_XT_INSTANCE &&
                            isC2paApp11Payload(payload)
                        val continuesManifest = c2paInstance != NO_JPEG_XT_INSTANCE &&
                            isJpegXt &&
                            instance == c2paInstance
                        if (startsManifest || continuesManifest) {
                            if (startsManifest) c2paInstance = instance
                            val body = if (isJpegXt) {
                                payload.copyOfRange(JPEG_XT_HEADER_SIZE, payload.size)
                            } else {
                                payload
                            }
                            if (c2paManifest.size() + body.size <= MAX_METADATA_SCAN_BYTES) {
                                c2paManifest.write(body)
                            }
                        }
                    }
                    isComment -> {
                        val commentText = decodeUtf8TrimNulls(payload, 0, payload.size)
                        if (isLikelyText(commentText)) {
                            val (kind, generator) = classifyToolText("Comment", commentText)
                            if (toolAiKind == null && kind != null) toolAiKind = kind
                            if (toolGenerator == null && generator != null) toolGenerator = generator
                        }
                    }
                    payload.size > XMP_APP1_PREFIX.size &&
                        matchesPrefix(payload, XMP_APP1_PREFIX) -> {
                        val xmpText = decodeUtf8TrimNulls(
                            payload,
                            offset = XMP_APP1_PREFIX.size,
                            length = payload.size - XMP_APP1_PREFIX.size,
                        )
                        xmp = mergeXmp(xmp, parseXmpProvenance(xmpText))
                    }
                }
            } else {
                if (!skipExactly(input, payloadLength.toLong())) break
            }
        }

        if (c2paInstance != NO_JPEG_XT_INSTANCE) {
            c2pa = parseC2paPayload(c2paManifest.toByteArray(), assetStreamProvider)
        }

        return ContainerProvenance(
            hasContentCredentials = c2pa.hasContentCredentials,
            c2paAiKind = c2pa.aiKind,
            c2paGenerator = c2pa.generatorName,
            c2paSigner = c2pa.signerName,
            c2paTrust = c2pa.trust,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
            pngToolAiKind = toolAiKind,
            pngToolGenerator = toolGenerator,
        )
    }

    private fun scanPng(
        input: InputStream,
        externalXmp: String?,
        assetStreamProvider: (() -> InputStream?)? = null,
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
                        c2pa = mergeC2pa(c2pa, parseC2paPayload(payload, assetStreamProvider))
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
                            val (toolKind, toolGen) = classifyToolText(keyword, text)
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
            c2paSigner = c2pa.signerName,
            c2paTrust = c2pa.trust,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
            pngToolAiKind = pngToolAiKind,
            pngToolGenerator = pngToolGenerator,
        )
    }

    private fun scanWebp(
        input: InputStream,
        externalXmp: String?,
        assetStreamProvider: (() -> InputStream?)? = null,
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
                    c2pa = mergeC2pa(c2pa, parseC2paPayload(payload, assetStreamProvider))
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
            c2paSigner = c2pa.signerName,
            c2paTrust = c2pa.trust,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
        )
    }

    /**
     * Bounded ISOBMFF walker (MP4, MOV, HEIC, AVIF). Frame payloads are skipped, only
     * `uuid` (C2PA / XMP), `moov`, `meta` and `udta` boxes are pulled into memory.
     */
    private fun scanIsoBmff(
        input: InputStream,
        externalXmp: String?,
        assetStreamProvider: (() -> InputStream?)? = null,
    ): ContainerProvenance {
        val shouldParseEmbeddedXmp = externalXmp.isNullOrBlank()
        var readBudget = MAX_METADATA_SCAN_BYTES.toLong()
        var boxes = 0
        var c2pa = C2paProvenance()
        var xmp = XmpProvenance()
        var toolAiKind: AiMediaKind? = null
        var toolGenerator: String? = null
        val header = ByteArray(8)

        while (boxes++ < MAX_CHUNKS_OR_SEGMENTS && readBudget > 0L) {
            if (!readFully(input, header)) break
            readBudget -= 8L

            val declaredSize = uint32BE(header)
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            var payloadLength = declaredSize - 8L
            if (declaredSize == 1L) {
                val largeSizeBytes = ByteArray(8)
                if (!readFully(input, largeSizeBytes)) break
                readBudget -= 8L
                payloadLength = uint64BE(largeSizeBytes) - 16L
            } else if (declaredSize == 0L) {
                // Box runs to end of file: nothing declarative can follow it.
                break
            }
            if (payloadLength < 0L) break

            val isMetadataBox = type == "uuid" ||
                type == "moov" ||
                type == "meta" ||
                type == "udta"
            if (isMetadataBox && payloadLength > 0L) {
                val readable = minOf(
                    payloadLength,
                    readBudget,
                    MAX_METADATA_SCAN_BYTES.toLong(),
                ).toInt()
                val payload = if (readable > 0) {
                    readChunkBytesCapped(input, readable)
                } else {
                    ByteArray(0)
                } ?: break
                readBudget -= payload.size

                if (payload.isNotEmpty()) {
                    val parsed = analyzeIsoBmffBlob(payload, shouldParseEmbeddedXmp, assetStreamProvider)
                    c2pa = mergeC2pa(c2pa, parsed.c2pa)
                    xmp = mergeXmp(xmp, parsed.xmp)
                    if (toolAiKind == null) toolAiKind = parsed.toolAiKind
                    if (toolGenerator == null) toolGenerator = parsed.toolGenerator
                }
                val unread = payloadLength - payload.size
                if (unread > 0L && !skipExactly(input, unread)) break
            } else {
                if (!skipExactly(input, payloadLength)) break
            }

            if (c2pa.hasContentCredentials && xmp.aiKind != null) break
        }

        return ContainerProvenance(
            hasContentCredentials = c2pa.hasContentCredentials,
            c2paAiKind = c2pa.aiKind,
            c2paGenerator = c2pa.generatorName,
            c2paSigner = c2pa.signerName,
            c2paTrust = c2pa.trust,
            xmpAiKind = xmp.aiKind,
            xmpGenerator = xmp.generatorName,
            pngToolAiKind = toolAiKind,
            pngToolGenerator = toolGenerator,
        )
    }

    private fun analyzeIsoBmffBlob(
        blob: ByteArray,
        shouldParseEmbeddedXmp: Boolean,
        assetStreamProvider: (() -> InputStream?)? = null,
    ): IsoBmffMetadata {
        var c2pa = C2paProvenance()
        var xmp = XmpProvenance()
        var toolAiKind: AiMediaKind? = null
        var toolGenerator: String? = null

        if (looksLikeC2paBlob(blob)) {
            c2pa = parseC2paPayload(blob, assetStreamProvider)
        }
        if (shouldParseEmbeddedXmp) {
            extractEmbeddedXmpXml(blob)?.let { xmp = parseXmpProvenance(it) }
        }
        for (atom in VIDEO_SOFTWARE_ATOMS) {
            val value = extractAtomTextValue(blob, atom) ?: continue
            val brand = AiGeneratorCatalog.findAiTool(value) ?: continue
            toolGenerator = brand.displayName
            if (brand.category == AiGeneratorCategory.GENERATIVE) {
                toolAiKind = AiMediaKind.GENERATED
            }
            break
        }

        return IsoBmffMetadata(
            c2pa = c2pa,
            xmp = xmp,
            toolAiKind = toolAiKind,
            toolGenerator = toolGenerator,
        )
    }

    private fun looksLikeC2paBlob(blob: ByteArray): Boolean {
        if (!containsAsciiIgnoreCase(blob, "c2pa")) return false
        return containsAsciiIgnoreCase(blob, "jumb") ||
            containsAsciiIgnoreCase(blob, "claim_generator")
    }

    private fun extractEmbeddedXmpXml(blob: ByteArray): String? {
        var start = indexOfBytes(blob, XMP_PACKET_MARKER, 0)
        if (start < 0) start = indexOfBytes(blob, XMP_META_MARKER, 0)
        if (start < 0) return null
        val endMarkerIndex = indexOfBytes(blob, XMP_END_MARKER, start)
        val end = if (endMarkerIndex >= 0) {
            minOf(blob.size, endMarkerIndex + XMP_END_MARKER.size)
        } else {
            minOf(blob.size, start + MAX_INFLATED_ITXT_BYTES)
        }
        return String(blob, start, end - start, Charsets.UTF_8)
    }

    private fun extractAtomTextValue(blob: ByteArray, atom: String): String? {
        val needle = atom.toByteArray(Charsets.ISO_8859_1)
        var index = indexOfBytes(blob, needle, 0)
        while (index >= 0) {
            val sizeOffset = index - 4
            if (sizeOffset >= 0) {
                val boxSize = uint32BE(blob, sizeOffset)
                if (boxSize in MIN_ATOM_BOX_SIZE..MAX_ATOM_BOX_SIZE) {
                    val dataStart = index + 4
                    val dataEnd = minOf(blob.size.toLong(), dataStart + boxSize - 8L).toInt()
                    if (dataEnd > dataStart) {
                        cleanAtomText(String(blob, dataStart, dataEnd - dataStart, Charsets.UTF_8))
                            ?.let { return it }
                    }
                }
            }
            index = indexOfBytes(blob, needle, index + needle.size)
        }
        return null
    }

    /**
     * ISO-BMFF items wrap their value in a `data` box: size(4) type(4) flags(4) locale(4).
     * Strip that header plus any control bytes and keep a short printable label.
     */
    private fun cleanAtomText(raw: String): String? {
        val dataIndex = raw.indexOf("data")
        val start = if (dataIndex >= 0) minOf(raw.length, dataIndex + 12) else 0
        val builder = StringBuilder()
        for (index in start until raw.length) {
            val char = raw[index]
            builder.append(if (char.code in PRINTABLE_ASCII_RANGE) char else ' ')
            if (builder.length >= MAX_ATOM_TEXT_LENGTH) break
        }
        return builder.toString()
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    internal fun parseC2paPayload(
        payload: ByteArray,
        assetStreamProvider: (() -> InputStream?)? = null,
    ): C2paProvenance {
        if (payload.isEmpty()) return C2paProvenance(hasContentCredentials = true)
        val text = String(payload, Charsets.UTF_8)
        val aiKind = classifyDigitalSourceType(text)
        val verification = C2paVerifier.verify(
            manifest = payload,
            anchors = C2paTrustStore.anchors(),
            assetSource = assetStreamProvider,
        )
        val generator = extractC2paClaimGenerator(payload, text)
            ?: verification.signerBrandName

        return C2paProvenance(
            hasContentCredentials = true,
            aiKind = aiKind,
            generatorName = generator,
            signerName = verification.signerName,
            trust = verification.trust,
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

    private fun classifyToolText(keyword: String, text: String): Pair<AiMediaKind?, String?> {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return null to null

        return when {
            keyword.equals("parameters", ignoreCase = true) -> {
                val knownGenerator = detectGenerativeTool(cleanText)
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
                val generator = detectGenerativeTool(cleanText) ?: detectPngAiPattern(cleanText)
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

    /**
     * Comment segments are nominally text but some writers stuff binary payloads in them;
     * require a printable majority before scanning for brand names.
     */
    private fun isLikelyText(value: String): Boolean {
        if (value.isBlank()) return false
        val sample = value.take(MAX_TEXT_PROBE_CHARS)
        var printable = 0
        for (char in sample) {
            if (char.code in PRINTABLE_ASCII_RANGE || char.isWhitespace() || char.code > 0x7E) {
                printable++
            }
        }
        return printable * 100 >= sample.length * MIN_PRINTABLE_PERCENT
    }

    /** Brand name that is by itself proof of generation (Midjourney, ComfyUI, ...). */
    private fun detectGenerativeTool(text: String): String? =
        AiGeneratorCatalog.findGenerativeTool(text)?.displayName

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

        val brand = AiGeneratorCatalog.find(cleaned)
        if (brand != null) {
            return when (brand.category) {
                AiGeneratorCategory.NON_AI -> null
                else -> brand.displayName
            }
        }

        return stripTechnicalGeneratorSuffixes(cleaned)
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
        return payload.size >= JPEG_XT_HEADER_SIZE &&
            payload[0] == 'J'.code.toByte() &&
            payload[1] == 'P'.code.toByte()
    }

    private fun jpegXtInstance(payload: ByteArray): Int =
        ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)

    private fun mergeC2pa(first: C2paProvenance, second: C2paProvenance): C2paProvenance {
        // Keep signer, generator and AI classification from the same (strongest) manifest: mixing
        // fields across manifests of different trust levels would attribute an untrusted
        // generator to a trusted signer.
        val firstIsPrimary = first.trust.ordinal >= second.trust.ordinal
        val primary = if (firstIsPrimary) first else second
        val secondary = if (firstIsPrimary) second else first
        val sameTrust = primary.trust == secondary.trust
        return C2paProvenance(
            hasContentCredentials = first.hasContentCredentials || second.hasContentCredentials,
            aiKind = primary.aiKind ?: if (sameTrust) secondary.aiKind else null,
            generatorName = primary.generatorName ?: if (sameTrust) secondary.generatorName else null,
            signerName = primary.signerName ?: if (sameTrust) secondary.signerName else null,
            trust = primary.trust,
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

    private fun uint32BE(bytes: ByteArray, offset: Int = 0): Long {
        return ((bytes[offset].toInt() and 0xFF).toLong() shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF).toLong() shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF).toLong() shl 8) or
            (bytes[offset + 3].toInt() and 0xFF).toLong()
    }

    private fun uint32LE(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toInt() and 0xFF).toLong() or
            ((bytes[offset + 1].toInt() and 0xFF).toLong() shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF).toLong() shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF).toLong() shl 24)
    }

    private fun uint64BE(bytes: ByteArray): Long {
        var value = 0L
        for (index in 0 until 8) {
            value = (value shl 8) or (bytes[index].toLong() and 0xFF)
        }
        return value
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

    private fun containsAsciiIgnoreCase(data: ByteArray, needle: String): Boolean {
        if (needle.isEmpty()) return false
        val lower = needle.lowercase(Locale.US).toByteArray(Charsets.US_ASCII)
        if (indexOfBytes(data, lower, 0) >= 0) return true
        val upper = needle.uppercase(Locale.US).toByteArray(Charsets.US_ASCII)
        return indexOfBytes(data, upper, 0) >= 0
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
    private val XMP_SOFTWARE_AGENT_NAMES = listOf(
        "stEvt:softwareAgent",
        "xmpMM:SoftwareAgent",
        "xmpMM:softwareAgent",
    )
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
        """\b(?:Core\s+Generator\s+Library|Generator\s+Library|Core\s+Generator|C2PA[-_ ]?rs|C2PA)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val VIDEO_SOFTWARE_ATOMS = listOf("©too", "©swr", "©enc")

    private val XMP_PACKET_MARKER = "<?xpacket".toByteArray(Charsets.US_ASCII)
    private val XMP_META_MARKER = "<x:xmpmeta".toByteArray(Charsets.US_ASCII)
    private val XMP_END_MARKER = "</x:xmpmeta>".toByteArray(Charsets.US_ASCII)

    private const val JPEG_XT_HEADER_SIZE = 8
    private const val NO_JPEG_XT_INSTANCE = -1
    private const val NON_JPEG_XT_INSTANCE = -2

    private val PRINTABLE_ASCII_RANGE = 0x20..0x7E
    private const val MAX_ATOM_TEXT_LENGTH = 160
    private const val MAX_TEXT_PROBE_CHARS = 256
    private const val MIN_PRINTABLE_PERCENT = 80
    private const val MIN_ATOM_BOX_SIZE = 16L
    private const val MAX_ATOM_BOX_SIZE = 1L shl 16
}
