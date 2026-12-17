package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * A doubled letter typed once ("востановить" for "восстановить", 1.0) beats a word that leaves the
 * first typed letter out ("остановить", an extra letter in front, 2.2), however much more frequent
 * that word is (#490).
 */
class DoubledVsDropTest {

    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 5))
    private val en = TestData.corrector("en", Corrector.Config(maxResults = 5))

    private fun assertAuto(c: Corrector, expected: String?, typed: String, previous: String? = null) {
        val r = c.correct(typed, previous)
        assertEquals("$previous $typed: $r", expected, r.autoCorrection)
    }

    @Test
    fun `a doubled letter typed once beats a word that drops the first letter (#490)`() {
        // "остановить" (в read as an extra letter) won after "надо" and "это", "в остановить" made a
        // close call at a sentence start.
        for (previous in listOf(null, BigramModel.START, "и", "надо", "это")) {
            assertAuto(ru, "восстановить", "востановить", previous)
        }
        // "следовать" (и read as an extra letter) won after "надо".
        for (previous in listOf(null, BigramModel.START, "и", "надо")) {
            assertAuto(ru, "исследовать", "иследовать", previous)
        }
    }

    @Test
    fun `the same in English`() {
        // "relevant" (i read as an extra letter) won after "the"; "i relevant" made a close call at a
        // sentence start.
        for (previous in listOf(null, BigramModel.START, "the", "to", "is")) assertAuto(en, "irrelevant", "irelevant", previous)
    }

    @Test
    fun `a word that drops the first letter is not taken even where the doubled letter is too rare`() {
        // The developer's log: "Востанови" at a sentence start became "Останови". "Восстанови" is
        // rarer than the cap on the unknown-word reading (#197) by more than its slip costs, with
        // or without a word before (as on master with no context), so the typed word stays, with
        // "Восстанови" first in the strip.
        for (previous in listOf(null, BigramModel.START, "и", "надо", "это")) {
            val r = ru.correct("Востанови", previous)
            assertNotEquals(r.toString(), "Останови", r.autoCorrection)
            assertEquals(r.toString(), "Восстанови", r.suggestions.first().text)
        }
    }

    @Test
    fun `an extra letter in front is still put right where no doubled letter explains the word`() {
        for (previous in listOf(null, BigramModel.START, "и")) {
            assertAuto(ru, "привет", "фпривет", previous)
            assertAuto(ru, "сейчас", "лсейчас", previous)
            assertAuto(ru, "спасибо", "ыспасибо", previous)
        }
        for (previous in listOf(null, BigramModel.START, "the")) {
            assertAuto(en, "thanks", "jthanks", previous)
            assertAuto(en, "hello", "qhello", previous)
            assertAuto(en, "there", "zthere", previous)
        }
    }

    @Test
    fun `a glued pair the word pair data has still splits`() {
        // "a point", "a parent", "a count": a one-letter word the pair data has before the rest.
        assertAuto(en, "a point", "apoint")
        assertAuto(en, "a parent", "aparent")
        assertAuto(en, "a count", "acount", "is")
    }

    @Test
    fun `a fix the user has made by hand still goes in`() {
        val corrector = TestData.corrector("ru", Corrector.Config(maxResults = 5))
        corrector.personal = PersonalModel("ru").apply { repeat(3) { learnFix("востановить", "остановить") } }
        assertAuto(corrector, "остановить", "востановить", "надо")
    }

    @Test
    fun `a split the user has made by hand still goes in, though the pair data never has it`() {
        // Review of #490: the trusted-fix check asked only about the word without the first letter.
        // No word pair data at all, so the split is never a pair the data has (the reviewer's case).
        val lexicon = Lexicon.build(mapOf("a" to 1000L, "count" to 200L, "account" to 200L))
        val corrector = Corrector(lexicon, TestData.geometry("en"))
        corrector.personal = PersonalModel("en").apply { repeat(3) { learnFix("acount", "a count") } }
        assertAuto(corrector, "a count", "acount")
    }

    @Test
    fun `a doubled-letter word on the Never suggest list does not hold back the other reading`() {
        // Review of #490: a blocked doubled-letter word never goes in, yet it made "count" step aside.
        val lexicon = Lexicon.build(mapOf("count" to 1_000_000L, "account" to 1L))
        val corrector = Corrector(lexicon, TestData.geometry("en"))
        corrector.blocked = BlockedWords.of(listOf("account"))
        assertAuto(corrector, "count", "acount")
    }

    @Test
    fun `the cases of #403 and #444 stay as they were`() {
        assertAuto(ru, "коррекция", "корекция", BigramModel.START)
        assertAuto(ru, "коллекция", "колекция")
        assertAuto(en, "occurred", "ocurred")
        val kept = ru.correct("класный", "и") // a close call with "красный" (#403)
        assertEquals(kept.toString(), null, kept.autoCorrection)
        assertEquals(kept.toString(), "классный", kept.suggestions.first().text)
        assertAuto(ru, "Жесть", "Жемть", BigramModel.START) // not "Есть" (#444)
        assertAuto(ru, "Сестрам", "Сесьоам", BigramModel.START)
        assertAuto(ru, "пожалуйста", "пожлуйста")
        assertAuto(en, "tomorrow", "tommorow")
    }
}
