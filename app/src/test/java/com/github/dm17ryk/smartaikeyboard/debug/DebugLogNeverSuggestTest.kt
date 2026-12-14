package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A Never suggest word (#45) never reaches the debug log: every text of an event has it as stars. */
@RunWith(RobolectricTestRunner::class)
class DebugLogNeverSuggestTest {

    @After
    fun reset() {
        DebugLog.hidden = BlockedWords.EMPTY
    }

    @Test
    fun `the words are stars in every field, list and map of an event`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn", "блин", "כאילו"))
        val line = DebugLog.line(
            "word",
            listOf(
                "typed" to "Damn",
                "text" to "ну блин, כאילו ok",
                "suggestions" to listOf("damn", "dam"),
                "counts" to mapOf("БЛИН" to 2),
                "other" to StringBuilder("damn!"),
                "len" to 4,
            ),
        )
        val lower = line.lowercase()
        listOf("damn", "блин", "כאילו").forEach { assertFalse("$it leaked: $line", it in lower) }
        val json = JSONObject(line)
        assertEquals("****", json.getString("typed"))
        assertEquals("ну ****, ***** ok", json.getString("text"))
        assertEquals("a line about the word hides what was typed on the way to it", "***", json.getJSONArray("suggestions").getString(1))
        assertEquals(2, json.getJSONObject("counts").getInt("****"))
        assertEquals("****!", json.getString("other"))
        assertEquals(4, json.getInt("len"))
    }

    @Test
    fun `a compound is looked at part by part`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val json = JSONObject(DebugLog.line("commit", listOf("text" to "damn-it", "other" to "oh damn_it", "quote" to "damn’s")))
        assertEquals("****-it", json.getString("text"))
        assertEquals("oh ****_it", json.getString("other"))
        assertEquals("****’s", json.getString("quote"))
    }

    @Test
    fun `a line about the word hides the completions offered for it`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val json = JSONObject(DebugLog.line("word", listOf("typed" to "damn", "candidates" to listOf(listOf("damned", 1.0), listOf("dame", 2.0)))))
        assertEquals("******", json.getJSONArray("candidates").getJSONArray(0).getString(0))
        assertEquals("a word of its own stays", "dame", json.getJSONArray("candidates").getJSONArray(1).getString(0))
    }

    @Test
    fun `every line hides the starts and completions, even one that never names the word`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val json = JSONObject(
            DebugLog.line(
                "pick_up",
                listOf("word" to "dam", "typed" to "Da", "picked" to "dame", "more" to "ok-dam", "one" to "d", "lang" to "en"),
            ),
        )
        assertEquals("***", json.getString("word"))
        assertEquals("**", json.getString("typed"))
        assertEquals("a word of its own stays", "dame", json.getString("picked"))
        assertEquals("ok-***", json.getString("more"))
        assertEquals("one letter stays", "d", json.getString("one"))
        assertEquals("en", json.getString("lang"))
    }

    @Test
    fun `with no list an event is written as before`() {
        val line = DebugLog.line("word", listOf("typed" to "damn"))
        assertEquals("damn", JSONObject(line).getString("typed"))
    }
}
