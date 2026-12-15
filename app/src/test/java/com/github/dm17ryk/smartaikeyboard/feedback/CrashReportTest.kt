package com.github.dm17ryk.smartaikeyboard.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class CrashReportTest {

    private fun error(name: String = "boom", frames: Int = 3, message: String? = null, cause: Throwable? = null) =
        IllegalStateException(message, cause).apply {
            stackTrace = Array(frames) { StackTraceElement("com.example.$name", "f$it", "$name.kt", it + 1) }
        }

    private fun info(trace: String, title: String = "IllegalStateException") = CrashInfo(
        kind = CrashKind.JAVA,
        time = 1_765_000_000_000L,
        version = "1.2.3 (build 10203)",
        device = "Google Pixel 9, Android 16 (API 36)",
        process = "app",
        title = title,
        trace = trace,
    )

    /** The query parameters of [url], decoded. */
    private fun params(url: String): Map<String, String> = URI(url).rawQuery.split('&').associate {
        val (k, v) = it.split('=', limit = 2)
        URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
    }

    @Test
    fun `exception messages are dropped, they can hold typed text`() {
        val cause = error("Inner", message = "typed: my secret password")
        val trace = CrashReport.traceOf(error("Outer", message = "while correcting 'hello wrld'", cause = cause))
        assertFalse(trace.contains("secret"))
        assertFalse(trace.contains("wrld"))
        assertTrue(trace.startsWith("java.lang.IllegalStateException\n    at com.example.Outer.f0(Outer.kt:1)"))
        assertTrue(trace.contains("Caused by: java.lang.IllegalStateException\n    at com.example.Inner.f0(Inner.kt:1)"))
    }

    @Test
    fun `frames read as Java prints them`() {
        val e = RuntimeException().apply {
            stackTrace = arrayOf(
                StackTraceElement("a.B", "c", "B.kt", 12),
                StackTraceElement("a.N", "n", "N.java", -2),
                StackTraceElement("a.U", "u", null, -1),
            )
        }
        assertEquals(
            "java.lang.RuntimeException\n    at a.B.c(B.kt:12)\n    at a.N.n(Native Method)\n    at a.U.u(Unknown Source)",
            CrashReport.traceOf(e),
        )
    }

    @Test
    fun `very deep stacks keep the top frames and count the rest`() {
        val trace = CrashReport.traceOf(error(frames = CrashReport.MAX_FRAMES + 25))
        assertEquals(CrashReport.MAX_FRAMES, trace.lines().count { it.startsWith("    at ") })
        assertTrue(trace.endsWith("    ... 25 more"))
    }

    @Test
    fun `a cause loop does not hang`() {
        val a = RuntimeException() // no cause yet, so one can be set below
        val b = error("B", cause = a)
        a.initCause(b)
        val trace = CrashReport.traceOf(b)
        assertEquals(2, trace.lines().count { !it.startsWith(" ") })
    }

    @Test
    fun `the title is the simple class name`() {
        assertEquals("IllegalStateException", CrashReport.titleOf(IllegalStateException("secret")))
    }

    @Test
    fun `shortening keeps every exception line and counts the frames dropped`() {
        val trace = "x.A\n    at 1\n    at 2\n    at 3\n    ... 10 more\nCaused by: x.B\n    at 4\n    at 5"
        assertEquals("x.A\n    at 1\n    ... 12 more\nCaused by: x.B\n    at 4\n    ... 1 more", CrashReport.shorten(trace, 1))
        assertEquals("x.A\n    ... 13 more\nCaused by: x.B\n    ... 2 more", CrashReport.shorten(trace, 0))
        assertEquals(trace, CrashReport.shorten(trace, 100))
    }

    @Test
    fun `the link opens the crash form with build, phone and trace filled in`() {
        val trace = CrashReport.traceOf(error())
        val url = CrashReport.issueUrl(info(trace))
        assertTrue(url.startsWith("https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new?template=crash.yml&"))
        val p = params(url)
        assertEquals("crash.yml", p["template"])
        assertEquals("Crash: IllegalStateException", p["title"])
        assertEquals("1.2.3 (build 10203)", p["build"])
        assertEquals("Google Pixel 9, Android 16 (API 36)", p["device"])
        assertEquals("Process: app\nTime: 2025-12-06 05:46 UTC\n\n$trace", p["trace"])
    }

    @Test
    fun `the link has no raw spaces, newlines or plus signs`() {
        val url = CrashReport.issueUrl(info(CrashReport.traceOf(error())))
        assertFalse(url.any { it == ' ' || it == '\n' || it == '+' })
    }

    @Test
    fun `a long trace is shortened to fit the link`() {
        val chain = error("Root", frames = 60, cause = error("Mid", frames = 60, cause = error("Leaf", frames = 60)))
        val trace = CrashReport.traceOf(chain)
        val full = info(trace)
        val url = CrashReport.issueUrl(full)
        assertTrue(url.length <= GithubLinks.MAX_URL)
        val sent = params(url).getValue("trace")
        assertTrue(sent.contains("java.lang.IllegalStateException\n    at com.example.Root.f0(Root.kt:1)"))
        assertTrue(sent.contains("Caused by: java.lang.IllegalStateException\n    at com.example.Leaf.f0(Leaf.kt:1)"))
        assertTrue(sent.contains(" more"))
        // As many frames as fit: one more under each exception would not.
        val kept = sent.lines().count { it.startsWith("    at ") } / 3
        val oneMore = CrashReport.issueUrl(full.copy(trace = CrashReport.shorten(trace, kept + 1)), maxLength = Int.MAX_VALUE)
        assertTrue(oneMore.length > GithubLinks.MAX_URL)
    }

    @Test
    fun `a trace too long even without frames is cut and says so`() {
        val trace = (1..400).joinToString("\n") { "Caused by: com.example.VeryLongExceptionName$it" }
        val url = CrashReport.issueUrl(info(trace))
        assertTrue(url.length <= GithubLinks.MAX_URL)
        assertTrue(params(url).getValue("trace").endsWith("use Copy for the whole report)"))
    }

    @Test
    fun `a short limit is respected exactly`() {
        val trace = CrashReport.traceOf(error(frames = 40))
        for (limit in listOf(900, 1200, 2000)) assertTrue(CrashReport.issueUrl(info(trace), limit).length <= limit)
    }

    @Test
    fun `a freeze keeps only the main thread's frames`() {
        val dump = """
            ----- pid 1234 at 2026-12-10 10:00:00 -----
            Cmd line: com.typegrain.keyboard
            Build fingerprint: 'google/x/y:16/AB/1:user/release-keys'

            "main" prio=5 tid=1 Blocked
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72 self=0xb4
              | sysTid=1234 nice=-10 cgrp=top-app sched=0/0 handle=0x7f
              native: #00 pc 000000000009aa34  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28) (BuildId: 1a2b3c)
              at com.example.Engine.lookup(Engine.kt:42)
              - waiting to lock <0x0abc> (a java.lang.Object) held by thread 12
              at com.example.Keyboard.onKey(Keyboard.kt:7)

            "worker" prio=5 tid=12 Runnable
              at com.example.Secret.other(Secret.kt:1)
        """.trimIndent()
        assertEquals(
            "main thread\n" +
                "    native: #00 pc 000000000009aa34  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28)\n" +
                "    at com.example.Engine.lookup(Engine.kt:42)\n" +
                "    at com.example.Keyboard.onKey(Keyboard.kt:7)",
            CrashReport.anrTrace(dump),
        )
    }

    @Test
    fun `a freeze dump without a main thread gives no trace`() {
        assertEquals("", CrashReport.anrTrace("\"worker\" prio=5\n  at a.B.c(B.kt:1)"))
        assertEquals("", CrashReport.anrTrace(""))
    }

    @Test
    fun `an indented main thread header is still found`() {
        val dump = "  \"main\" prio=5 tid=1 Blocked\n    at a.B.c(B.kt:1)\n"
        assertEquals("main thread\n    at a.B.c(B.kt:1)", CrashReport.anrTrace(dump))
    }

    @Test
    fun `native crashes name the signal`() {
        assertEquals("11 (SIGSEGV)", CrashReport.signalTitle(11))
        assertEquals("6 (SIGABRT)", CrashReport.signalTitle(6))
        assertEquals("99", CrashReport.signalTitle(99))
        assertEquals("Native crash in the llm process, signal 11 (SIGSEGV)", CrashReport.nativeTrace(11, "llm"))
    }

    @Test
    fun `an exit from before the last update is not put on the new build`() {
        val updatedAt = 10_000L
        assertEquals("unknown (before the update to 2.0 (build 20))", CrashReport.versionAt(9_999, updatedAt, "2.0 (build 20)"))
        assertEquals("2.0 (build 20)", CrashReport.versionAt(10_000, updatedAt, "2.0 (build 20)"))
        assertEquals("2.0 (build 20)", CrashReport.versionAt(12_000, updatedAt, "2.0 (build 20)"))
        assertEquals("2.0 (build 20)", CrashReport.versionAt(5, 0L, "2.0 (build 20)")) // update time unknown
    }

    @Test
    fun `processes are named by their suffix`() {
        assertEquals("app", CrashReport.processLabel("com.typegrain.keyboard"))
        assertEquals("llm", CrashReport.processLabel("com.typegrain.keyboard:llm"))
        assertEquals("app", CrashReport.processLabel(null))
    }

    @Test
    fun `a crash file reads back as it was written`() {
        val original = info(CrashReport.traceOf(error(cause = error("Inner"))))
        assertEquals(original, CrashReport.parse(CrashReport.serialize(original)))
    }

    @Test
    fun `line breaks in a header field cannot break the file`() {
        val odd = info("x.A\n    at b", title = "two\nlines")
        val back = CrashReport.parse(CrashReport.serialize(odd))!!
        assertEquals("two lines", back.title)
        assertEquals("x.A\n    at b", back.trace)
    }

    @Test
    fun `a file that is not a crash report is not read`() {
        assertNull(CrashReport.parse(""))
        assertNull(CrashReport.parse("hello\n\nworld"))
        assertNull(CrashReport.parse("kind: JAVA\ntime: soon\n\nx"))
    }

    @Test
    fun `a file cut off before its trace is not read`() {
        val whole = CrashReport.serialize(info("x.A\n    at b"))
        val headOnly = whole.substringBefore("\n\n")
        assertNull(CrashReport.parse(headOnly))
        assertNull(CrashReport.parse("$headOnly\n"))
    }

    @Test
    fun `a crash with an empty trace still reads back`() {
        val empty = info("")
        assertEquals(empty, CrashReport.parse(CrashReport.serialize(empty)))
    }

    /** A dump as it is kept: already scrubbed ([DumpScrubber]), so reading it back changes nothing. */
    private val dump = CrashDump.format(
        listOf("process" to "com.example", "debug mode" to "on"),
        listOf("{\"t\":1,\"e\":\"key\"}"),
        listOf("12-11 10:00:00.000 1 1 I CrashCatcher: crash not recorded"),
    )

    @Test
    fun `a crash with a dump reads back as it was written`() {
        val original = info(CrashReport.traceOf(error(cause = error("Inner")))).copy(dump = dump)
        assertEquals(original, CrashReport.parse(CrashReport.serialize(original)))
    }

    @Test
    fun `a dump after an empty trace still reads back`() {
        val original = info("").copy(dump = dump)
        assertEquals(original, CrashReport.parse(CrashReport.serialize(original)))
    }

    @Test
    fun `a file kept before there was a dump still reads, with no dump`() {
        val old = "kind: NATIVE\ntime: 1765000000000\nversion: 1.0 (build 1)\ndevice: X\nprocess: llm\ntitle: signal 11\n\n" +
            "Native crash in the llm process, signal 11 (SIGSEGV)"
        val back = CrashReport.parse(old)!!
        assertEquals("Native crash in the llm process, signal 11 (SIGSEGV)", back.trace)
        assertEquals("", back.dump)
    }

    @Test
    fun `the dump is never in the GitHub link`() {
        val withDump = info(CrashReport.traceOf(error())).copy(dump = dump)
        val url = CrashReport.issueUrl(withDump)
        assertEquals(CrashReport.issueUrl(withDump.copy(dump = "")), url)
        val sent = params(url).values.joinToString("\n")
        assertFalse(sent.contains("Dump"))
        assertFalse(sent.contains("\"e\":\"key\""))
        assertFalse(sent.contains("CrashCatcher: crash not recorded"))
    }

    @Test
    fun `Copy shows the dump under its heading, the Report clipboard leaves it out`() {
        val withDump = info("x.A\n    at b").copy(dump = dump)
        val copied = CrashReport.text(withDump)
        assertTrue(copied.contains("\n    at b\n\n${CrashDump.HEADING}\nState\n"))
        assertTrue(copied.endsWith("CrashCatcher: crash not recorded"))
        val forForm = CrashReport.text(withDump, withDump = false)
        assertTrue(forForm.endsWith("\n\nx.A\n    at b"))
        assertFalse(forForm.contains(CrashDump.HEADING))
    }

    @Test
    fun `only native crashes and freezes are read from the exit records`() {
        assertEquals(CrashKind.NATIVE, CrashReport.exitKind(CrashReport.EXIT_CRASH_NATIVE))
        assertEquals(CrashKind.ANR, CrashReport.exitKind(CrashReport.EXIT_ANR))
        // A Java crash is written by the handler already: not reported twice.
        assertNull(CrashReport.exitKind(CrashReport.EXIT_CRASH))
        for (other in listOf(0, 1, 2, 3, 7, 8, 9, 10, 11, 12, 13, 14)) assertNull(CrashReport.exitKind(other))
    }

    @Test
    fun `the exit reasons match Android's`() {
        assertEquals(android.app.ApplicationExitInfo.REASON_CRASH, CrashReport.EXIT_CRASH)
        assertEquals(android.app.ApplicationExitInfo.REASON_CRASH_NATIVE, CrashReport.EXIT_CRASH_NATIVE)
        assertEquals(android.app.ApplicationExitInfo.REASON_ANR, CrashReport.EXIT_ANR)
    }

    @Test
    fun `the copied text has everything a report needs`() {
        val text = CrashReport.text(info("x.A\n    at b"))
        assertTrue(text.startsWith("Typegrain: Crash: IllegalStateException\n"))
        assertTrue(text.contains("Build: 1.2.3 (build 10203)\n"))
        assertTrue(text.contains("Phone: Google Pixel 9, Android 16 (API 36)\n"))
        assertTrue(text.endsWith("\n\nx.A\n    at b"))
    }
}
