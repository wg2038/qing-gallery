package io.github.wg2038.qinggallery.data.media

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight Coil 3 HTTP/HTTPS fetcher built on [HttpURLConnection] with cross-host
 * redirect support (e.g., `github.com/<user>.png` -> `avatars.githubusercontent.com`).
 */
class HttpUrlCoilFetcher(
    private val urlString: String,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        var currentUrl = urlString
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val connection = (URL(currentUrl).openConnection() as? HttpURLConnection) ?: return@withContext null
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "QingGallery-Android")
                connection.setRequestProperty("Accept", "image/*")

                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                        ?: return@withContext null
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }

                if (status !in 200..299) {
                    return@withContext null
                }

                val bytes = connection.inputStream.use { it.readBytes() }
                val mimeType = connection.contentType?.substringBefore(';')?.trim()?.ifBlank { null }
                val buffer = Buffer().write(bytes)
                return@withContext SourceFetchResult(
                    source = ImageSource(source = buffer, fileSystem = options.fileSystem),
                    mimeType = mimeType,
                    dataSource = DataSource.NETWORK,
                )
            } finally {
                connection.disconnect()
            }
        }
        null
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(
            data: Uri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            val scheme = data.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            return HttpUrlCoilFetcher(urlString = data.toString(), options = options)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 8_000
        const val MAX_REDIRECTS = 5
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
