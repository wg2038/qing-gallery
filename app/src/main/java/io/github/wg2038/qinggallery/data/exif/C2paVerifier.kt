package io.github.wg2038.qinggallery.data.exif

import io.github.wg2038.qinggallery.domain.model.ProvenanceTrust
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PSSParameterSpec
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.security.auth.x500.X500Principal

/**
 * Parses a C2PA/JUMBF manifest, verifies the COSE_Sign1 claim signature and, when the
 * signing certificate chains to the bundled C2PA trust list, reports the claim as trusted.
 *
 * Everything here is offline and dependency-free: JUMBF boxes are walked by hand, CBOR
 * comes from [CborDecoder], and certificates are parsed by the platform
 * [java.security.cert.CertificateFactory].
 */
internal object C2paVerifier {

    data class Result(
        val signerName: String? = null,
        val signerBrandName: String? = null,
        val trust: ProvenanceTrust = ProvenanceTrust.UNVERIFIED,
        val verifiedAtSigningTime: Boolean = false,
    )

    data class Manifest(
        val claim: ByteArray,
        val signature: ByteArray,
        val assertions: List<Assertion> = emptyList(),
        val isTopLevel: Boolean = true,
        val label: String? = null,
    )

    data class Assertion(
        val label: String,
        val cbor: ByteArray?,
        val content: ByteArray,
    )

    private enum class HardBinding {
        /** No asset source supplied, or the manifest uses an unsupported binding scheme. */
        NOT_APPLICABLE,
        VERIFIED,
        MISMATCH,
        UNVERIFIED,
    }

    internal data class Exclusion(val start: Long, val length: Long)

    internal data class HashDataSpec(
        val digestName: String,
        val expectedHash: ByteArray,
        val exclusions: List<Exclusion>,
    )

    private data class AssertionHashEvaluation(
        val check: AssertionHashCheck,
        val verifiedAssertions: List<Assertion> = emptyList(),
    )

    fun verify(
        manifest: ByteArray,
        anchors: List<X509Certificate>,
        nowMillis: Long = System.currentTimeMillis(),
        assetSource: (() -> InputStream?)? = null,
    ): Result {
        return try {
            val manifests = JumbfParser.findManifests(manifest)
            // A manifest store can retain older parent manifests alongside the active one.
            // Only the newest (last) top-level manifest describes the current asset; older
            // parent manifests bind to earlier file revisions, so checking their hard binding
            // against the current asset would report valid multi-manifest files as tampered.
            val topLevel = manifests.filter { it.isTopLevel }
            val active = (topLevel.ifEmpty { manifests }).lastOrNull() ?: return Result()
            verifyManifest(active, anchors, nowMillis, assetSource)
        } catch (_: Exception) {
            Result()
        }
    }

    private fun verifyManifest(
        manifest: Manifest,
        anchors: List<X509Certificate>,
        nowMillis: Long,
        assetSource: (() -> InputStream?)?,
    ): Result {
        val cose = CborDecoder(manifest.signature).decode().untagged()
        val items = (cose as? CborValue.ArrayValue)?.items ?: return Result()
        if (items.size < 4) return Result()

        val protectedHeaders = items[0].asBytes() ?: return Result()
        val signature = items[3].asBytes() ?: return Result()

        val header = CborDecoder(protectedHeaders).decode() as? CborValue.MapValue
            ?: return Result()
        val algorithm = header.value(HEADER_ALG)?.asLong() ?: return Result()
        val chain = header.value(HEADER_X5CHAIN).readCertificateChain()
        val leaf = chain.firstOrNull() ?: return Result()

        if (!verifyCoseSignature(algorithm, leaf, protectedHeaders, manifest.claim, signature)) {
            // Claim and certificate are both readable, so the mismatch itself is the finding.
            return Result(trust = ProvenanceTrust.INVALID)
        }

        val assertionEval = evaluateClaimAssertionHashesDetailed(manifest)
        if (assertionEval.check == AssertionHashCheck.MISMATCH) {
            // The signed claim references assertion boxes whose bytes do not match the signed
            // hashes, or duplicate assertion labels / malformed entries exist.
            return Result(trust = ProvenanceTrust.INVALID)
        }

        val hardBinding = evaluateHardBinding(
            verifiedAssertions = assertionEval.verifiedAssertions,
            assetSource = assetSource,
        )
        if (hardBinding == HardBinding.MISMATCH) {
            // The signed manifest does not describe this asset (e.g. a transplanted manifest).
            return Result(trust = ProvenanceTrust.INVALID)
        }

        val signerName = certificateDisplayName(leaf)
        val unprotectedHeader = items[1].untagged() as? CborValue.MapValue
        val signingTimeMillis = extractBoundTimestampMillis(
            unprotectedHeader = unprotectedHeader,
            coseSignature = signature,
        )
        val validationTimeMillis = signingTimeMillis ?: nowMillis
        val chainTrusted = verifyCertificateChain(chain, anchors, validationTimeMillis)
        val trust = when {
            hardBinding == HardBinding.VERIFIED &&
                assertionEval.check == AssertionHashCheck.VERIFIED &&
                chainTrusted -> ProvenanceTrust.TRUSTED
            else -> ProvenanceTrust.SIGNED
        }
        return Result(
            signerName = signerName,
            signerBrandName = signerName?.let { AiGeneratorCatalog.findSigner(it)?.displayName },
            trust = trust,
            verifiedAtSigningTime = signingTimeMillis != null && chainTrusted,
        )
    }

    /**
     * Verifies the claim's hard binding (`c2pa.hash.data`) against the real asset bytes when an
     * asset stream is available. Exclusion ranges are byte offsets of the manifest container that
     * must be skipped when hashing. Returns [HardBinding.NOT_APPLICABLE] when no asset source was
     * supplied or when the manifest carries a non-data hash binding (e.g. BMFF Merkle hashes).
     */
    private fun evaluateHardBinding(
        verifiedAssertions: List<Assertion>,
        assetSource: (() -> InputStream?)?,
    ): HardBinding {
        if (assetSource == null) return HardBinding.NOT_APPLICABLE
        val hashAssertions = verifiedAssertions.filter { it.label.startsWith(HASH_ASSERTION_PREFIX) }
        if (hashAssertions.isEmpty()) return HardBinding.UNVERIFIED
        val hashData = hashAssertions.firstOrNull {
            it.label == HASH_DATA_LABEL && it.cbor != null
        } ?: run {
            // Another hard-binding scheme (for example c2pa.hash.bmff) is present but cannot be
            // recomputed by this lightweight verifier.
            return HardBinding.NOT_APPLICABLE
        }
        val spec = parseHashDataSpec(hashData.cbor ?: return HardBinding.UNVERIFIED)
            ?: return HardBinding.UNVERIFIED
        val matches = verifyAssetHash(spec, assetSource) ?: return HardBinding.UNVERIFIED
        return if (matches) HardBinding.VERIFIED else HardBinding.MISMATCH
    }

    /**
     * Verifies the hashed URIs in the signed claim (`created_assertions` and
     * `gathered_assertions`) against the actual assertion boxes in this manifest. Each hashed URI
     * hashes the assertion box content (the child boxes after the outer JUMBF box header).
     */
    internal enum class AssertionHashCheck {
        VERIFIED,
        UNVERIFIED,
        MISMATCH,
    }

    internal fun verifyClaimAssertionHashes(manifest: Manifest): Boolean =
        evaluateClaimAssertionHashes(manifest) == AssertionHashCheck.VERIFIED

    internal fun evaluateClaimAssertionHashes(manifest: Manifest): AssertionHashCheck =
        evaluateClaimAssertionHashesDetailed(manifest).check

    private fun evaluateClaimAssertionHashesDetailed(manifest: Manifest): AssertionHashEvaluation {
        return try {
            // Reject duplicate assertion labels so claim-hash verification and hard-binding
            // lookup can never resolve to different assertion boxes.
            val assertionByLabel = LinkedHashMap<String, Assertion>(manifest.assertions.size)
            for (assertion in manifest.assertions) {
                if (assertionByLabel.put(assertion.label, assertion) != null) {
                    return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                }
            }

            // Claims may use CBOR features this minimal decoder does not support (for example the
            // indefinite-length v1 claim encoding used by some writers). Never mark such a claim
            // INVALID falsely, but also never promote it to TRUSTED without verifying assertion
            // hashes (fail closed to UNVERIFIED -> SIGNED).
            val claimMap = try {
                CborDecoder(manifest.claim).decode().untagged() as? CborValue.MapValue
            } catch (_: Exception) {
                null
            } ?: return AssertionHashEvaluation(AssertionHashCheck.UNVERIFIED)
            val digestName = when (
                (claimMap.value("alg") as? CborValue.TextString)?.value?.lowercase()
            ) {
                "sha256", null -> "SHA-256"
                "sha384" -> "SHA-384"
                "sha512" -> "SHA-512"
                else -> return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
            }
            val ownPrefixes = buildList {
                add(OWN_ASSERTIONS_URL_PREFIX)
                manifest.label?.takeIf { it.isNotEmpty() }?.let { label ->
                    add("self#jumbf=/c2pa/$label/c2pa.assertions/")
                }
            }
            val verifiedByLabel = LinkedHashMap<String, Assertion>()
            // v2 splits assertions into created/gathered; v1 stores a single assertions array.
            for (key in listOf("created_assertions", "gathered_assertions", "assertions")) {
                val rawEntries = claimMap.value(key) ?: continue
                val entries = rawEntries as? CborValue.ArrayValue
                    ?: return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                for (item in entries.items) {
                    val entry = item as? CborValue.MapValue
                        ?: return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                    val url = (entry.value("url") as? CborValue.TextString)?.value
                        ?: return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                    val expected = (entry.value("hash") as? CborValue.ByteString)?.value
                        ?: return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                    // Resolve both manifest-relative and store-relative references to this
                    // manifest's own assertions. References into parent/ingredient manifests are
                    // validated with their own manifest context instead.
                    val prefix = ownPrefixes.firstOrNull { url.startsWith(it) } ?: continue
                    val suffix = url.removePrefix(prefix)
                    val label = suffix.substringBefore('/').substringBefore('?')
                    val assertion = assertionByLabel[label]
                        ?: return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                    val actual = MessageDigest.getInstance(digestName).digest(assertion.content)
                    if (!MessageDigest.isEqual(actual, expected)) {
                        return AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
                    }
                    verifiedByLabel[label] = assertion
                }
            }
            if (verifiedByLabel.isEmpty()) {
                return AssertionHashEvaluation(AssertionHashCheck.UNVERIFIED)
            }
            val hasHashAssertion = manifest.assertions.any {
                it.label.startsWith(HASH_ASSERTION_PREFIX)
            }
            if (hasHashAssertion &&
                verifiedByLabel.keys.none { it.startsWith(HASH_ASSERTION_PREFIX) }
            ) {
                return AssertionHashEvaluation(AssertionHashCheck.UNVERIFIED)
            }
            AssertionHashEvaluation(
                check = AssertionHashCheck.VERIFIED,
                verifiedAssertions = verifiedByLabel.values.toList(),
            )
        } catch (_: Exception) {
            AssertionHashEvaluation(AssertionHashCheck.MISMATCH)
        }
    }

    internal fun parseHashDataSpec(cbor: ByteArray): HashDataSpec? = try {
        val map = CborDecoder(cbor).decode().untagged() as? CborValue.MapValue ?: return null
        val digestName = when ((map.value("alg") as? CborValue.TextString)?.value?.lowercase()) {
            "sha256" -> "SHA-256"
            "sha384" -> "SHA-384"
            "sha512" -> "SHA-512"
            else -> return null
        }
        val expected = (map.value("hash") as? CborValue.ByteString)?.value ?: return null
        val rawExclusions = map.value("exclusions")
        val exclusions = if (rawExclusions != null) {
            val array = rawExclusions as? CborValue.ArrayValue ?: return null
            buildList(array.items.size) {
                for (item in array.items) {
                    val entry = item as? CborValue.MapValue ?: return null
                    val start = entry.value("start")?.asLong() ?: return null
                    val length = entry.value("length")?.asLong() ?: return null
                    if (start < 0L || length <= 0L || length > Long.MAX_VALUE - start) return null
                    add(Exclusion(start = start, length = length))
                }
            }
        } else {
            emptyList()
        }
        HashDataSpec(
            digestName = digestName,
            expectedHash = expected,
            exclusions = exclusions,
        )
    } catch (_: Exception) {
        null
    }

    /**
     * Hashes the asset stream while skipping the manifest exclusion ranges. Returns null when the
     * asset cannot be opened or exceeds [maxHashedBytes] so callers distinguish inability to verify
     * from a hash mismatch.
     */
    internal fun verifyAssetHash(
        spec: HashDataSpec,
        assetSource: () -> InputStream?,
        maxHashedBytes: Long = MAX_HASHED_ASSET_BYTES,
    ): Boolean? {
        val input = try {
            assetSource()
        } catch (_: Exception) {
            null
        } ?: return null
        val digest = try {
            MessageDigest.getInstance(spec.digestName)
        } catch (_: Exception) {
            runCatching { input.close() }
            return null
        }
        val exclusions = mergeExclusions(spec.exclusions)
        try {
            input.use { stream ->
                val buffer = ByteArray(16 * 1024)
                var position = 0L
                var hashedBytes = 0L
                var reachedEof = false
                var exceededLimit = false

                fun hashRange(count: Long): Boolean {
                    var remaining = count
                    while (remaining > 0L) {
                        val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read < 0) return false
                        digest.update(buffer, 0, read)
                        remaining -= read
                        position += read
                        hashedBytes += read
                        if (hashedBytes > maxHashedBytes) {
                            exceededLimit = true
                            return false
                        }
                    }
                    return true
                }

                fun skipRange(count: Long): Boolean {
                    var remaining = count
                    while (remaining > 0L) {
                        val skipped = stream.skip(remaining)
                        if (skipped > 0L) {
                            position += skipped
                            remaining -= skipped
                        } else {
                            if (stream.read() < 0) return false
                            position++
                            remaining--
                        }
                    }
                    return true
                }

                for (exclusion in exclusions) {
                    val start = exclusion.start
                    val end = exclusion.start + exclusion.length
                    if (end <= position) continue
                    val gapEnd = maxOf(position, start)
                    if (!hashRange(gapEnd - position)) {
                        if (exceededLimit) return null
                        reachedEof = true
                        break
                    }
                    if (!skipRange(end - position)) {
                        reachedEof = true
                        break
                    }
                }
                if (!reachedEof) {
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        hashedBytes += read
                        if (hashedBytes > maxHashedBytes) return null
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }
        return MessageDigest.isEqual(digest.digest(), spec.expectedHash)
    }

    internal fun mergeExclusions(raw: List<Exclusion>): List<Exclusion> {
        val sorted = raw
            .filter { it.start >= 0L && it.length > 0L && it.length <= Long.MAX_VALUE - it.start }
            .sortedBy { it.start }
        val merged = mutableListOf<Exclusion>()
        for (entry in sorted) {
            val last = merged.lastOrNull()
            if (last != null && entry.start <= last.start + last.length) {
                val end = maxOf(last.start + last.length, entry.start + entry.length)
                merged[merged.lastIndex] = Exclusion(last.start, end - last.start)
            } else {
                merged += entry
            }
        }
        return merged
    }

    private fun CborValue?.readCertificateChain(): List<X509Certificate> {
        val raw = when (val value = this?.untagged()) {
            is CborValue.ByteString -> listOf(value.value)
            is CborValue.ArrayValue -> value.items.mapNotNull { it.asBytes() }
            else -> emptyList()
        }
        return raw.mapNotNull(::decodeCertificate)
    }

    private fun decodeCertificate(der: ByteArray): X509Certificate? = try {
        CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as? X509Certificate
    } catch (_: Exception) {
        null
    }

    private fun verifyCoseSignature(
        algorithm: Long,
        leaf: X509Certificate,
        protectedHeaders: ByteArray,
        claim: ByteArray,
        signature: ByteArray,
    ): Boolean {
        val signedBytes = CborEncoder.signatureStructure(protectedHeaders, claim)
        val candidates = signatureAlgorithms(algorithm) ?: return false
        val rawSignatures = signatureCandidates(algorithm, signature)

        for (candidate in candidates) {
            for (raw in rawSignatures) {
                try {
                    val verifier = Signature.getInstance(candidate.name)
                    candidate.parameters?.let(verifier::setParameter)
                    verifier.initVerify(leaf.publicKey)
                    verifier.update(signedBytes)
                    if (verifier.verify(raw)) return true
                } catch (_: Exception) {
                    // Try the next provider spelling or signature encoding.
                }
            }
        }
        return false
    }

    /**
     * COSE encodes ECDSA signatures as raw `r || s`, while JCA expects DER. RSA signatures
     * are byte-identical in both worlds, so they pass through untouched.
     */
    internal fun signatureCandidates(algorithm: Long, signature: ByteArray): List<ByteArray> {
        val expectedRawSize = when (algorithm) {
            -7L -> 64
            -35L -> 96
            -36L -> 132
            else -> return listOf(signature)
        }
        if (signature.size == expectedRawSize) {
            return listOf(ecdsaSignatureToDer(signature), signature)
        }
        if (signature.size < 2 || signature[0] == DER_SEQUENCE_TAG) {
            return listOf(signature)
        }
        return listOf(ecdsaSignatureToDer(signature), signature)
    }

    internal fun ecdsaSignatureToDer(raw: ByteArray): ByteArray {
        if (raw.size < 2 || raw.size % 2 != 0) return raw
        val half = raw.size / 2
        val body = derInteger(raw.copyOfRange(0, half)) +
            derInteger(raw.copyOfRange(half, raw.size))
        val out = ByteArrayOutputStream(body.size + 4)
        out.write(DER_SEQUENCE_TAG.toInt())
        writeDerLength(out, body.size)
        out.write(body)
        return out.toByteArray()
    }

    private fun derInteger(value: ByteArray): ByteArray {
        var start = 0
        while (start < value.size - 1 && value[start] == 0.toByte()) start++
        val trimmed = value.copyOfRange(start, value.size)
        val needsPad = (trimmed[0].toInt() and 0x80) != 0
        val out = ByteArrayOutputStream(trimmed.size + 3)
        out.write(DER_INTEGER_TAG)
        writeDerLength(out, trimmed.size + if (needsPad) 1 else 0)
        if (needsPad) out.write(0)
        out.write(trimmed)
        return out.toByteArray()
    }

    private fun writeDerLength(out: ByteArrayOutputStream, length: Int) {
        when {
            length < 0x80 -> out.write(length)
            length < 0x100 -> {
                out.write(0x81)
                out.write(length)
            }
            else -> {
                out.write(0x82)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
            }
        }
    }

    private data class SignatureAlgorithm(
        val name: String,
        val parameters: PSSParameterSpec? = null,
    )

    /**
     * Android ships `SHA256withRSA/PSS`, every desktop JVM only ships `RSASSA-PSS` with
     * explicit parameters, so both spellings are offered.
     */
    private fun signatureAlgorithms(algorithm: Long): List<SignatureAlgorithm>? = when (algorithm) {
        -7L -> listOf(SignatureAlgorithm("SHA256withECDSA"))
        -35L -> listOf(SignatureAlgorithm("SHA384withECDSA"))
        -36L -> listOf(SignatureAlgorithm("SHA512withECDSA"))
        -257L -> listOf(SignatureAlgorithm("SHA256withRSA"))
        -258L -> listOf(SignatureAlgorithm("SHA384withRSA"))
        -259L -> listOf(SignatureAlgorithm("SHA512withRSA"))
        -37L -> pssAlgorithms("SHA-256", 32, "SHA256withRSA/PSS")
        -38L -> pssAlgorithms("SHA-384", 48, "SHA384withRSA/PSS")
        -39L -> pssAlgorithms("SHA-512", 64, "SHA512withRSA/PSS")
        else -> null
    }

    private fun pssAlgorithms(
        digest: String,
        saltLength: Int,
        providerName: String,
    ): List<SignatureAlgorithm> {
        val mgf = when (digest) {
            "SHA-384" -> MGF1ParameterSpec.SHA384
            "SHA-512" -> MGF1ParameterSpec.SHA512
            else -> MGF1ParameterSpec.SHA256
        }
        return listOf(
            SignatureAlgorithm(providerName),
            SignatureAlgorithm(
                name = "RSASSA-PSS",
                parameters = PSSParameterSpec(digest, "MGF1", mgf, saltLength, 1),
            ),
        )
    }

    internal fun verifyCertificateChain(
        chain: List<X509Certificate>,
        anchors: List<X509Certificate>,
        nowMillis: Long,
    ): Boolean {
        val current = chain.firstOrNull() ?: return false
        if (!isValidAt(current, nowMillis)) return false
        if (current.basicConstraints >= 0) return false
        if (!allowsKeyUsage(current, KEY_USAGE_DIGITAL_SIGNATURE, requirePresent = true)) return false
        if (!hasAllowedSigningEku(current)) return false
        val remaining = chain.drop(1).toMutableList()
        var intermediatesBelow = 0
        var depth = 0

        fun verifyFrom(
            cert: X509Certificate,
            pool: List<X509Certificate>,
            below: Int,
            depthLeft: Int,
        ): Boolean {
            if (depthLeft <= 0) return false
            val issuerName = cert.issuerX500Principal
            // Check all matching trust anchors first (handles rotated/cross-signed roots sharing a Subject DN).
            if (anchors.any { anchor ->
                    anchor.subjectX500Principal == issuerName &&
                        isValidAt(anchor, nowMillis) &&
                        isCaCertificate(anchor, below) &&
                        verifySignedBy(cert, anchor)
                }
            ) {
                return true
            }
            // Self-signed root that is itself on the trust list.
            if (cert.subjectX500Principal == issuerName &&
                anchors.any { anchor ->
                    anchor.encoded.contentEquals(cert.encoded) &&
                        isValidAt(anchor, nowMillis) &&
                        isCaCertificate(anchor, below)
                }
            ) {
                return true
            }
            // Try every matching intermediate candidate sharing the issuer DN.
            for (i in pool.indices) {
                val candidate = pool[i]
                if (candidate.subjectX500Principal != issuerName) continue
                if (!isValidAt(candidate, nowMillis)) continue
                if (!isCaCertificate(candidate, below)) continue
                if (!verifySignedBy(cert, candidate)) continue
                val nextPool = pool.filterIndexed { idx, _ -> idx != i }
                if (verifyFrom(candidate, nextPool, below + 1, depthLeft - 1)) {
                    return true
                }
            }
            return false
        }

        return verifyFrom(current, remaining, intermediatesBelow, MAX_CHAIN_DEPTH)
    }

    private fun isValidAt(certificate: X509Certificate, nowMillis: Long): Boolean = try {
        certificate.checkValidity(Date(nowMillis))
        true
    } catch (_: Exception) {
        false
    }

    private fun isCaCertificate(certificate: X509Certificate, intermediatesBelow: Int): Boolean {
        val pathLen = certificate.basicConstraints
        if (pathLen < 0) return false
        if (pathLen < intermediatesBelow) return false
        return allowsKeyUsage(certificate, KEY_USAGE_KEY_CERT_SIGN)
    }

    private fun allowsKeyUsage(
        certificate: X509Certificate,
        index: Int,
        requirePresent: Boolean = false,
    ): Boolean {
        val keyUsage = try {
            certificate.keyUsage
        } catch (_: Exception) {
            return false
        } ?: return !requirePresent
        return index in keyUsage.indices && keyUsage[index]
    }

    private fun hasAllowedSigningEku(certificate: X509Certificate): Boolean {
        val eku = try {
            certificate.extendedKeyUsage
        } catch (_: Exception) {
            return false
        } ?: return false
        return eku.any { it in ALLOWED_SIGNING_EKU_OIDS }
    }

    /**
     * Extracts a bound RFC 3161 signing timestamp (`sigTst`) from the COSE unprotected header.
     *
     * Verifies that the embedded `TSTInfo` `messageImprint` matches the cryptographic digest of
     * [coseSignature] before accepting its `genTime` as the certificate validation timestamp.
     * Returns `null` when no valid, signature-bound timestamp token is present so verification
     * falls back to the caller-supplied `nowMillis`.
     */
    internal fun extractBoundTimestampMillis(
        unprotectedHeader: CborValue.MapValue?,
        coseSignature: ByteArray,
    ): Long? {
        if (unprotectedHeader == null || coseSignature.isEmpty()) return null
        val sigTst = (unprotectedHeader.value("sigTst") as? CborValue.MapValue) ?: return null
        val tstTokens = (sigTst.value("tstTokens") as? CborValue.ArrayValue) ?: return null
        for (tokenItem in tstTokens.items) {
            val tokenMap = tokenItem as? CborValue.MapValue ?: continue
            val derToken = tokenMap.value("val")?.asBytes() ?: continue
            val parsedTime = parseBoundTstInfoTimeMillis(derToken, coseSignature)
            if (parsedTime != null) return parsedTime
        }
        return null
    }

    internal fun parseBoundTstInfoTimeMillis(
        cmsDer: ByteArray,
        coseSignature: ByteArray,
    ): Long? {
        // Locate embedded RFC 3161 TSTInfo (OID 1.2.840.113549.1.9.16.1.4) octet string inside CMS SignedData.
        val tstInfoBytes = findDerOctetStringAfterOid(cmsDer, OID_ID_CT_TSTINFO_DER) ?: return null
        // TSTInfo ::= SEQUENCE { version INTEGER, policy OID, messageImprint MessageImprint,
        //                        serialNumber INTEGER, genTime GeneralizedTime, ... }
        val outer = readDerElement(tstInfoBytes, 0) ?: return null
        if (outer.tag != 0x30) return null
        var offset = outer.valueStart
        val end = outer.nextOffset

        val version = readDerElement(tstInfoBytes, offset) ?: return null
        if (version.tag != 0x02) return null
        offset = version.nextOffset

        val policy = readDerElement(tstInfoBytes, offset) ?: return null
        if (policy.tag != 0x06) return null
        offset = policy.nextOffset

        val messageImprint = readDerElement(tstInfoBytes, offset) ?: return null
        if (messageImprint.tag != 0x30) return null
        if (!verifyMessageImprint(tstInfoBytes, messageImprint, coseSignature)) return null
        offset = messageImprint.nextOffset

        val serialNumber = readDerElement(tstInfoBytes, offset) ?: return null
        if (serialNumber.tag != 0x02) return null
        offset = serialNumber.nextOffset

        if (offset >= end) return null
        val genTime = readDerElement(tstInfoBytes, offset) ?: return null
        if (genTime.tag != 0x18) return null
        val timeText = String(tstInfoBytes, genTime.valueStart, genTime.valueLength, Charsets.US_ASCII)
        return parseGeneralizedTimeMillis(timeText)
    }

    private fun verifyMessageImprint(
        data: ByteArray,
        imprintSeq: DerElement,
        coseSignature: ByteArray,
    ): Boolean {
        val algId = readDerElement(data, imprintSeq.valueStart) ?: return false
        if (algId.tag != 0x30) return false
        val algOid = readDerElement(data, algId.valueStart) ?: return false
        if (algOid.tag != 0x06) return false
        val oidBytes = data.copyOfRange(algOid.valueStart, algOid.valueStart + algOid.valueLength)
        val digestName = when {
            oidBytes.contentEquals(OID_SHA256_DER) -> "SHA-256"
            oidBytes.contentEquals(OID_SHA384_DER) -> "SHA-384"
            oidBytes.contentEquals(OID_SHA512_DER) -> "SHA-512"
            else -> return false
        }
        val hashedMsg = readDerElement(data, algId.nextOffset) ?: return false
        if (hashedMsg.tag != 0x04) return false
        val expectedDigest = data.copyOfRange(hashedMsg.valueStart, hashedMsg.valueStart + hashedMsg.valueLength)
        val actualDigest = MessageDigest.getInstance(digestName).digest(coseSignature)
        return MessageDigest.isEqual(actualDigest, expectedDigest)
    }

    private fun findDerOctetStringAfterOid(data: ByteArray, oidValueBytes: ByteArray): ByteArray? {
        val needle = ByteArray(2 + oidValueBytes.size).apply {
            this[0] = 0x06
            this[1] = oidValueBytes.size.toByte()
            oidValueBytes.copyInto(this, 2)
        }
        var searchFrom = 0
        while (searchFrom + needle.size < data.size) {
            val match = indexOfBytes(data, needle, searchFrom)
            if (match < 0) return null
            val afterOid = match + needle.size
            // Next element in EncapsulatedContentInfo is [0] EXPLICIT OCTET STRING
            val explicitCtx = readDerElement(data, afterOid)
            if (explicitCtx != null && explicitCtx.tag == 0xA0) {
                val octet = readDerElement(data, explicitCtx.valueStart)
                if (octet != null && octet.tag == 0x04) {
                    return data.copyOfRange(octet.valueStart, octet.valueStart + octet.valueLength)
                }
            }
            searchFrom = match + 1
        }
        return null
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
        val limit = haystack.size - needle.size
        outer@ for (i in fromIndex..limit) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private data class DerElement(
        val tag: Int,
        val valueStart: Int,
        val valueLength: Int,
        val nextOffset: Int,
    )

    private fun readDerElement(data: ByteArray, offset: Int): DerElement? {
        if (offset < 0 || offset + 2 > data.size) return null
        val tag = data[offset].toInt() and 0xFF
        val firstLen = data[offset + 1].toInt() and 0xFF
        val valueStart: Int
        val valueLength: Int
        if ((firstLen and 0x80) == 0) {
            valueStart = offset + 2
            valueLength = firstLen
        } else {
            val count = firstLen and 0x7F
            if (count == 0 || count > 4 || offset + 2 + count > data.size) return null
            var len = 0
            for (i in 0 until count) {
                len = (len shl 8) or (data[offset + 2 + i].toInt() and 0xFF)
            }
            if (len < 0) return null
            valueStart = offset + 2 + count
            valueLength = len
        }
        if (valueStart + valueLength > data.size) return null
        return DerElement(
            tag = tag,
            valueStart = valueStart,
            valueLength = valueLength,
            nextOffset = valueStart + valueLength,
        )
    }

    private fun parseGeneralizedTimeMillis(raw: String): Long? {
        if (!raw.endsWith("Z") || raw.length < 15) return null
        val core = raw.substring(0, 14)
        if (!core.all { it in '0'..'9' }) return null
        val formatter = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val baseMillis = runCatching { formatter.parse(core)?.time }.getOrNull() ?: return null
        return baseMillis
    }

    private fun verifySignedBy(certificate: X509Certificate, issuer: X509Certificate): Boolean = try {
        certificate.verify(issuer.publicKey)
        true
    } catch (_: Exception) {
        false
    }

    /** Legal entity from the signing certificate: organization first, common name second. */
    internal fun certificateDisplayName(certificate: X509Certificate): String? {
        val dn = runCatching {
            certificate.subjectX500Principal.getName(X500Principal.RFC2253)
        }.getOrNull() ?: return null
        return dnAttribute(dn, "O") ?: dnAttribute(dn, "CN")
    }

    internal fun dnAttribute(dn: String, type: String): String? {
        var start = 0
        var index = 0
        while (index <= dn.length) {
            val atEnd = index == dn.length
            val isSeparator = !atEnd && dn[index] == ',' && (index == 0 || dn[index - 1] != '\\')
            if (atEnd || isSeparator) {
                val part = dn.substring(start, index)
                val equals = part.indexOf('=')
                if (equals > 0 && part.substring(0, equals).trim().equals(type, ignoreCase = true)) {
                    return unescapeDnValue(part.substring(equals + 1)).takeIf { it.isNotBlank() }
                }
                start = index + 1
            }
            index++
        }
        return null
    }

    private fun unescapeDnValue(raw: String): String {
        val out = StringBuilder(raw.length)
        var index = 0
        while (index < raw.length) {
            val char = raw[index]
            if (char == '\\' && index + 1 < raw.length) {
                val next = raw[index + 1]
                if (isHexDigit(next) && index + 2 < raw.length && isHexDigit(raw[index + 2])) {
                    out.append(((hexDigit(next) shl 4) or hexDigit(raw[index + 2])).toChar())
                    index += 3
                    continue
                }
                out.append(next)
                index += 2
                continue
            }
            out.append(char)
            index++
        }
        return out.toString().trim()
    }

    private fun isHexDigit(char: Char): Boolean =
        char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'

    private fun hexDigit(char: Char): Int = when (char) {
        in '0'..'9' -> char - '0'
        in 'a'..'f' -> char - 'a' + 10
        in 'A'..'F' -> char - 'A' + 10
        else -> 0
    }

    private const val HEADER_ALG = 1L
    private const val HEADER_X5CHAIN = 33L
    private const val MAX_CHAIN_DEPTH = 8
    private const val DER_SEQUENCE_TAG = 0x30.toByte()
    private const val DER_INTEGER_TAG = 0x02
    private const val MAX_HASHED_ASSET_BYTES = 1024L * 1024L * 1024L
    private const val HASH_DATA_LABEL = "c2pa.hash.data"
    private const val HASH_ASSERTION_PREFIX = "c2pa.hash."
    private const val OWN_ASSERTIONS_URL_PREFIX = "self#jumbf=c2pa.assertions/"
    private const val KEY_USAGE_DIGITAL_SIGNATURE = 0
    private const val KEY_USAGE_KEY_CERT_SIGN = 5
    private val ALLOWED_SIGNING_EKU_OIDS = setOf(
        "1.3.6.1.5.5.7.3.4", // id-kp-emailProtection
        "1.3.6.1.5.5.7.3.36", // id-kp-documentSigning
    )
    // 1.2.840.113549.1.9.16.1.4 (id-ct-TSTInfo)
    private val OID_ID_CT_TSTINFO_DER = byteArrayOf(
        0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x09, 0x10, 0x01, 0x04,
    )
    // 2.16.840.1.101.3.4.2.1 (SHA-256), .2 (SHA-384), .3 (SHA-512)
    private val OID_SHA256_DER = byteArrayOf(0x60, 0x86.toByte(), 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01)
    private val OID_SHA384_DER = byteArrayOf(0x60, 0x86.toByte(), 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x02)
    private val OID_SHA512_DER = byteArrayOf(0x60, 0x86.toByte(), 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x03)
}

/**
 * Minimal JUMBF walker. A C2PA store nests manifests, and each manifest keeps its claim
 * and signature in sibling superboxes, so pairing has to happen per manifest level.
 */
internal object JumbfParser {

    data class Node(
        val label: String?,
        val cbor: ByteArray?,
        val children: List<Node>,
        /** Raw bytes of the box content (all child boxes, after the outer box header). */
        val content: ByteArray? = null,
    )

    fun findManifests(manifest: ByteArray): List<C2paVerifier.Manifest> {
        val roots = parseRoots(manifest) ?: return emptyList()
        val out = mutableListOf<C2paVerifier.Manifest>()
        collectManifests(roots, out, topLevel = true)
        return out
    }

    private fun parseRoots(data: ByteArray): List<Node>? {
        for (offset in FIXED_OFFSETS) {
            if (!isSuperBox(data, offset)) continue
            val nodes = parseBoxes(data, offset, data.size, depth = 0)
            if (nodes.isNotEmpty()) return nodes
        }
        val scanned = scanForSuperBox(data)
        if (scanned >= 0) {
            val nodes = parseBoxes(data, scanned, data.size, depth = 0)
            if (nodes.isNotEmpty()) return nodes
        }
        return null
    }

    /**
     * JUMBF normally starts at 0; ISO-BMFF `uuid` boxes prefix 16 bytes and unassembled
     * JPEG XT packets prefix 8. Anything else gets a bounded scan for an embedded store.
     */
    private fun scanForSuperBox(data: ByteArray): Int {
        val scanLimit = minOf(data.size - 8, MAX_EMBEDDED_SCAN_BYTES)
        var index = 0
        while (index < scanLimit) {
            if (data[index] == 'j'.code.toByte() &&
                data[index + 1] == 'u'.code.toByte() &&
                data[index + 2] == 'm'.code.toByte() &&
                data[index + 3] == 'b'.code.toByte()
            ) {
                val start = index - 4
                if (start >= 0 && isSuperBox(data, start)) return start
            }
            index++
        }
        return -1
    }

    private fun collectManifests(
        nodes: List<Node>,
        out: MutableList<C2paVerifier.Manifest>,
        topLevel: Boolean,
        ownerLabel: String? = null,
    ) {
        val claim = nodes.firstOrNull {
            it.label?.startsWith(CLAIM_LABEL_PREFIX) == true && it.cbor != null
        }?.cbor
        val signature = nodes.firstOrNull {
            it.label == SIGNATURE_LABEL && it.cbor != null
        }?.cbor
        val isManifestLevel = claim != null && signature != null
        if (isManifestLevel) {
            out.add(
                C2paVerifier.Manifest(
                    claim = claim,
                    signature = signature,
                    assertions = collectAssertions(nodes),
                    isTopLevel = topLevel,
                    label = ownerLabel,
                ),
            )
        }
        // Nested manifests found inside a manifest's assertions belong to ingredients, not to
        // the asset being inspected.
        val childTopLevel = if (isManifestLevel) false else topLevel
        for (node in nodes) {
            collectManifests(node.children, out, childTopLevel, ownerLabel = node.label)
        }
    }

    /**
     * Collects the assertion boxes that are direct children of this manifest's `c2pa.assertions`
     * container, preserving each assertion's raw content bytes for claim hash verification.
     */
    private fun collectAssertions(nodes: List<Node>): List<C2paVerifier.Assertion> {
        val container = nodes.firstOrNull { it.label == ASSERTIONS_LABEL } ?: return emptyList()
        return container.children.mapNotNull { child ->
            val label = child.label ?: return@mapNotNull null
            val content = child.content ?: return@mapNotNull null
            C2paVerifier.Assertion(label = label, cbor = child.cbor, content = content)
        }
    }

    private fun isSuperBox(data: ByteArray, offset: Int): Boolean {
        if (offset < 0 || offset + 8 > data.size) return false
        val type = String(data, offset + 4, 4, Charsets.ISO_8859_1)
        return type == "jumb" || type == "c2pa"
    }

    private fun parseBoxes(
        data: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
    ): List<Node> {
        if (depth > MAX_DEPTH) return emptyList()
        val nodes = mutableListOf<Node>()
        var index = start
        while (index + 8 <= end) {
            val declaredSize = uint32(data, index)
            val type = String(data, index + 4, 4, Charsets.ISO_8859_1)
            var headerLength = 8
            var size = declaredSize
            if (declaredSize == 1L) {
                if (index + 16 > end) break
                size = uint64(data, index + 8)
                headerLength = 16
            } else if (declaredSize == 0L) {
                size = (end - index).toLong()
            }
            if (size < headerLength || index + size > end) break
            val boxEnd = (index + size).toInt()

            if (type == "jumb" || type == "c2pa") {
                var label: String? = null
                var cbor: ByteArray? = null
                val children = mutableListOf<Node>()
                var child = index + headerLength
                while (child + 8 <= boxEnd) {
                    val childSize = uint32(data, child)
                    val childType = String(data, child + 4, 4, Charsets.ISO_8859_1)
                    var childHeader = 8
                    var resolved = childSize
                    if (childSize == 1L) {
                        if (child + 16 > boxEnd) break
                        resolved = uint64(data, child + 8)
                        childHeader = 16
                    } else if (childSize == 0L) {
                        resolved = (boxEnd - child).toLong()
                    }
                    if (resolved < childHeader || child + resolved > boxEnd) break
                    val childEnd = (child + resolved).toInt()

                    when (childType) {
                        "jumd" -> label = readLabel(data, child + childHeader, childEnd)
                        "cbor" -> cbor = data.copyOfRange(child + childHeader, childEnd)
                        "jumb" -> children.addAll(
                            parseBoxes(data, child, childEnd, depth + 1),
                        )
                    }
                    child = childEnd
                }
                nodes.add(
                    Node(
                        label = label,
                        cbor = cbor,
                        children = children,
                        content = data.copyOfRange(index + headerLength, boxEnd),
                    ),
                )
            }
            index = boxEnd
        }
        return nodes
    }

    /** `jumd` payload: 16-byte type UUID, label/ID presence bits, then a NUL-terminated label. */
    private fun readLabel(data: ByteArray, start: Int, end: Int): String? {
        if (start + 17 > end) return null
        val presence = data[start + 16].toInt() and 0xFF
        if (presence and LABEL_PRESENT_BIT == 0) return null
        var cursor = start + 17
        val bytes = ByteArray(end - cursor)
        var length = 0
        while (cursor < end && data[cursor] != 0.toByte()) {
            bytes[length++] = data[cursor]
            cursor++
        }
        if (length == 0) return null
        return String(bytes, 0, length, Charsets.UTF_8)
    }

    private fun uint32(data: ByteArray, offset: Int): Long =
        ((data[offset].toInt() and 0xFF).toLong() shl 24) or
            ((data[offset + 1].toInt() and 0xFF).toLong() shl 16) or
            ((data[offset + 2].toInt() and 0xFF).toLong() shl 8) or
            (data[offset + 3].toInt() and 0xFF).toLong()

    private fun uint64(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in offset until offset + 8) {
            value = (value shl 8) or (data[index].toLong() and 0xFF)
        }
        return value
    }

    private val FIXED_OFFSETS = intArrayOf(0, 8, 16)
    private const val MAX_DEPTH = 6
    private const val LABEL_PRESENT_BIT = 0x02
    private const val MAX_EMBEDDED_SCAN_BYTES = 1024 * 1024
    private const val CLAIM_LABEL_PREFIX = "c2pa.claim"
    private const val SIGNATURE_LABEL = "c2pa.signature"
    private const val ASSERTIONS_LABEL = "c2pa.assertions"
}
