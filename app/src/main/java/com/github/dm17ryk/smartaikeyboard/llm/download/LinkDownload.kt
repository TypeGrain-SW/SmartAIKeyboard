package com.github.dm17ryk.smartaikeyboard.llm.download

import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Https
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpRequest
import com.github.dm17ryk.smartaikeyboard.llm.Gguf
import java.io.IOException
import java.net.URLDecoder

/**
 * "Add your own" from a link (#327): the link is read, its size asked for before anything downloads,
 * and then it goes through the same downloader as the catalogue.
 */
object LinkDownload {
    /** Why a link cannot be used; the link dialog words it (#775). */
    enum class Problem { EMPTY, NOT_HTTPS }

    /** Why a link cannot be used, or null. */
    fun problem(url: String): Problem? = when {
        url.isBlank() -> Problem.EMPTY
        !Https.isHttps(url) -> Problem.NOT_HTTPS
        else -> null
    }

    /**
     * The link to download: a Hugging Face page of a file (".../blob/<rev>/x.gguf") becomes its
     * download link (".../resolve/<rev>/x.gguf"); anything else stays as it is.
     */
    fun normalize(url: String): String {
        val trimmed = url.trim()
        if (!Https.isHttps(trimmed)) return trimmed
        val host = Https.checked(trimmed).host
        return if (host.equals(Https.HF_HOST, ignoreCase = true)) trimmed.replaceFirst("/blob/", "/resolve/") else trimmed
    }

    /**
     * The file's name, from the link's last part ("x.gguf"), without its query. Escapes ("%20") are
     * decoded; a "+" stays a plus (it is a space only in a query), and a link with a "%" that starts no
     * escape keeps its name as written.
     */
    fun fileName(url: String): String {
        val path = Https.checked(url).path.substringAfterLast('/')
        val name = try {
            URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")
        } catch (e: IllegalArgumentException) {
            path
        }
        return name.ifEmpty { "model.gguf" }
    }

    /** What the queue is asked to download for [url], [sizeBytes] long (-1 when the server did not say). */
    fun request(url: String, sizeBytes: Long): DownloadQueue.Request {
        val file = fileName(url)
        return DownloadQueue.Request(
            name = CatalogModel.displayName(file.removeSuffix(".gguf")), fileName = file, url = url, totalBytes = sizeBytes,
            quant = Gguf.quantInName(file).orEmpty(),
        )
    }

    /** The file's size from a HEAD request, or -1 when the server does not say. Blocks; throws when there is no answer. */
    fun size(client: HttpClient, url: String): Long = client.open(HttpRequest(url, method = "HEAD")).use { r ->
        when {
            r.code in HTTP_OK_RANGE -> r.header("x-linked-size")?.toLongOrNull() ?: r.contentLength
            else -> throw IOException("HTTP ${r.code}")
        }
    }

    private val HTTP_OK_RANGE = 200..299
}
