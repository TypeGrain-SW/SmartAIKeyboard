package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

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
    fun `an ending seen rarely after a word is weighed against all pairs, not ruled out`() {
        // After "zu" two pairs in 152 end in "ix", against 212 in 364 of all pairs: on its own pairs
        // alone, about 44 times rarer than after any word (ln = -3.8). Smoothed towards all pairs it
        // is about 7 times rarer (-2.0), inside the cap of 10 times.
        val ratio = bigrams.endingLogRatio(ctx("zu"), "quxix")
        assertTrue("$ratio", ratio < -1.5)
        assertTrue("$ratio", ratio > -ln(10.0) + 0.2)
    }

    // ------------------------------------------------------------ a word with pairs enough of its own

    // "teqab", "roqab" and "suqab" share their last three letters. "roqab" and "suqab", each with
    // fewer pairs than it takes to be judged on their own, are followed by words in "um"; "teqab",
    // with over 200 pairs, by words in "ix". "mivel" is followed by 300 words in "ix", never "um".
    // Of all pairs, 300 end in "um" and 510 in "ix".
    private val ownLexicon = Lexicon.build(mapOf(
        "teqab" to 1000L, "roqab" to 1000L, "suqab" to 1000L, "mivel" to 1000L,
        "alpum" to 200L, "betum" to 200L, "gamum" to 200L,
        "alpix" to 200L, "betix" to 200L, "gamix" to 200L,
    ))

    private val ownBigrams = BigramModel.load(listOf(
        "teqab alpix\t70", "teqab betix\t70", "teqab gamix\t70",
        "roqab alpum\t50", "roqab betum\t50", "roqab gamum\t50",
        "suqab alpum\t50", "suqab betum\t50", "suqab gamum\t50",
        "mivel alpix\t100", "mivel betix\t100", "mivel gamix\t100",
    ).joinToString("\n").reader().buffered(), ownLexicon)

    private fun ownCtx(word: String) = ownBigrams.contextId(word)!!

    @Test
    fun `a word with enough pairs is judged by its own endings, not only its class's`() {
        // The class "qab" (300 pairs in "um", 210 in "ix") is followed by words in "um" more often
        // than all pairs are: so is "roqab", judged by its class alone.
        assertTrue(ownBigrams.endingLogRatio(ownCtx("roqab"), "quxum") > 0.0)
        assertTrue(ownBigrams.endingLogRatio(ownCtx("roqab"), "quxix") < 0.0)
        // "teqab" has over 200 pairs of its own, all in "ix": they decide for it.
        assertTrue(ownBigrams.endingLogRatio(ownCtx("teqab"), "quxix") > 0.0)
        assertTrue(ownBigrams.endingLogRatio(ownCtx("teqab"), "quxum") < 0.0)
    }

    @Test
    fun `an ending never seen after a word with many pairs is at most ten times rarer`() {
        // On the data alone "um" after "mivel" would be hundreds of times rarer: the cap holds it
        // at ten, so a form is never ruled out.
        assertEquals(-ln(10.0), ownBigrams.endingLogRatio(ownCtx("mivel"), "quxum"), 1e-9)
        assertTrue(ownBigrams.endingLogRatio(ownCtx("mivel"), "quxix") > 0.0)
    }
}
