package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A rare word of the dictionary, one key from a word the user types often, stays where the sentence has it about as
 * likely as the common word with a slip (#918), however often they type that one: "и др" is not "и до" ([Corrector.Config.commonNeighbourLead]).
 */
class KnownWordKeptTest {

    private fun corrector(lang: String, vararg typedBefore: String) = TestData.corrector(lang, withNames = true, withAbbreviations = true).apply {
        personal = PersonalModel(lang).apply { typedBefore.forEach { w -> repeat(300) { learnWord(null, w) } } }
    }

    @Test
    fun `a rare word that is in its place stays, the user's common word is offered`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, common) in listOf(
            listOf("ru", "и", "др", "до"), listOf("en", "birds", "ate", "are"), listOf("he", "עם", "אופי", "אולי"),
        )) {
            val r = corrector(lang, common).correct(typed, before, typed.map { Touch(0f, 0f) })
            if (r.autoCorrection != null) wrong += "$before $typed: ${r.autoCorrection}"
            else if (r.suggestions.none { it.text == common }) wrong += "$before $typed: $common is not offered"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** A finger hits a key twice or brushes the one beside it: "к анам" is not "к нам" with a letter from across the keyboard (#788). */
    @Test
    fun `a listed word is not a common one with an extra letter from a far key`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, common) in listOf(
            listOf("ru", "к", "анам", "нам"), listOf("ru", "<s>", "амой", "мой"),
            listOf("ru", "очень", "занятна", "занята"), listOf("ru", "старые", "домна", "дома"),
        )) {
            val r = TestData.corrector(lang, withNames = true).correct(typed, before)
            if (r.autoCorrection != null) wrong += "$before $typed: ${r.autoCorrection}"
            else if (r.suggestions.none { it.text == common }) wrong += "$before $typed: $common is not offered"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** The finger on its way to Space, or from it, brushes a letter above it: "thank youn" is "thank you" (#788). */
    @Test
    fun `a letter brushed with Space beside a listed word is still put right`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, meant) in listOf(
            listOf("en", "thank", "youn", "you"), listOf("en", "in", "thev", "the"),
            listOf("ru", "напомнила", "мнет", "мне"), listOf("he", "חשובה", "יותרת", "יותר"),
            listOf("en", "a", "clot", "lot"), listOf("ru", "не", "сбыло", "было"), listOf("he", "ללמוד", "נקשה", "קשה"),
        )) {
            val got = TestData.corrector(lang, withNames = true).correct(typed, before).autoCorrection
            if (got != meant) wrong += "$before $typed: $got, not $meant"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun `a letter hit twice in a listed word is still put right`() {
        assertEquals("the", TestData.corrector("en", withNames = true).correct("thee", "help").autoCorrection)
    }

    @Test
    fun `with no touches the pair data must have the word there`() {
        assertNull(corrector("ru", "до").correct("др", "и").autoCorrection)
    }

    @Test
    fun `a rare word out of its place is still the user's common word`() {
        for ((lang, before, typed, common) in listOf(
            listOf("ru", "что", "т", "и"), listOf("ru", "сейчас", "кхал", "ехал"),
        )) assertEquals("$before $typed", common, corrector(lang, common).correct(typed, before).autoCorrection)
    }
}
