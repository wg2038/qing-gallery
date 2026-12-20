package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import java.io.InputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference

/**
 * Bundled snapshot of the C2PA trust list (trust anchors that may issue claim-signing
 * certificates). Keeping the anchors on-device is what turns a mere "manifest present"
 * into "signature verified by a trusted issuer", without any network call.
 *
 * Source: c2pa-org/conformance-public, `trust-list/C2PA-TRUST-LIST.json` (CC BY 4.0).
 * Regenerate [ASSET_NAME] from that file when the list is updated.
 */
internal object C2paTrustStore {

    private const val ASSET_NAME = "c2pa_trust_anchors.txt"

    private val anchorsRef = AtomicReference<List<X509Certificate>?>(null)

    /** Loads the bundled anchors once per process; safe to call from any thread. */
    fun ensureLoaded(context: Context) {
        if (anchorsRef.get() != null) return
        synchronized(this) {
            if (anchorsRef.get() != null) return
            val loaded = try {
                context.applicationContext.assets.open(ASSET_NAME).use(::load)
            } catch (_: Exception) {
                emptyList()
            }
            anchorsRef.set(loaded)
        }
    }

    /** Test hook: parses anchors from an already-open stream. */
    internal fun loadFrom(stream: InputStream) {
        anchorsRef.set(stream.use(::load))
    }

    internal fun anchors(): List<X509Certificate> = anchorsRef.get() ?: emptyList()

    private fun load(stream: InputStream): List<X509Certificate> {
        val factory = CertificateFactory.getInstance("X.509")
        val anchors = mutableListOf<X509Certificate>()
        stream.bufferedReader().forEachLine { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) return@forEachLine
            val encoded = trimmed.substringAfter('\t', trimmed).trim()
            if (encoded.isEmpty()) return@forEachLine
            try {
                val der = Base64.getDecoder().decode(encoded)
                (factory.generateCertificate(der.inputStream()) as? X509Certificate)
                    ?.let(anchors::add)
            } catch (_: Exception) {
                // A broken row must not disable the whole trust store.
            }
        }
        return anchors
    }
}
