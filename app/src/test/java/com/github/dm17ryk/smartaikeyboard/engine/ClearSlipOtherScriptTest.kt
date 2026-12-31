package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A clear slip in an English word inside a Russian or Hebrew message is mended ([Corrector.Config.clearSlipLead],
 * #1167), and a term the English list does not know stays as typed no less often than before (#195).
 */
class ClearSlipOtherScriptTest {
    private val en = TestData.corrector("en", withNames = true)

    /** As before #1167: a clear slip needs the lead of any other word. */
    private val before = TestData.corrector("en", Corrector.Config().let { it.copy(clearSlipLead = it.otherScriptLead) }, withNames = true)

    private fun centred(word: String): List<Touch?> = word.map { Touch(0f, 0f) }

    @Test
    fun `a letter hit on the key beside its own is mended after another script`() {
        for (previous in PREVIOUS) for ((typed, meant) in listOf("setvice" to "service", "uodate" to "update", "sccount" to "account")) {
            assertNull("$previous $typed, before #1167", before.correct(typed, previous).autoCorrection)
            assertEquals("$previous $typed", meant, en.correct(typed, previous).autoCorrection)
            assertEquals("$previous $typed, touched", meant, en.correct(typed, previous, centred(typed)).autoCorrection)
        }
    }

    @Test
    fun `what may be a name, a code or a term still needs the greater lead`() {
        // The same slips with a capital, inside a name in camelCase, with a digit: not put in.
        for (previous in PREVIOUS) for (typed in listOf("Setvice", "SETVICE", "setVice", "uodate2", "regex", "mesage")) {
            val r = en.correct(typed, previous)
            assertNull("$previous $typed: ${r.suggestions}", r.autoCorrection)
        }
    }

    @Test
    fun `short words are judged as before`() {
        val short = terms().filter { it.length < 5 } + listOf("tewt", "cose", "fille", "wotk", "lunk")
        for (word in short.filter { it.length < 5 }) assertEquals(word, before.correct(word, "про").autoCorrection, en.correct(word, "про").autoCorrection)
    }

    @Test
    fun `no more technical terms are changed inside another script than before`() {
        val terms = terms()
        assertTrue("${terms.size} terms", terms.size >= MIN_TERMS)
        for (previous in PREVIOUS) for (touched in listOf(false, true)) {
            fun changed(c: Corrector) = terms.mapNotNull { w ->
                c.correct(w, previous, if (touched) centred(w) else null).autoCorrection?.takeIf { !it.equals(w, ignoreCase = true) }?.let { "$w -> $it" }
            }
            val (then, now) = changed(before) to changed(en)
            println("TERMS after $previous, touched $touched: changed before ${then.size}, now ${now.size} of ${terms.size}")
            assertEquals("newly changed after $previous, touched $touched", emptyList<String>(), now - then.toSet())
            assertTrue("changed ${now.size}: $now", now.size <= MAX_CHANGED)
        }
    }

    @Test
    fun `alone and after an English word nothing is different`() {
        for (previous in listOf(null, BigramModel.START, "the")) for (word in terms() + listOf("setvice", "uodate", "sccount", "mesage")) {
            assertEquals("$previous $word", before.correct(word, previous).autoCorrection, en.correct(word, previous).autoCorrection)
        }
    }

    /** The terms of the list that the English dictionary does not know. */
    private fun terms(): List<String> = File(TestData.resourceDir, FrozenEval.TERMS_FILE).readLines(Charsets.UTF_8)
        .filter { !it.startsWith("#") }.flatMap { it.split(' ') }.filter { it.isNotBlank() }.distinct().filter { !en.isKnown(it) }

    private companion object {
        val PREVIOUS = listOf("про", "это", "את", "זה")
        const val MIN_TERMS = 300
        /** As many as before #1167. */
        const val MAX_CHANGED = 45
    }
}