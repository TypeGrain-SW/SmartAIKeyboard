package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.RelayAnswer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.zip.GZIPInputStream

/** One debug log file sent to the relay's /v1/logs (#336): its address, its body and the answer. */
class RelayLogUploadTest {
    @get:Rule val tmp = TemporaryFolder()

    private val install = "0f8fad5b-d9cb-469f-a165-70867728950e"

    private fun query(url: String): Map<String, String> = URI(url).rawQuery.split("&").associate {
        val (k, v) = it.split("=", limit = 2)
        k to URLDecoder.decode(v, "UTF-8")
    }

    @Test
    fun `the logs address is the crash relay's with the logs path`() {
        assertEquals("https://relay.example.dev/v1/logs", RelayLogUpload.logsUrl("https://relay.example.dev/v1/crash"))
        assertEquals("https://relay.example.dev/v1/logs", RelayLogUpload.logsUrl(" https://relay.example.dev/ "))
        assertEquals("https://relay.example.dev/base/v1/logs", RelayLogUpload.logsUrl("https://relay.example.dev/base/v1/crash"))
        assertEquals("", RelayLogUpload.logsUrl(""))
        assertEquals("", RelayLogUpload.logsUrl("   "))
    }

    @Test
    fun `the upload address names the level, the install, the app version, the day and the file`() {
        val url = RelayLogUpload.uploadUrl("https://relay.example.dev/v1/logs", LogLevel.WORDS, install, "1.2.3 (build 10203)", "2026-12-12", "20261212-101530-123.jsonl")
        assertTrue(url, url.startsWith("https://relay.example.dev/v1/logs?"))
        val q = query(url)
        assertEquals("words", q["level"])
        assertEquals(install, q["installId"])
        assertEquals("1.2.3 (build 10203)", q["appVersion"])
        assertEquals("2026-12-12", q["day"])
        assertEquals("20261212-101530-123.jsonl.gz", q["file"])
        assertEquals(setOf("level", "installId", "appVersion", "day", "file"), q.keys)
        assertEquals(listOf("anon", "words", "full"), LogLevel.entries.map { it.wire })
    }

    @Test
    fun `the app version is sent as the relay takes it, one line of printable ASCII`() {
        assertEquals("1.2.3 (build 10203)", RelayLogUpload.appVersion("1.2.3 (build 10203)"))
        assertEquals("1.0-beta? (build 1)", RelayLogUpload.appVersion("1.0-betaβ (build 1)"))
        assertEquals("a b", RelayLogUpload.appVersion("a\nb"))
        assertEquals("unknown", RelayLogUpload.appVersion("  "))
        assertEquals(100, RelayLogUpload.appVersion("x".repeat(300)).length)
    }

    @Test
    fun `the body is the file gzipped, unchanged inside`() {
        val text = "{\"t\":1,\"e\":\"log_start\"}\n{\"t\":2,\"e\":\"key\",\"k\":\"ш\"}\n"
        val packed = RelayLogUpload.gzip(text.toByteArray(Charsets.UTF_8))
        assertEquals(0x1f, packed[0].toInt() and 0xff)
        assertEquals(0x8b, packed[1].toInt() and 0xff)
        assertArrayEquals(text.toByteArray(Charsets.UTF_8), GZIPInputStream(packed.inputStream()).readBytes())
    }

    @Test
    fun `the relay's answer becomes a result`() {
        assertEquals(LogUploadResult.Sent, RelayLogUpload.resultOf(RelayAnswer(202, "{\"key\":\"logs/x\"}")))
        assertEquals(
            LogUploadResult.RateLimited("install_limit", 3600),
            RelayLogUpload.resultOf(RelayAnswer(429, "{\"error\":\"at most\",\"code\":\"install_limit\"}", "3600")),
        )
        assertEquals(LogUploadResult.RateLimited(null, null), RelayLogUpload.resultOf(RelayAnswer(429, "", "soon")))
        assertEquals(LogUploadResult.Rejected(400, "body is not gzip"), RelayLogUpload.resultOf(RelayAnswer(400, "{\"error\":\"body is not gzip\",\"code\":\"invalid\"}")))
        assertEquals(LogUploadResult.Rejected(413, "HTTP 413"), RelayLogUpload.resultOf(RelayAnswer(413, "")))
        // Another file is stored under its name: the relay will never take this one, so it does not block the rest.
        assertEquals(
            LogUploadResult.Rejected(409, "another file is stored under this name"),
            RelayLogUpload.resultOf(RelayAnswer(409, "{\"error\":\"another file is stored under this name\",\"code\":\"conflict\"}")),
        )
        assertEquals(LogUploadResult.Failed("HTTP 503: storage unavailable"), RelayLogUpload.resultOf(RelayAnswer(503, "{\"error\":\"storage unavailable\"}")))
        assertEquals(LogUploadResult.Failed("HTTP 404"), RelayLogUpload.resultOf(RelayAnswer(404, "")))
    }

    @Test
    fun `the sender posts the gzipped file with its type, and a file too big is never sent`() {
        val posts = mutableListOf<Triple<String, ByteArray, String>>()
        val sender = RelayLogSender("https://relay.example.dev/v1/logs", LogLevel.FULL, install, "1.0 (build 1)") { url, body, type ->
            posts += Triple(url, body, type)
            RelayAnswer(202, "{}")
        }
        val file = File(tmp.root, "20261212-101530-123.jsonl").apply { writeText("{\"t\":1}\n") }
        assertEquals(LogUploadResult.Sent, sender.send(file))
        val (url, body, type) = posts.single()
        assertEquals("application/gzip", type)
        assertEquals("20261212-101530-123.jsonl.gz", query(url)["file"])
        assertEquals("{\"t\":1}\n", String(GZIPInputStream(body.inputStream()).readBytes(), Charsets.UTF_8))

        // Random bytes do not shrink: past the relay's cap, the relay would refuse it anyway.
        val big = File(tmp.root, "big.jsonl").apply { writeBytes(java.util.Random(1).let { r -> ByteArray(RelayLogUpload.MAX_BODY_BYTES + 10).also(r::nextBytes) }) }
        val result = sender.send(big)
        assertTrue(result.toString(), result is LogUploadResult.Rejected && result.status == 413)
        assertEquals(1, posts.size)
    }

    @Test
    fun `the sender asks right before posting, after the body is made, and posts nothing when told not to`() {
        val order = mutableListOf<String>()
        var answer: LogUploadResult? = null
        val file = File(tmp.root, "20261212-101530-123_anon.jsonl").apply { writeText("{\"t\":1,\"e\":\"text\"}\n") }
        val sender = RelayLogSender("https://relay.example.dev/v1/logs", LogLevel.ANON, install, "1.0", ready = {
            // The body is made: the file may be gone, the request not made yet.
            order += "ready"
            answer
        }) { _, _, _ -> order += "post"; RelayAnswer(202, "{}") }
        // The level turned off after the file was read and scrubbed: nothing is posted.
        answer = LogUploadResult.TurnedOff
        assertEquals(LogUploadResult.TurnedOff, sender.send(file))
        // The network metered now: nothing is posted, the run is told to stop.
        answer = LogUploadResult.Failed("the network is metered now")
        assertEquals(LogUploadResult.Failed("the network is metered now"), sender.send(file))
        assertEquals(listOf("ready", "ready"), order)
        answer = null
        assertEquals(LogUploadResult.Sent, sender.send(file))
        assertEquals(listOf("ready", "ready", "ready", "post"), order)
    }

    @Test
    fun `a file goes under the day it began, so a retry on a later day lands on the same key`() {
        val urls = mutableListOf<String>()
        val sender = RelayLogSender("https://relay.example.dev/v1/logs", LogLevel.ANON, install, "1.0") { url, _, _ ->
            urls += url
            RelayAnswer(202, "{}")
        }
        val file = File(tmp.root, "20261211-235930-001_anon.jsonl").apply { writeText("{\"t\":1,\"e\":\"text\"}\n") }
        // Sent, its answer lost, sent again after midnight (the file's write time no longer matters).
        sender.send(file)
        file.setLastModified(System.currentTimeMillis() + 86_400_000L)
        sender.send(file)
        assertEquals(listOf("2026-12-11", "2026-12-11"), urls.map { query(it)["day"] })
        assertEquals(1, urls.toSet().size)
        // A name without its date (from before the stamp) goes under the day it was last written.
        val old = File(tmp.root, "legacy.jsonl").apply { writeText("{}\n") }
        val written = java.util.Calendar.getInstance().apply { set(2026, 10, 30, 12, 0) }.timeInMillis
        old.setLastModified(written)
        assertEquals("2026-11-30", RelayLogUpload.dayOf(old))
        assertEquals("2026-11-30", RelayLogUpload.dayOf(old))
        // Not a date: the write time again.
        val odd = File(tmp.root, "20261399-000000-000_anon.jsonl").apply { writeText("{}\n"); setLastModified(written) }
        assertEquals("2026-11-30", RelayLogUpload.dayOf(odd))
    }

    @Test
    fun `a file goes with the app version that wrote it, even after an update`() {
        val urls = mutableListOf<String>()
        val sender = RelayLogSender("https://relay.example.dev/v1/logs", LogLevel.ANON, install, "2.0 (build 20)") { url, _, _ ->
            urls += url
            RelayAnswer(202, "{}")
        }
        val old = File(tmp.root, "20261211-100000-000_anon.jsonl")
            .apply { writeText("{\"t\":1,\"e\":\"log_start\",\"maker\":\"Google\",\"android\":35,\"app\":\"1.0 (build 10)\"}\n{\"t\":2,\"e\":\"text\"}\n") }
        val bare = File(tmp.root, "20261211-110000-000_anon.jsonl").apply { writeText("{\"t\":2,\"e\":\"text\"}\n") }
        sender.send(old)
        sender.send(bare)
        assertEquals(listOf("1.0 (build 10)", "2.0 (build 20)"), urls.map { query(it)["appVersion"] })
    }

    @Test
    fun `no network is a failed try, not a refusal`() {
        val sender = RelayLogSender("https://relay.example.dev/v1/logs", LogLevel.ANON, install, "1.0") { _, _, _ -> throw IOException("no route") }
        val file = File(tmp.root, "a.jsonl").apply { writeText("{}\n") }
        assertEquals(LogUploadResult.Failed("no route"), sender.send(file))
    }

    /** What a file of [lines] becomes when sent at [level]. */
    private fun sent(level: LogLevel, vararg lines: String): String {
        var body: ByteArray? = null
        val sender = RelayLogSender("https://relay.example.dev/v1/logs", level, install, "1.0") { url, b, _ ->
            assertEquals(level.wire, query(url)["level"])
            body = b
            RelayAnswer(202, "{}")
        }
        val file = File(tmp.root, "${level.wire}.jsonl").apply { writeText(lines.joinToString("\n", postfix = "\n")) }
        assertEquals(LogUploadResult.Sent, sender.send(file))
        return String(GZIPInputStream(body!!.inputStream()).readBytes(), Charsets.UTF_8)
    }

    private val word = """{"t":2,"e":"word","typed":"form","len":4,"edits":2,"context":"mysecret","committed":"from","corrected":true,"lang":"en"}"""
    private val text = """{"t":3,"e":"text","why":"finish","text":"mysecret pastaword"}"""

    @Test
    fun `anonymous stats are scrubbed again as they leave, and no word goes`() {
        assertEquals(
            """{"t":2,"e":"word","len":4,"edits":2,"corrected":true,"lang":"en"}""" + "\n" + """{"t":3,"e":"text","why":"finish"}""" + "\n",
            sent(LogLevel.ANON, word, text),
        )
    }

    @Test
    fun `corrected words keep the words of corrections only, checked when written, and nothing else`() {
        val out = sent(LogLevel.WORDS, word, text, "not json")
        assertEquals(
            """{"t":2,"e":"word","typed":"form","len":4,"edits":2,"committed":"from","corrected":true,"lang":"en"}""" + "\n" +
                """{"t":3,"e":"text","why":"finish"}""" + "\n",
            out,
        )
    }

    @Test
    fun `Debug mode's full log goes as it was written`() {
        assertEquals("$word\n$text\n", sent(LogLevel.FULL, word, text))
    }
}
