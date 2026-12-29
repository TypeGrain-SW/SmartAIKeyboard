package com.github.dm17ryk.smartaikeyboard.debug

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Debug mode's full level writes lines with no address or number (#662); the lower levels have their own scrubber. */
@RunWith(RobolectricTestRunner::class)
class DebugLogMaskTest {

    @Test
    fun `the full level keeps an address out of the line that is written`() {
        val line = DebugLog.line("text", listOf("why" to "closed", "text" to "login anna@example.com now"))
        val kept = DebugLog.scrubbed(line, LogLevel.FULL)!!
        assertFalse(kept, "anna@example.com" in kept)
        assertEquals("login ${"*".repeat(16)} now", JSONObject(kept).getString("text"))
        assertEquals("closed", JSONObject(kept).getString("why"))
    }

    @Test
    fun `the full level keeps the build and the phone of log_start and the package of a text event whole`() {
        val start = DebugLog.line("log_start", listOf("maker" to "Acme", "model" to "X9 Pro 5G", "android" to "15", "app" to "1.2.3 (456)"))
        assertEquals(start, DebugLog.scrubbed(start, LogLevel.FULL))
        val text = DebugLog.line("text", listOf("why" to "closed", "app" to "com.app2", "text" to "pin 4827"))
        val kept = JSONObject(DebugLog.scrubbed(text, LogLevel.FULL)!!)
        assertEquals("com.app2", kept.getString("app"))
        assertEquals("pin ****", kept.getString("text"))
    }

    @Test
    fun `the lines of the other levels do not depend on it`() {
        val line = DebugLog.line("word", listOf("typed" to "anna@example.com"))
        assertFalse("anna@example.com" in DebugLog.scrubbed(line, LogLevel.ANON).orEmpty())
        assertFalse("anna@example.com" in DebugLog.scrubbed(line, LogLevel.WORDS).orEmpty())
    }

    // ------------------------------------------------------------------ the events kept for a crash report (round 7)

    private val context get() = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

    @org.junit.After
    fun tearDown() {
        DebugLog.addressProbe = null
        DebugLog.recentMasker = { LogMask().let { m -> { line: String -> m.maskLine(line) } } }
        DebugLog.setEnabled(context, false)
    }

    private fun debugOn() {
        org.junit.Assume.assumeTrue("the debug log exists in debug builds only", com.github.dm17ryk.smartaikeyboard.Distribution.DEBUG_MODE)
        DebugLog.setEnabled(context, true)
        DebugLog.recentEvents() // nothing to forget: the log is on
    }

    @Test
    fun `the events kept for a crash report are masked when they are read`() {
        debugOn()
        DebugLog.event("text", "why" to "closed", "text" to "write anna@zorbex.qrnt 4827 now")
        val kept = DebugLog.recentEvents().last()
        // The time stamp is a number of its own and may hold these digits: every other field is searched.
        val fields = JSONObject(kept).apply { remove("t") }.toString()
        assertFalse(kept, "zorbex" in kept || "4827" in fields)
        assertEquals("write ${"*".repeat(16)} **** now", JSONObject(kept).getString("text"))
    }

    @Test
    fun `typing an event stores no mask work, the line is stored as it was made`() {
        debugOn()
        var made = 0
        DebugLog.recentMasker = { made++; { line: String -> line } }
        DebugLog.event("text", "why" to "closed", "text" to "anna@zorbex.qrnt")
        assertEquals("masking is made when the events are read, not when one is logged", 0, made)
        DebugLog.recentEvents()
        assertEquals(1, made)
    }

    @Test
    fun `when masking fails, one line says so and nothing unmasked leaves`() {
        debugOn()
        DebugLog.event("text", "why" to "closed", "text" to "anna@zorbex.qrnt")
        DebugLog.recentMasker = { { _: String -> throw IllegalStateException("boom") } }
        val kept = DebugLog.recentEvents()
        assertEquals(1, kept.size)
        assertEquals(DebugLog.MASK_FAILED_EVENT, JSONObject(kept.single()).getString("e"))
        assertFalse(kept.single(), "zorbex" in kept.single())
    }

    @Test
    fun `an event of typed text carries the flag while the field's token is an address, at the full level only`() {
        debugOn()
        var inAddress = true
        DebugLog.addressProbe = { inAddress }
        DebugLog.event("key", "k" to "q", "mode" to "ALPHA")
        inAddress = false
        DebugLog.event("key", "k" to "SPACE", "mode" to "ALPHA") // the white space ends the address in the key state
        DebugLog.event("key", "k" to "w", "mode" to "ALPHA")
        val lines = DebugLog.recentEvents().takeLast(3).map { JSONObject(it) }
        assertEquals("the first key is flagged and hidden by the mask", "*", lines[0].getString("k"))
        assertEquals(true, lines[0].getBoolean(LogMask.AD_FIELD))
        assertFalse(lines[2].has(LogMask.AD_FIELD))
        assertEquals("w", lines[2].getString("k"))
    }

    @Test
    fun `a list that starts after the at sign is masked from its events alone`() {
        debugOn()
        DebugLog.addressProbe = { true }
        "qrnt".forEach { DebugLog.event("key", "k" to it.toString(), "mode" to "ALPHA") }
        DebugLog.event("word", "typed" to "qrnt", "committed" to "qrnt", "why" to null)
        val kept = DebugLog.recentEvents().takeLast(5)
        assertFalse(kept.joinToString(), kept.any { "\"k\":\"q\"" in it || "qrnt" in it })
    }

    @Test
    fun `only an event that holds typed text is flagged and asks the probe`() {
        debugOn()
        var asked = 0
        DebugLog.addressProbe = { asked++; true }
        DebugLog.event("thermal", "stop" to "none", "ms" to 5, "ok" to true)
        DebugLog.event("recheck_count", "n" to 3, "lang" to "en")
        assertEquals("events of numbers, flags and the app's own names do not ask", 0, asked)
        DebugLog.event("word", "typed" to "qrnt", "n" to 1)
        DebugLog.event("suggest", "shown" to listOf("a", "b"))
        DebugLog.event("learn_fix", "typed" to "", "final" to "")
        assertEquals("the word and the strip hold text, an empty text none", 2, asked)
        val last = DebugLog.recentEvents().map { JSONObject(it) }
        assertFalse(last.first { it.optString("e") == "thermal" }.has(LogMask.AD_FIELD))
        assertTrue(DebugLog.holdsText(listOf("word" to "x")))
        assertTrue(DebugLog.holdsText(listOf("m" to mapOf("k" to listOf("v")))))
        assertFalse(DebugLog.holdsText(listOf("lang" to "en", "n" to 2)))
    }

    @Test
    fun `an event made from a word of an address carries its own flag at any level`() {
        debugOn()
        DebugLog.addressProbe = { false }
        DebugLog.event("learn_word", *LogMask.flagged(listOf("word" to "zorbex", "count" to 3.0), address = true).toTypedArray())
        DebugLog.event("learn_word", "word" to "plainword", "count" to 3.0)
        val kept = DebugLog.recentEvents().takeLast(2).map { JSONObject(it) }
        assertEquals("******", kept[0].getString("word"))
        assertEquals("plainword", kept[1].getString("word"))
    }
}
