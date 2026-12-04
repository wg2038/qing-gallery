package io.github.wg2038.qinggallery.data.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.net.Uri
import io.github.wg2038.qinggallery.domain.model.FaceModelState
import io.github.wg2038.qinggallery.domain.usecase.FaceAlignmentMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/**
 * Manages the on-device InsightFace MobileFaceNet (`w600k_mbf.onnx`) artifact inside app-private
 * `filesDir/ai_models/`, supporting multi-mirror CDN download, strict SHA-256 verification,
 * and offline SAF `.onnx` file import.
 */
class FaceModelManager(
    private val context: Context,
) {
    private val modelDir = File(context.filesDir, "ai_models").apply { mkdirs() }
    private val modelFile = File(modelDir, MODEL_FILENAME)
    private val cancelRequested = AtomicBoolean(false)
    private var cachedSession: OrtSession? = null

    private val _state = MutableStateFlow(readInitialState())
    val state: StateFlow<FaceModelState> = _state.asStateFlow()

    val isModelReady: Boolean
        get() = _state.value is FaceModelState.Ready && modelFile.exists() && modelFile.length() > 100_000L

    private fun readInitialState(): FaceModelState {
        return if (modelFile.exists() && modelFile.length() > 100_000L) {
            FaceModelState.Ready(
                fileSizeBytes = modelFile.length(),
                sha256Short = EXPECTED_SHA256.take(12),
            )
        } else {
            FaceModelState.NotInstalled
        }
    }

    @Synchronized
    fun getOrCreateSession(): OrtSession? {
        cachedSession?.let { return it }
        if (!modelFile.exists()) return null
        return runCatching {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            env.createSession(modelFile.absolutePath, opts).also { cachedSession = it }
        }.getOrNull()
    }

    @Synchronized
    private fun closeSession() {
        runCatching { cachedSession?.close() }
        cachedSession = null
    }

    fun cancelDownload() {
        cancelRequested.set(true)
    }

    suspend fun deleteModel() = withContext(Dispatchers.IO) {
        closeSession()
        runCatching { modelFile.delete() }
        _state.value = FaceModelState.NotInstalled
    }

    suspend fun downloadFromMirrors(): Boolean = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        val tmpFile = File(modelDir, "$MODEL_FILENAME.download_tmp")
        var lastError = "Network download failed"

        for (mirror in MIRRORS) {
            if (cancelRequested.get()) {
                _state.value = FaceModelState.NotInstalled
                tmpFile.delete()
                return@withContext false
            }
            _state.value = FaceModelState.Downloading(mirrorLabel = mirror.label, progressPercent = 0)
            val attempt = runCatching {
                downloadWithRedirects(mirror.url, mirror.label, tmpFile)
                _state.value = FaceModelState.Verifying
                val actualSha = computeSha256(tmpFile)
                check(actualSha.equals(EXPECTED_SHA256, ignoreCase = true)) {
                    "SHA-256 mismatch (got ${actualSha.take(10)})"
                }
                validateOnnxTensorSchema(tmpFile)
                closeSession()
                if (modelFile.exists()) modelFile.delete()
                check(tmpFile.renameTo(modelFile)) { "Failed to persist verified model" }
                _state.value = FaceModelState.Ready(
                    fileSizeBytes = modelFile.length(),
                    sha256Short = actualSha.take(12),
                )
            }
            if (attempt.isSuccess) {
                return@withContext true
            }
            lastError = attempt.exceptionOrNull()?.message ?: lastError
            tmpFile.delete()
        }

        _state.value = if (cancelRequested.get()) {
            FaceModelState.NotInstalled
        } else {
            FaceModelState.Error(lastError)
        }
        false
    }

    suspend fun importLocalModel(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        _state.value = FaceModelState.Verifying
        val tmpFile = File(modelDir, "$MODEL_FILENAME.import_tmp")
        return@withContext runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpFile).use { out ->
                    input.copyTo(out)
                }
            } ?: error("Unable to read selected file")

            check(tmpFile.length() > 100_000L) { "File too small to be valid ONNX model" }
            val sha = computeSha256(tmpFile)
            validateOnnxTensorSchema(tmpFile)
            closeSession()
            if (modelFile.exists()) modelFile.delete()
            check(tmpFile.renameTo(modelFile)) { "Failed to save imported ONNX model" }
            _state.value = FaceModelState.Ready(
                fileSizeBytes = modelFile.length(),
                sha256Short = sha.take(12),
            )
            true
        }.getOrElse { exc ->
            tmpFile.delete()
            _state.value = FaceModelState.Error(exc.message ?: "Invalid ONNX model file")
            false
        }
    }

    private suspend fun downloadWithRedirects(
        startUrl: String,
        mirrorLabel: String,
        destFile: File,
    ) {
        var currentUrl = startUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        try {
            while (true) {
                coroutineContext.ensureActive()
                check(!cancelRequested.get()) { "Cancelled" }
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 25_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "QingGallery-Android")
                }
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: error("Redirect missing Location")
                    c.disconnect()
                    check(++redirects <= 6) { "Too many HTTP redirects" }
                    currentUrl = URL(URL(currentUrl), loc).toString()
                } else {
                    conn = c
                    break
                }
            }

            val activeConn = conn
            check(activeConn.responseCode in 200..299) { "HTTP ${activeConn.responseCode}" }
            val expectedLen = activeConn.contentLengthLong
                .takeIf { it > 0L }
                ?: EXPECTED_APPROX_SIZE_BYTES

            activeConn.inputStream.use { input ->
                streamToFile(input, destFile, expectedLen, mirrorLabel)
            }
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun streamToFile(
        input: InputStream,
        destFile: File,
        expectedLen: Long,
        mirrorLabel: String,
    ) {
        val buf = ByteArray(32 * 1024)
        var total = 0L
        var lastPct = -1
        FileOutputStream(destFile).use { out ->
            while (true) {
                coroutineContext.ensureActive()
                check(!cancelRequested.get()) { "Cancelled" }
                val read = input.read(buf)
                if (read < 0) break
                out.write(buf, 0, read)
                total += read
                val pct = ((total * 100L) / expectedLen).toInt().coerceIn(0, 99)
                if (pct != lastPct) {
                    lastPct = pct
                    _state.value = FaceModelState.Downloading(mirrorLabel, pct)
                }
            }
        }
    }

    private fun validateOnnxTensorSchema(file: File) {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions()
        env.createSession(file.absolutePath, opts).use { session ->
            val firstInput = session.inputInfo.values.firstOrNull()?.info as? TensorInfo
                ?: error("Missing ONNX tensor input")
            val inShape = firstInput.shape
            check(
                inShape.size == 4 &&
                    inShape[1] == 3L &&
                    inShape[2] == FaceAlignmentMath.ALIGNED_FACE_SIZE.toLong() &&
                    inShape[3] == FaceAlignmentMath.ALIGNED_FACE_SIZE.toLong(),
            ) {
                "Unsupported input shape ${inShape.contentToString()} (expected [*,3,112,112])"
            }
            val firstOutput = session.outputInfo.values.firstOrNull()?.info as? TensorInfo
                ?: error("Missing ONNX tensor output")
            val outShape = firstOutput.shape
            check(outShape.lastOrNull() == FaceAlignmentMath.EMBEDDING_DIM.toLong()) {
                "Unsupported embedding dim ${outShape.contentToString()} (expected 512)"
            }
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private data class ModelMirror(val label: String, val url: String)

    companion object {
        private const val MODEL_FILENAME = "w600k_mbf.onnx"
        const val EXPECTED_SHA256 = "9cc6e4a75f0e2bf0b1aed94578f144d15175f357bdc05e815e5c4a02b319eb4f"
        private const val EXPECTED_APPROX_SIZE_BYTES = 13_616_099L

        private val MIRRORS = listOf(
            ModelMirror(
                label = "HF Mirror (CN)",
                url = "https://hf-mirror.com/WePrompt/buffalo_sc/resolve/main/w600k_mbf.onnx",
            ),
            ModelMirror(
                label = "HuggingFace Direct",
                url = "https://huggingface.co/WePrompt/buffalo_sc/resolve/main/w600k_mbf.onnx",
            ),
            ModelMirror(
                label = "HF Mirror (Backup)",
                url = "https://hf-mirror.com/deepghs/insightface/resolve/main/buffalo_sc/w600k_mbf.onnx",
            ),
        )
    }
}
