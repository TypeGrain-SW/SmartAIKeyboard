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
        assertEquals("dam", json.getJSONArray("suggestions").getString(1))
        assertEquals(2, json.getJSONObject("counts").getInt("****"))
        assertEquals("****!", json.getString("other"))
        assertEquals(4, json.getInt("len"))
    }

    @Test
    fun `with no list an event is written as before`() {
        val line = DebugLog.line("word", listOf("typed" to "damn"))
        assertEquals("damn", JSONObject(line).getString("typed"))
    }
}
