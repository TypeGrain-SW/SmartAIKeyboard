package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The "Turn off Debug mode?" text (#336) is true whatever the typing logs switches are: with the stats
 * off all recording stops; with them on only the full log stops and the stats go on.
 */
class DebugOffTextTest {

    @Test
    fun `the text follows the switches`() {
        assertEquals(listOf(R.string.debug_off_stops, R.string.debug_off_after), debugOffText(statsOn = false, wordsOn = false))
        assertEquals(listOf(R.string.debug_off_stats_go_on, R.string.debug_off_after), debugOffText(statsOn = true, wordsOn = false))
        assertEquals(listOf(R.string.debug_off_stats_words_go_on, R.string.debug_off_after), debugOffText(statsOn = true, wordsOn = true))
    }

    @Test
    fun `while the stats consent waits, nothing is said to be sent (#896)`() {
        for (words in listOf(false, true)) {
            assertEquals(listOf(R.string.debug_off_stats_wait, R.string.debug_off_after), debugOffText(true, words, statsWait = true))
        }
        assertEquals(listOf(R.string.debug_off_stops, R.string.debug_off_after), debugOffText(false, false, statsWait = true))
        assertTrue(strings("values").getValue("debug_off_stats_wait").contains("nothing is sent"))
    }

    @Test
    fun `what the text says goes on is what is kept after Debug mode is off`() {
        val goesOn = mapOf(
            R.string.debug_off_stops to emptySet(),
            R.string.debug_off_stats_go_on to setOf(LogLevel.ANON),
            R.string.debug_off_stats_words_go_on to setOf(LogLevel.ANON, LogLevel.WORDS),
        )
        for (stats in listOf(false, true)) for (words in listOf(false, true)) {
            val opening = debugOffText(stats, words).first()
            val kept = LogChoice.kept(debugMode = false, stats = stats, words = stats && words, relay = true)
            assertEquals("stats $stats, words $words", goesOn.getValue(opening), kept)
            assertFalse("Debug mode's full log never stays", LogLevel.FULL in kept)
        }
    }

    /** Tests run from the app module; the folder is tried from there and from the repository root. */
    private fun strings(folder: String): Map<String, String> {
        val file = listOf("src/main/res/$folder/strings.xml", "app/src/main/res/$folder/strings.xml").map(::File).first { it.isFile }
        return Regex("""<string name="([a-z_]+)">(.*?)</string>""").findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    }

    @Test
    fun `every language has the four openings and the common end, and no one-size text`() {
        val keys = listOf("debug_off_stops", "debug_off_stats_go_on", "debug_off_stats_words_go_on", "debug_off_stats_wait", "debug_off_after")
        for (folder in listOf("values", "values-ru", "values-iw")) {
            val texts = strings(folder)
            keys.forEach { assertTrue("$folder lacks $it", texts[it].orEmpty().isNotBlank()) }
            assertFalse("$folder still has debug_off_text", "debug_off_text" in texts)
        }
        val en = strings("values")
        assertTrue(en.getValue("debug_off_stops").startsWith("Recording stops"))
        assertFalse("the stats on: recording does not stop", en.getValue("debug_off_stats_go_on").contains("Recording stops"))
        assertTrue(en.getValue("debug_off_stats_go_on").contains("Anonymous typing stats stay on"))
        assertTrue(en.getValue("debug_off_stats_words_go_on").contains("Also send corrected words stay on"))
        keys.take(4).forEach { assertTrue(it, en.getValue(it).contains("full log")) }
    }
}
