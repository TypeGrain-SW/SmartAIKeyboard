package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Words the dictionary lacked although it had their other forms (#246), added by tools/dict_holes.py.
 * A typo of such a word had no dictionary word in reach, so the corrector offered nothing.
 */
class DictionaryHolesTest {

    @Test
    fun `typos of a noun whose adjective forms were known are corrected to its forms`() {
        val ru = TestData.corrector("ru")
        assertEquals("безнаказанность", ru.correct("безнаказанось").autoCorrection)
        // Two edits from the genitive "безнаказанности" and three from "безнаказанность", so it takes the
        // closer form of the same word, as the typo of a common noun of the same shape does.
        assertEquals("безнаказанности", ru.correct("безнаказаностси").autoCorrection)
        assertEquals("ответственности", ru.correct("ответственостси").autoCorrection)
    }

    @Test
    fun `missing forms of known verbs are known words`() {
        val ru = TestData.corrector("ru")
        // An imperative whose infinitive and future forms were known.
        for (word in listOf("замерзни", "замёрзни")) assertTrue(word, ru.isKnown(word))
        // The "we" form of verbs whose past forms and infinitive were known, as "потестил" and "потестим".
        for (word in listOf("перехитрим", "переключим")) assertTrue(word, ru.isKnown(word))
    }

    @Test
    fun `a known missing form is kept as typed`() {
        val ru = TestData.corrector("ru")
        for (word in listOf("безнаказанность", "безнаказанности", "замерзни", "перехитрим")) {
            assertEquals(word, null, ru.correct(word).autoCorrection)
        }
    }

    /** The added words are among the rarest, so common typos still go to common words. */
    @Test
    fun `common corrections are unchanged`() {
        val ru = TestData.corrector("ru")
        val cases = listOf(
            Triple(null, "неного", "немного"),
            Triple(null, "еально", "реально"),
            Triple(null, "можн", "можно"),
            Triple("всем", "приет", "привет"),
            Triple(null, "спасиьо", "спасибо"),
            Triple(null, "пожалуцста", "пожалуйста"),
        )
        for ((previous, typed, expected) in cases) {
            assertEquals("$previous $typed", expected, ru.correct(typed, previous).autoCorrection)
        }
        val en = TestData.corrector("en")
        for ((typed, expected) in listOf("thw" to "the", "becuase" to "because", "somthing" to "something")) {
            assertEquals(typed, expected, en.correct(typed).autoCorrection)
        }
    }

    /** An added word's count is estimated from its related forms: never above the rarest of them, never below the cut. */
    @Test
    fun `an added word is no more common than its related forms`() {
        val lexicon = TestData.lexicon("ru")
        val rarest = lexicon.logProb(lexicon.size - 1)
        val related = mapOf(
            "безнаказанность" to "безнаказанной",
            "замерзни" to "замерзнете",
            "перехитрим" to "перехитрила",
        )
        for ((word, form) in related) {
            val logProb = lexicon.logProb(word)!!
            assertTrue(word, logProb >= rarest)
            assertTrue(word, logProb <= lexicon.logProb(form)!!)
        }
        // Still among the rarest words: it was cut for being rarer than 20 in the corpus.
        assertTrue(lexicon.logProb("безнаказанность")!! < lexicon.logProb("безнаказанно")!!)
    }
}
