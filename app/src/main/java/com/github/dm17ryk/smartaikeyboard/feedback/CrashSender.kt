package com.github.dm17ryk.smartaikeyboard.feedback

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What became of one report sent to the crash relay (#248). */
sealed interface SendResult {
    /** The relay took it: [signature] is the crash's id there, [issue] its GitHub issue once known. */
    data class Sent(val signature: String, val issue: Int?) : SendResult

    /** Too many reports for now; try again after [retryAfterSeconds] (null when not said). */
    data class RateLimited(val retryAfterSeconds: Long?) : SendResult

    /** The relay will never take this report as it is ([status] 400, 413 or 415): sending it again does not help. */
    data class Rejected(val status: Int, val reason: String) : SendResult

    /** No answer, or the relay could not store it now (no network, 5xx): a later try may work. */
    data class Failed(val reason: String) : SendResult
}

/** Sends one kept crash somewhere the developer sees it. Tests give their own. */
fun interface CrashSender {
    /** Sends [info], with [installId] only when the user agreed to it. Blocks: never on the main thread. */
    fun send(info: CrashInfo, installId: String?): SendResult
}

/** One answer from the relay: its HTTP [status], its [body] and its Retry-After header. */
data class RelayAnswer(val status: Int, val body: String, val retryAfter: String? = null)

/** One HTTPS POST of a JSON body. Tests give a fake one, so no test touches the network. */
fun interface RelayTransport {
    @Throws(IOException::class)
    fun post(url: String, json: ByteArray): RelayAnswer
}

/**
 * Sends crashes to the relay at [url] (server/crash-relay): POST /v1/crash with the JSON of
 * [RelayPayload]. Only crashes and engine crashes go: the relay takes no other kind, so a
 * "not responding" close is [SendResult.Rejected] here and stays for GitHub's form.
 */
class RelayCrashSender(
    private val url: String,
    private val transport: RelayTransport = HttpsRelayTransport(),
) : CrashSender {

    override fun send(info: CrashInfo, installId: String?): SendResult {
        val json = RelayPayload.json(info, installId) ?: return SendResult.Rejected(0, NOT_TAKEN)
        return try {
            resultOf(transport.post(url, json.toByteArray(Charsets.UTF_8)))
        } catch (e: IOException) {
            SendResult.Failed(e.message ?: e.javaClass.simpleName)
        } catch (e: RuntimeException) {
            // A broken URL or a TLS problem the platform reports unchecked: still only a failed try.
            SendResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        /** Why a "not responding" close is not sent. */
        const val NOT_TAKEN = "the relay takes only crashes and engine crashes"

        /** The relay's answer as a [SendResult]: 202 sent, 429 later, 400/413/415 never, the rest later. */
        fun resultOf(answer: RelayAnswer): SendResult = when (answer.status) {
            in 200..299 -> SendResult.Sent(
                signature = SIGNATURE.find(answer.body)?.groupValues?.get(1).orEmpty(),
                issue = ISSUE.find(answer.body)?.groupValues?.get(1)?.toIntOrNull(),
            )
            429 -> SendResult.RateLimited(answer.retryAfter?.trim()?.toLongOrNull()?.takeIf { it >= 0 })
            400, 413, 415 -> SendResult.Rejected(answer.status, errorOf(answer.body) ?: "HTTP ${answer.status}")
            else -> SendResult.Failed(errorOf(answer.body)?.let { "HTTP ${answer.status}: $it" } ?: "HTTP ${answer.status}")
        }

        /** The relay's short reason, `{"error": "..."}`; null when the body has none. */
        private fun errorOf(body: String): String? =
            ERROR.find(body)?.groupValues?.get(1)?.replace(ESCAPE) { it.groupValues[1] }?.take(MAX_REASON_CHARS)

        private const val MAX_REASON_CHARS = 200
        private val SIGNATURE = Regex("\"signature\"\\s*:\\s*\"([0-9A-Za-z]{1,128})\"")
        private val ISSUE = Regex("\"issue\"\\s*:\\s*(\\d{1,9})")
        private val ERROR = Regex("\"error\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        private val ESCAPE = Regex("\\\\(.)")
    }
}

/** [RelayTransport] over HttpURLConnection, HTTPS only, with timeouts. */
class HttpsRelayTransport(
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
) : RelayTransport {

    override fun post(url: String, json: ByteArray): RelayAnswer = postBody(url, json, "application/json; charset=utf-8")

    /** POSTs [body] of [contentType] to [url]: JSON for crashes and feedback, a gzipped file for debug logs (#336). */
    @Throws(IOException::class)
    fun postBody(url: String, body: ByteArray, contentType: String): RelayAnswer {
        val target = URL(url)
        if (target.protocol != "https") throw IOException("the relay address must be https")
        val conn = target.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
            conn.setRequestProperty("Content-Type", contentType)
            conn.setRequestProperty("Accept", "application/json")
            conn.outputStream.use { it.write(body) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { input -> String(readCapped(input), Charsets.UTF_8) }.orEmpty()
            return RelayAnswer(status, body, conn.getHeaderField("Retry-After"))
        } finally {
            conn.disconnect()
        }
    }

    /** The answer is short; anything past [MAX_ANSWER_BYTES] is not read. */
    private fun readCapped(input: java.io.InputStream): ByteArray {
        val bytes = ByteArray(MAX_ANSWER_BYTES)
        var total = 0
        while (total < bytes.size) {
            val n = input.read(bytes, total, bytes.size - total)
            if (n < 0) break
            total += n
        }
        return bytes.copyOf(total)
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        private const val MAX_ANSWER_BYTES = 16 * 1024
    }
}
