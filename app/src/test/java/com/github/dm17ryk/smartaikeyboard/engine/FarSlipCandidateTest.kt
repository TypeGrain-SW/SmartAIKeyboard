package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A common word one letter off on a far key reaches the candidates of a short word, and a dictionary
 * word is not swapped for a word two edits away that leads it only by a little (#571): "yon" after
 * "see" became "Tom" (two near keys) while "you" (n for u, keys two rows apart) was never a candidate.
 */
class FarSlipCandidateTest {

    /** As the app builds it: context, abbreviations and names on ([RegressionSet.corrector]). */
    private val en = RegressionSet.corrector("en")

    /** The two words the strip shows next to the typed word when Space keeps it. */
    private fun shown(r: Corrector.Result) = RegressionSet.stripShown(r.suggestions.map { it.text }, r.typed, r.typed)

    @Test
    fun `yon after see does not become Tom, and you is offered first`() {
        val r = en.correct("yon", "see")
        assertNotEquals(r.toString(), "tom", r.autoCorrection?.lowercase())
        assertTrue(r.toString(), r.autoCorrection == "you" || "you" in shown(r))
        assertEquals(r.toString(), "you", r.suggestions.first().text)
    }

    @Test
    fun `nor at a sentence start or after another word`() {
        for (previous in listOf(BigramModel.START, "thank")) {
            val r = en.correct("yon", previous)
            assertNotEquals("$previous: $r", "tom", r.autoCorrection?.lowercase())
            assertTrue("$previous: $r", r.autoCorrection == "you" || "you" in shown(r))
        }
    }

    @Test
    fun `a single far-key substitution to a top-frequency word reaches the candidates`() {
        // n for u in "you" costs a far key (Config.farSubCost, 2.5), past the 2.0 a three-letter
        // word's search allows on its own.
        for (previous in listOf(null, "see", "thank", "love")) {
            val r = en.correct("yon", previous)
            assertTrue("$previous: $r", r.suggestions.any { it.text == "you" })
            val you = r.suggestions.first { it.text == "you" }
            assertEquals("$previous: $r", 2.5, you.cost, 1e-9)
        }
    }

    @Test
    fun `the far-key word is only offered and does not replace a word on its own`() {
        // "yon" alone has no context to read it as "you"; the word stays.
        assertEquals(null, en.correct("yon").autoCorrection)
    }

    @Test
    fun `a dictionary word still turns into a word one near key away in context`() {
        // #108's real-word fixes are untouched: one edit, no far key.
        assertEquals("how", en.correct("hoe", "see").autoCorrection)
    }
}
