package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A word that is only the start of a likelier word still being typed is no better reading for the
 * touches that make it cheap (#472): "ьоль", ь hit towards т, meant "только", became the rare "толь".
 */
class CompletionPrefixTest {

    private val ru = TestData.corrector("ru")

    /** The ь touched on its left half, towards т, at three strengths. */
    private val towardsT = listOf(-0.6f, -0.8f, -0.95f).map { Touch(it, 0f) }

    private fun touches(first: Touch) = listOf(first, null, null, null)

    /** What Space commits is the typed word or one of the corrector's own suggestions. */
    private fun assertCommitsCandidateOrTyped(r: Corrector.Result) {
        val auto = r.autoCorrection ?: return
        assertTrue(r.toString(), r.suggestions.any { it.text == auto })
    }

    @Test
    fun `the start of a likelier word being typed does not replace a slip on its own`() {
        for (touch in towardsT) {
            val r = ru.correct("ьоль", null, touches(touch))
            assertNotEquals(r.toString(), "толь", r.autoCorrection)
            assertCommitsCandidateOrTyped(r)
            assertEquals(r.toString(), "только", r.suggestions.first().text)
        }
    }

    @Test
    fun `nor after a word or at a sentence start`() {
        for (previous in listOf("детей", BigramModel.START)) {
            for (touch in towardsT) {
                val r = ru.correct("ьоль", previous, touches(touch))
                assertNotEquals("$previous: $r", "толь", r.autoCorrection)
                assertCommitsCandidateOrTyped(r)
                assertTrue("$previous: $r", r.suggestions.any { it.text == "только" })
            }
        }
    }

    @Test
    fun `the rare word itself typed right stays`() {
        assertEquals(null, ru.correct("толь").autoCorrection)
        assertEquals(null, ru.correct("толь", "детей").autoCorrection)
    }

    @Test
    fun `a near-exact word that starts no likelier word still wins its close call`() {
        // #509's touch reading and #466's same-length slip rule are unchanged for whole words.
        val corrector = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        assertEquals("модный", corrector.correct("модныц", "самый").autoCorrection)
    }
}
