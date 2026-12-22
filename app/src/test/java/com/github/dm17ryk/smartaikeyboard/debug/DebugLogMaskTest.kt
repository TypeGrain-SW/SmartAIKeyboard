package com.github.dm17ryk.smartaikeyboard.debug

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
