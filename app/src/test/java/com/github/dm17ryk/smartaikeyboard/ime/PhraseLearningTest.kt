package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.Phrases
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.BufferedReader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phrases the user types often are learned on the phone and offered in the strip (#140). */
class PhraseLearningTest {

    private class Lang(code: String) {
        val corrector: Corrector = TestData.corrector(code).also { it.personal = PersonalModel(code) }
        val model: PersonalModel get() = corrector.personal!!
        val learner = FinalEditLearner { corrector }

        /** Types [text]'s words with this keyboard (only its letters are journaled), then sends [sent]. */
        fun send(text: String, sent: String = text) {
            Regex("[\\p{L}]+").findAll(text).forEach { learner.onCommitted(CommittedWord(it.value, it.value, corrected = false, touches = null)) }
            learner.finish(sent)
        }

        fun offered(before: List<String>, typed: String): String? = corrector.learnedPhrases().complete(before, typed)
    }

    private val en by lazy { Lang("en") }
    private val ru by lazy { Lang("ru") }
    private val he by lazy { Lang("he") }

    @Test
    fun `a phrase sent in three messages is offered in every language`() {
        val cases = listOf(
            Triple(en, "See you at home", Triple(listOf("see"), "y", "you at home")),
            Triple(ru, "Как твои дела?", Triple(listOf("как"), "тв", "твои дела?")),
            Triple(he, "נתראה בערב", Triple(emptyList(), "נתר", "נתראה בערב")),
        )
        for ((lang, text, ask) in cases) {
            val (before, typed, expected) = ask
            repeat(2) { lang.send(text) }
            assertNull(text, lang.offered(before, typed)) // twice is not yet often
            lang.send(text)
            assertEquals(text, expected, lang.offered(before, typed))
        }
    }

    @Test
    fun `the user's own phrase comes before the shipped one that matches as many words`() {
        repeat(3) { ru.send("как твои дела?") }
        val shipped = Phrases(listOf("как ты?", "как дела?"))
        assertEquals("твои дела?", Phrases.complete(listOf(ru.corrector.learnedPhrases(), shipped), listOf("как"), "т"))
        // A shipped phrase that matches more of the words before still wins.
        val longer = Phrases(listOf("как ты там?"))
        assertEquals("там?", Phrases.complete(listOf(ru.corrector.learnedPhrases(), longer), listOf("как", "ты"), "т"))
    }

    @Test
    fun `only whole clauses of two to five words are learned`() {
        repeat(3) { en.send("Hi, see you soon. Have a really very nice day today") }
        assertEquals(3.0, en.model.phraseCount("see you soon"), 0.0)
        assertEquals(0.0, en.model.phraseCount("hi"), 0.0)
        assertEquals(0.0, en.model.phraseCount("have a really very nice day today"), 0.0)
        assertEquals(0.0, en.model.phraseCount("see you"), 0.0) // not a whole clause
    }

    @Test
    fun `a phrase counts once a message`() {
        ru.send("до вечера. до вечера")
        assertEquals(1.0, ru.model.phraseCount("до вечера"), 0.0)
    }

    @Test
    fun `text the message did not type is not learned`() {
        // "at home" was pasted or already in the field: only "see you" was typed.
        repeat(3) { en.send("See you", sent = "See you at home") }
        assertEquals(0.0, en.model.phraseCount("see you at home"), 0.0)
    }

    @Test
    fun `nothing is learned while learning is off`() {
        en.learner.enabled = false // a private field, incognito, or learning switched off
        repeat(3) { en.send("See you at home") }
        assertEquals(0.0, en.model.phraseCount("see you at home"), 0.0)
        assertNull(en.offered(listOf("see"), "y"))
    }

    @Test
    fun `a phrase with a Never suggest word is not learned`() {
        en.corrector.blocked = BlockedWords.of(listOf("damn"))
        repeat(3) { en.send("Damn it all") }
        assertEquals(0.0, en.model.phraseCount("damn it all"), 0.0)
    }

    @Test
    fun `a phrase learned before one of its words was blocked is no longer offered`() {
        repeat(3) { en.send("See you at home") }
        assertEquals("you at home", en.offered(listOf("see"), "y"))
        en.corrector.blocked = BlockedWords.of(listOf("see")) // a word typed before the one being typed
        assertNull(en.offered(listOf("see"), "y"))
        en.corrector.blocked = BlockedWords.EMPTY
        assertEquals("you at home", en.offered(listOf("see"), "y"))
    }

    @Test
    fun `a shipped phrase stands in for a learned one with a blocked word`() {
        repeat(3) { en.send("See you at home") }
        val shipped = Phrases(listOf("see you soon"))
        en.corrector.blocked = BlockedWords.of(listOf("home")) // a word of the part offered
        assertEquals("you soon", Phrases.complete(listOf(en.corrector.learnedPhrases(), shipped), listOf("see"), "y"))
    }

    @Test
    fun `every part of a hyphenated word must be typed`() {
        // Only "see" and "you" were typed: "at" and "home" came from elsewhere.
        repeat(3) { en.send("see you", sent = "see you-at-home") }
        assertEquals(0.0, en.model.phraseCount("see you-at-home"), 0.0)
        en.send("see you at home", sent = "see you-at-home")
        assertEquals(1.0, en.model.phraseCount("see you-at-home"), 0.0)
    }

    @Test
    fun `the letters after an apostrophe need not be journaled`() {
        // Typing journals "don" of "don't": the "t" glued after the apostrophe never is.
        listOf("don", "worry").forEach { en.learner.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
        en.learner.finish("Don't worry")
        assertEquals(1.0, en.model.phraseCount("don't worry"), 0.0)
    }

    @Test
    fun `learned phrases are not offered while the personal suggestions are off`() {
        repeat(3) { en.send("See you at home") }
        en.corrector.usePersonal = false
        assertNull(en.offered(listOf("see"), "y"))
    }

    @Test
    fun `learned phrases are saved and read back`() {
        repeat(3) { he.send("מה שלומך היום?") }
        val text = StringBuilder().also(he.model::save).toString()
        val back = PersonalModel.load("he", BufferedReader(StringReader(text)))
        assertEquals(3.0, back.phraseCount("מה שלומך היום?"), 0.0)
        assertEquals("שלומך היום?", back.learnedPhrases().complete(listOf("מה"), "ש"))
    }

    @Test
    fun `clauses keep a question mark and drop the capital a sentence starts with`() {
        val clauses = FinalEditLearner.phraseClauses("How are you? Say hi to Anna! NASA did it, ok 3 times")
        assertEquals(listOf("how are you?", "say hi to Anna!", "NASA did it"), clauses.map { it.second })
        assertEquals(listOf(0..2, 4..6, 8..10), clauses[0].first)
        assertTrue(FinalEditLearner.phraseClauses("one").isEmpty())
    }
}
