package com.github.dm17ryk.smartaikeyboard.llm.catalog

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** A GET request: [headers] besides those the client adds itself. */
data class HttpRequest(val url: String, val headers: Map<String, String> = emptyMap(), val method: String = "GET")

/** An answer: its status, its headers (names in lower case) and its body, read once. Close it. */
class HttpResponse(
    val code: Int,
    val headers: Map<String, String>,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : Closeable {
    fun header(name: String): String? = headers[name.lowercase()]

    /** The body's length, or -1 when the server did not say. */
    val contentLength: Long get() = header("content-length")?.toLongOrNull() ?: -1

    fun text(): String = body.use { it.readBytes().toString(Charsets.UTF_8) }

    override fun close() {
        try {
            body.close()
        } finally {
            onClose()
        }
    }
}

/** How the catalogue and the downloader reach the network; tests give a fake one. */
fun interface HttpClient {
    /** Throws [IOException] when there is no answer (no network, a lost connection, a refused link). */
    fun open(request: HttpRequest): HttpResponse
}

/**
 * [HttpClient] over HttpURLConnection, https only (#327). Redirects are followed here, not by the
 * connection, so each hop is checked: it must stay on https, and the Hugging Face token ([token]) goes
 * only to huggingface.co itself, never to the file storage a download is sent on to. With
 * [sameHostOnly] (the language packs, #945) a redirect to another host is refused, but for [exception].
 */
class HttpsClient(
    private val token: () -> String? = { null },
    private val sameHostOnly: Boolean = false,
    private val exception: Https.Redirect? = null,
) : HttpClient {
    override fun open(request: HttpRequest): HttpResponse {
        var url = request.url
        repeat(MAX_REDIRECTS + 1) {
            val target = Https.checked(url)
            val conn = (target.openConnection() as HttpURLConnection).apply {
                requestMethod = request.method
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                request.headers.forEach { (k, v) -> setRequestProperty(k, v) }
                Https.authorization(target, token())?.let { setRequestProperty("Authorization", it) }
            }
            val code = conn.responseCode
            if (code in REDIRECTS) {
                val location = conn.getHeaderField("Location") ?: throw IOException("redirect without a location")
                conn.disconnect()
                url = Https.redirect(target, location, sameHostOnly, exception)
                return@repeat
            }
            val headers = conn.headerFields.filterKeys { it != null }
                .mapKeys { it.key.lowercase() }.mapValues { it.value.lastOrNull().orEmpty() }
            val body = (if (code >= HttpURLConnection.HTTP_BAD_REQUEST) conn.errorStream else conn.inputStream)
                ?: java.io.ByteArrayInputStream(ByteArray(0))
            return HttpResponse(code, headers, body) { conn.disconnect() }
        }
        throw IOException("too many redirects")
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private const val CONNECT_TIMEOUT_MS = 15_000
        /** A stalled download reads nothing for this long before it counts as a lost connection. */
        private const val READ_TIMEOUT_MS = 30_000
        private const val USER_AGENT = "Typegrain-keyboard"
    }
}

/** The rules every request follows: https only, and the token for Hugging Face's own host only. */
object Https {
    const val HF_HOST = "huggingface.co"

    /** [url] as a URL, or an [IOException] when it is not an https link. */
    fun checked(url: String): URL {
        val parsed = try {
            URL(url)
        } catch (e: java.net.MalformedURLException) {
            throw IOException("not a link: $url", e)
        }
        if (!parsed.protocol.equals("https", ignoreCase = true) || parsed.host.isNullOrEmpty()) {
            throw IOException("only https links are used")
        }
        return parsed
    }

    /** A redirect that may leave its host (#1040): from an address that is [folder] and a file name, to exactly the host [to]. */
    class Redirect(private val folder: String, private val to: String) {
        internal fun allows(from: URL, next: URL): Boolean {
            val file = from.toString().removePrefix(folder)
            return from.toString().startsWith(folder) && FILE_NAME.matches(file) &&
                next.host.equals(to, ignoreCase = true) && port(next) == HTTPS_PORT && next.userInfo == null
        }

        private companion object {
            val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
            const val HTTPS_PORT = 443
        }
    }

    /**
     * The address a redirect from [from] to [location] leads to, or an [IOException] when it is not an
     * https link or, with [sameHostOnly], on another host or port and not what [exception] allows.
     */
    fun redirect(from: URL, location: String, sameHostOnly: Boolean, exception: Redirect? = null): String {
        val next = checked(URL(from, location).toString())
        val sameHost = next.host.equals(from.host, ignoreCase = true) && port(next) == port(from)
        if (sameHostOnly && !sameHost && exception?.allows(from, next) != true) throw IOException("a redirect to another host")
        return next.toString()
    }

    private fun port(url: URL): Int = if (url.port == -1) url.defaultPort else url.port

    /** Whether [url] is an https link with a host. */
    fun isHttps(url: String): Boolean = try {
        checked(url)
        true
    } catch (e: IOException) {
        false
    }

    /** The Authorization header for [target]: the token for huggingface.co, nothing for any other host. */
    fun authorization(target: URL, token: String?): String? =
        if (!token.isNullOrBlank() && target.host.equals(HF_HOST, ignoreCase = true)) "Bearer ${token.trim()}" else null
}
