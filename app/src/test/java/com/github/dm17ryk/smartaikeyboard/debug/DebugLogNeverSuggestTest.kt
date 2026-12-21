package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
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
        val json = JSONObject(
            DebugLog.line(
                "word",
                listOf("typed" to "damn", "candidates" to listOf(listOf("damned", "COMPLETION", 1.0, 0), listOf("dame", "TYPO", 2.0, 1))),
            ),
        )
        val candidates = json.getJSONArray("candidates")
        assertEquals("******", candidates.getJSONArray(0).getString(0))
        assertEquals("a word next to a hidden typed word is hidden too", "****", candidates.getJSONArray(1).getString(0))
        assertEquals("the kind and the numbers stay", "TYPO", candidates.getJSONArray(1).getString(1))
        assertEquals(2.0, candidates.getJSONArray(1).getDouble(2), 0.0)
    }

    @Test
    fun `the candidates and the committed word of a hidden typed word never pin it`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val line = DebugLog.line(
            "word",
            listOf(
                "typed" to "damn", "len" to 4, "context" to "oh", "committed" to "damn", "corrected" to false,
                "candidates" to listOf(listOf("damp", "TYPO", 1.0, 1), listOf("dawn", "TYPO", 1.5, 1), listOf("darn", "TYPO", 2.0, 1)),
            ),
        )
        listOf("damp", "dawn", "darn", "damn").forEach { assertFalse("$it leaked: $line", it in line) }
        val json = JSONObject(line)
        assertEquals("****", json.getString("committed"))
        assertEquals("****", json.getJSONArray("candidates").getJSONArray(2).getString(0))
        assertEquals("oh", json.getString("context"))
        assertEquals(false, json.getBoolean("corrected"))
        assertEquals(4, json.getInt("len"))
    }

    @Test
    fun `the corrected words sent through the relay keep none of them`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val everyWordCommon = DumpScrubber.CommonWords { _, _ -> true }
        val word = DebugLog.line(
            "word",
            listOf("typed" to "dam", "committed" to "dame", "corrected" to true, "candidates" to listOf(listOf("dame", "TYPO", 1.0, 1)), "lang" to "en"),
        )
        val pick = DebugLog.line("pick", listOf("typed" to "dam", "picked" to "dame", "lang" to "en"))
        listOf(word, pick).forEach { line ->
            val sent = DumpScrubber.event(line, DumpScrubber.Mode.WORDS, everyWordCommon)!!
            assertFalse("a word leaked: $sent", "dam" in sent)
        }
    }

    @Test
    fun `a word picked for a hidden start is hidden too`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val pick = JSONObject(DebugLog.line("pick", listOf("typed" to "dam", "picked" to "dame", "len" to 3, "n" to 7)))
        assertEquals("***", pick.getString("typed"))
        assertEquals("****", pick.getString("picked"))
        assertEquals(7, pick.getInt("n"))
        val cursor = JSONObject(
            DebugLog.line(
                "cursor_word",
                listOf("word" to "dam", "context" to "a", "shown" to listOf("dame", "dam", ""), "corrected" to true, "at" to "end"),
            ),
        )
        assertEquals("****", cursor.getJSONArray("shown").getString(0))
        assertEquals("", cursor.getJSONArray("shown").getString(2))
        assertEquals("end", cursor.getString("at"))
        val phrase = JSONObject(DebugLog.line("phrase", listOf("typed" to "dam", "phrase" to "dame is")))
        assertEquals("the spaces of a phrase stay", "**** **", phrase.getString("phrase"))
    }

    @Test
    fun `a hidden word split in two is hidden in the split as well (#190)`() {
        DebugLog.hidden = BlockedWords.of(listOf("атак"))
        val line = DebugLog.line(
            "split_back",
            listOf("typed" to "атак", "split" to "а так", "next" to "вообще", "context" to null, "lead" to 1.05, "made" to false, "why" to "margin"),
        )
        val json = JSONObject(line)
        assertEquals("****", json.getString("typed"))
        assertEquals("the split would tell the word: its spaces stay", "* ***", json.getString("split"))
        assertEquals("the word after it is another word, like the context", "вообще", json.getString("next"))
        assertEquals("margin", json.getString("why"))
    }

    @Test
    fun `a hidden word put in by the word after it hides the word typed (#495)`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val line = DebugLog.line(
            "recheck",
            listOf("typed" to "dmn", "committed" to "damn", "next" to "it", "context" to "oh", "lead" to 12.5, "made" to true, "how" to "auto"),
        )
        assertFalse("damn leaked: $line", "damn" in line)
        val json = JSONObject(line)
        assertEquals("***", json.getString("typed"))
        assertEquals("****", json.getString("committed"))
        assertEquals("it", json.getString("next"))
        assertEquals("auto", json.getString("how"))
    }

    @Test
    fun `a hidden final word hides the typed word that became it`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val json = JSONObject(DebugLog.line("learn_fix", listOf("typed" to "dmn", "committed" to "dmn", "final" to "damn", "corrected" to false)))
        assertEquals("***", json.getString("typed"))
        assertEquals("***", json.getString("committed"))
        assertEquals("****", json.getString("final"))
    }

    @Test
    fun `an event with no hidden word keeps its words`() {
        DebugLog.hidden = BlockedWords.of(listOf("damn"))
        val word = JSONObject(
            DebugLog.line("word", listOf("typed" to "helo", "committed" to "hello", "candidates" to listOf(listOf("hello", "TYPO", 1.0, 1)))),
        )
        assertEquals("helo", word.getString("typed"))
        assertEquals("hello", word.getString("committed"))
        assertEquals("hello", word.getJSONArray("candidates").getJSONArray(0).getString(0))
        val pick = JSONObject(DebugLog.line("pick", listOf("typed" to "hel", "picked" to "help")))
        assertEquals("help", pick.getString("picked"))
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
        assertEquals("a word next to a hidden typed word is hidden too", "****", json.getString("picked"))
        assertEquals("ok-***", json.getString("more"))
        assertEquals("one letter stays", "d", json.getString("one"))
        assertEquals("en", json.getString("lang"))
    }

    @Test
    fun `with no list an event is written as before`() {
        val line = DebugLog.line("word", listOf("typed" to "damn"))
        assertEquals("damn", JSONObject(line).getString("typed"))
        val json = JSONObject(DebugLog.line("pick", listOf("typed" to "dam", "picked" to "dame")))
        assertEquals("dam", json.getString("typed"))
        assertEquals("dame", json.getString("picked"))
    }
}
