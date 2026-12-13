package com.github.dm17ryk.smartaikeyboard.update

import com.github.dm17ryk.smartaikeyboard.debug.GithubRedirect
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Requests to GitHub's REST API, shared by Debug mode's sync (DebugSync, with the debug repository's
 * token) and the release updates (#335, with no token at all: the public repository's releases need
 * none). GitHub's redirects (#307) are followed by hand, the same request sent again to the new
 * address; the token and GitHub's headers go only to https://api.github.com ([GithubRedirect.sendsToken]),
 * never to the storage a release asset is served from. A redirect to plain http stops the request (#363).
 */
class GithubHttp(private val token: String?) {

    /** Sends [method] with [body] to [url]: the answer's code and text. */
    fun request(method: String, url: String, body: String? = null): Pair<Int, String> {
        val conn = exchange(method, url, body)
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Downloads the release asset at [url] (`.../releases/assets/<id>`) into [to]. More than [maxBytes]
     * stops it with an IOException, and the partial file is deleted.
     */
    fun download(url: String, to: File, maxBytes: Long = Long.MAX_VALUE) {
        val conn = exchange("GET", url, accept = OCTET_STREAM)
        try {
            if (conn.responseCode != 200) throw IOException("download answered ${conn.responseCode}")
            conn.inputStream.use { input -> to.outputStream().use { out -> copyAtMost(input, out, maxBytes) } }
        } catch (e: IOException) {
            to.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    /** A small release asset at [url] as text, at most [maxBytes]. */
    fun downloadText(url: String, maxBytes: Int): String {
        val conn = exchange("GET", url, accept = OCTET_STREAM)
        try {
            if (conn.responseCode != 200) throw IOException("download answered ${conn.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            conn.inputStream.use { copyAtMost(it, out, maxBytes.toLong()) }
            return out.toString(Charsets.UTF_8.name())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Sends [method] with [body] to [url] and answers with the connection, its answer not yet read
     * (the caller disconnects it). A repository moved to another owner keeps working under its old
     * name, and the token never leaves api.github.com.
     */
    fun exchange(method: String, url: String, body: String? = null, accept: String = GITHUB_JSON): HttpURLConnection {
        var target = URL(url)
        repeat(GithubRedirect.MAX + 1) {
            val conn = open(method, target, accept)
            val code = try {
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                conn.responseCode
            } catch (e: IOException) {
                conn.disconnect()
                throw e
            }
            if (!GithubRedirect.isRedirect(code)) return conn
            val next = GithubRedirect.next(target, conn.getHeaderField("Location"))
            conn.disconnect()
            target = next ?: throw IOException("GitHub answered $code without a new https address")
        }
        throw IOException("GitHub redirected more than ${GithubRedirect.MAX} times")
    }

    /** A connection to [url] that follows no redirect by itself; GitHub's headers (and the token, if any) to the API only. */
    private fun open(method: String, url: URL, accept: String) = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        instanceFollowRedirects = false
        if (GithubRedirect.sendsToken(url)) {
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", accept)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
    }

    private fun copyAtMost(input: java.io.InputStream, out: java.io.OutputStream, maxBytes: Long) {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            total += n
            if (total > maxBytes) throw IOException("the download is larger than $maxBytes bytes")
            out.write(buffer, 0, n)
        }
    }

    companion object {
        const val TIMEOUT_MS = 20_000
        const val GITHUB_JSON = "application/vnd.github+json"
        private const val OCTET_STREAM = "application/octet-stream"
        private const val BUFFER = 64 * 1024
    }
}
