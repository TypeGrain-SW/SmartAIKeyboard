package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The endings seen after a word decide between forms the pair data never saw there (#416). Made-up
 * words of no real language: nothing in [Endings] knows one, only the pairs it is given.
 */
class EndingsTest {

    // Two forms of each noun: "foob" is more common in "ix", "dor" in "um".
    private val lexicon = Lexicon.build(mapOf(
        "zu" to 1000L, "mit" to 1000L, "kalami" to 300L, "velami" to 50L,
        "alpum" to 200L, "betum" to 200L, "gamum" to 200L,
        "alpix" to 200L, "betix" to 200L, "gamix" to 200L,
        "foobix" to 100L, "foobum" to 20L, "dorum" to 100L, "dorix" to 20L,
    ))

    // After "zu" words end in "um", after "mit" and "kalami" in "ix". "velami" has no pairs at all.
    private val bigrams = BigramModel.load(listOf(
        "zu alpum\t60", "zu betum\t50", "zu gamum\t40", "zu alpix\t2",
        "mit alpix\t60", "mit betix\t50", "mit gamix\t40", "mit betum\t2",
        "kalami gamix\t30", "kalami betix\t30",
    ).joinToString("\n").reader().buffered(), lexicon)

    private fun ctx(word: String) = bigrams.contextId(word)!!
    private fun id(word: String) = lexicon.rank(word)!!

    @Test
    fun `the endings seen after a word pick the form it was never seen with`() {
        // How common each form is: "foobix" over "foobum", whatever the word before.
        assertTrue(bigrams.logProb(ctx("zu"), id("foobix")) > bigrams.logProb(ctx("zu"), id("foobum")))
        // "zu" is followed by words in "um": the rarer form in "um" wins after it.
        assertTrue(bigrams.formLogProb(ctx("zu"), id("foobum")) > bigrams.formLogProb(ctx("zu"), id("foobix")))
        // "mit" is followed by words in "ix": the rarer form in "ix" wins after it.
        assertTrue(bigrams.formLogProb(ctx("mit"), id("dorix")) > bigrams.formLogProb(ctx("mit"), id("dorum")))
        assertTrue(bigrams.formLogProb(ctx("mit"), id("foobix")) > bigrams.formLogProb(ctx("mit"), id("foobum")))
    }

    @Test
    fun `a word with no pairs is judged by the words that end as it does`() {
        // "velami" has no pairs; "kalami" (the same last three letters) is followed by words in "ix".
        assertEquals(bigrams.logProb(ctx("velami"), id("dorum")), lexicon.logProb(id("dorum")), 1e-9)
        assertTrue(bigrams.formLogProb(ctx("velami"), id("dorix")) > bigrams.formLogProb(ctx("velami"), id("dorum")))
    }

    @Test
    fun `a word the dictionary lacks is judged by its ending too`() {
        assertTrue(bigrams.endingLogRatio(ctx("zu"), "quxum") > 0.0)
        assertTrue(bigrams.endingLogRatio(ctx("zu"), "quxix") < 0.0)
        assertTrue(bigrams.endingLogRatio(ctx("mit"), "quxix") > 0.0)
        // An ending no pair has says nothing.
        assertEquals(0.0, bigrams.endingLogRatio(ctx("zu"), "quxor"), 0.0)
    }

    @Test
    fun `an ending moves a word at most ten times either way`() {
        val bound = kotlin.math.ln(10.0) + 1e-9
        for (context in listOf("zu", "mit", "kalami", "velami")) for (word in listOf("quxum", "quxix")) {
            assertTrue("$context $word", kotlin.math.abs(bigrams.endingLogRatio(ctx(context), word)) <= bound)
        }
    }
}
