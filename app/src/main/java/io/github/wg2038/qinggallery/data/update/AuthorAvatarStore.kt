package io.github.wg2038.qinggallery.data.update

import android.content.Context
import android.graphics.BitmapFactory
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class AuthorAvatarState(
    val file: File? = null,
    val version: Long = 0L,
    val isRefreshing: Boolean = false,
)

/**
 * Persistent local disk store for the developer avatar (`filesDir/about_cache/author_avatar.img`).
 *
 * - [ensureLoadedOnce] reads directly from disk without network traffic whenever a fresh, valid
 *   cached file is present, downloading if absent, invalid, or stale (>24h).
 * - [forceRefresh] re-downloads over HTTPS (trying CDN endpoint first, then fallback URL),
 *   validates image bytes, atomically replaces the file, and bumps [AuthorAvatarState.version];
 *   failures silently preserve any existing valid local file.
 */
class AuthorAvatarStore internal constructor(
    context: Context,
    private val dispatchers: DispatcherProvider,
    private val avatarUrls: List<String>,
    private val byteFetcher: suspend (String) -> ByteArray?,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    internal constructor(
        context: Context,
        dispatchers: DispatcherProvider,
        avatarUrl: String,
        byteFetcher: suspend (String) -> ByteArray?,
    ) : this(
        context = context,
        dispatchers = dispatchers,
        avatarUrls = listOf(avatarUrl),
        byteFetcher = byteFetcher,
    )

    constructor(
        context: Context,
        dispatchers: DispatcherProvider,
    ) : this(
        context = context,
        dispatchers = dispatchers,
        avatarUrls = listOf(
            QingRepoConfig.AUTHOR_AVATAR_CDN_URL,
            QingRepoConfig.AUTHOR_AVATAR_URL,
        ),
        byteFetcher = { url -> downloadHttpsBytes(url, dispatchers) },
    )

    private val cacheDir = File(context.applicationContext.filesDir, AVATAR_CACHE_DIR_NAME)
    private val avatarFile = File(cacheDir, AVATAR_FILE_NAME)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(AuthorAvatarState())
    val state: StateFlow<AuthorAvatarState> = _state.asStateFlow()

    suspend fun ensureLoadedOnce() {
        mutex.withLock {
            val existing = withContext(dispatchers.io) {
                avatarFile.takeIf { it.exists() && it.length() > 0L && isValidImageFile(it) }
            }
            if (existing != null) {
                _state.update { current ->
                    if (current.file == existing && current.version > 0L) {
                        current
                    } else {
                        current.copy(
                            file = existing,
                            version = maxOf(1L, current.version),
                        )
                    }
                }
                val ageMs = clockMillis() - existing.lastModified()
                if (ageMs in 0L..AVATAR_STALE_MS) {
                    return
                }
            }
            downloadAndPersistLocked()
        }
    }

    suspend fun forceRefresh() {
        mutex.withLock {
            downloadAndPersistLocked()
        }
    }

    private suspend fun downloadAndPersistLocked() {
        _state.update { it.copy(isRefreshing = true) }
        try {
            var validBytes: ByteArray? = null
            for (url in avatarUrls) {
                currentCoroutineContext().ensureActive()
                val candidate = try {
                    byteFetcher(url)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (candidate != null && isValidImageBytes(candidate)) {
                    validBytes = candidate
                    break
                }
            }
            val bytes = validBytes ?: return

            val saved = try {
                withContext(dispatchers.io) {
                    writeAtomically(cacheDir, avatarFile, bytes)
                    avatarFile
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: return

            _state.update { current ->
                AuthorAvatarState(
                    file = saved,
                    version = current.version + 1L,
                    isRefreshing = false,
                )
            }
        } finally {
            _state.update { it.copy(isRefreshing = false) }
        }
    }

    internal companion object {
        const val AVATAR_CACHE_DIR_NAME = "about_cache"
        const val AVATAR_FILE_NAME = "author_avatar.img"
        const val MAX_AVATAR_BYTES = 5 * 1024 * 1024
        const val AVATAR_STALE_MS = 24L * 60L * 60L * 1000L
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_REDIRECTS = 5
        private const val BUFFER_BYTES = 8 * 1024
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal suspend fun downloadHttpsBytes(
            urlString: String,
            dispatchers: DispatcherProvider,
        ): ByteArray? = withContext(dispatchers.io) {
            var currentUrl = urlString
            var redirects = 0
            while (redirects <= MAX_REDIRECTS) {
                currentCoroutineContext().ensureActive()
                val parsed = try {
                    URL(currentUrl)
                } catch (_: Throwable) {
                    return@withContext null
                }
                if (!parsed.protocol.equals("https", ignoreCase = true)) {
                    return@withContext null
                }

                val connection = try {
                    parsed.openConnection() as? HttpURLConnection
                } catch (_: Throwable) {
                    null
                } ?: return@withContext null

                try {
                    connection.connectTimeout = CONNECT_TIMEOUT_MS
                    connection.readTimeout = READ_TIMEOUT_MS
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("User-Agent", "QingGallery-Android")
                    connection.setRequestProperty(
                        "Accept",
                        "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8",
                    )

                    val status = connection.responseCode
                    if (status in REDIRECT_CODES) {
                        val location = connection.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                            ?: return@withContext null
                        val nextUrl = URL(parsed, location)
                        if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                            return@withContext null
                        }
                        currentUrl = nextUrl.toString()
                        redirects++
                        continue
                    }

                    if (status !in 200..299) {
                        return@withContext null
                    }

                    val contentLength = connection.contentLengthLong
                    if (contentLength > MAX_AVATAR_BYTES) {
                        return@withContext null
                    }

                    val buffer = ByteArray(BUFFER_BYTES)
                    val output = ByteArrayOutputStream(
                        if (contentLength in 1..MAX_AVATAR_BYTES) contentLength.toInt() else BUFFER_BYTES,
                    )
                    var totalBytes = 0
                    connection.inputStream.use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            totalBytes += read
                            if (totalBytes > MAX_AVATAR_BYTES) {
                                return@withContext null
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                    return@withContext output.toByteArray()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    return@withContext null
                } finally {
                    connection.disconnect()
                }
            }
            null
        }

        internal fun isValidImageFile(file: File): Boolean = runCatching {
            val opts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth > 0 && opts.outHeight > 0
        }.getOrDefault(false)

        internal fun isValidImageBytes(bytes: ByteArray): Boolean {
            if (bytes.isEmpty() || bytes.size > MAX_AVATAR_BYTES) return false
            if (!hasSupportedImageHeader(bytes)) return false
            val opts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            return opts.outWidth > 0 && opts.outHeight > 0
        }

        private fun hasSupportedImageHeader(bytes: ByteArray): Boolean {
            // PNG
            if (
                bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() &&
                bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() &&
                bytes[7] == 0x0A.toByte()
            ) {
                return true
            }
            // JPEG
            if (
                bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) {
                return true
            }
            // GIF87a / GIF89a
            if (
                bytes.size >= 6 &&
                bytes[0] == 'G'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == '8'.code.toByte() &&
                (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
                bytes[5] == 'a'.code.toByte()
            ) {
                return true
            }
            // WebP (RIFF....WEBP)
            if (
                bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            ) {
                return true
            }
            // BMP
            if (bytes.size >= 2 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
                return true
            }
            // HEIF / AVIF (ISO-BMFF ftyp box)
            if (
                bytes.size >= 12 &&
                bytes[4] == 'f'.code.toByte() &&
                bytes[5] == 't'.code.toByte() &&
                bytes[6] == 'y'.code.toByte() &&
                bytes[7] == 'p'.code.toByte()
            ) {
                return true
            }
            return false
        }

        private fun writeAtomically(
            cacheDir: File,
            targetFile: File,
            bytes: ByteArray,
        ) {
            cacheDir.mkdirs()
            val tempFile = File(cacheDir, "${targetFile.name}.tmp")
            try {
                FileOutputStream(tempFile).use { out ->
                    out.write(bytes)
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                try {
                    Files.move(
                        tempFile.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: Throwable) {
                    Files.move(
                        tempFile.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            } catch (t: Throwable) {
                tempFile.delete()
                throw t
            }
        }
    }
}
