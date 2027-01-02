package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One spelling slip in a long Russian word goes in also when the word is past the common words
 * (#803): "арестократия" (е for и, ten letters and more, [LanguageRules.rareSpellingSlipLength]) became
 * nothing, as its word is not among the [Corrector.COMMON_WORDS]. A slip in the last letters stays as
 * before: there the typed word is often another form the dictionary lacks ("встретившейся", not
 * "встретившийся"). English keeps the rule off.
 */
class LongWordSpellingSlipTest {
    private val ru = TestData.corrector("ru", withAbbreviations = true, withNames = true)
    private val before = TestData.corrector("ru", Corrector.Config(spellingSlipRareLength = Int.MAX_VALUE), withAbbreviations = true, withNames = true)
    private val contexts = listOf(null, BigramModel.START, "эта")

    @Test
    fun `a vowel slip in a long rarer word is put right`() {
        for (previous in contexts) {
            assertEquals("$previous", "аристократия", ru.correct("арестократия", previous).autoCorrection)
            assertNull("$previous, before", before.correct("арестократия", previous).autoCorrection)
        }
        assertEquals("пластиковый", ru.correct("плостиковый", "расплавить").autoCorrection)
    }

    @Test
    fun `a slip in the last letters of a long word stays as typed`() {
        val form = "встретившейся"
        assertFalse("the dictionary knows it now: take another form it lacks", ru.isKnown(form))
        val anyLetter = TestData.corrector("ru", Corrector.Config(spellingSlipRareEnding = 0), withAbbreviations = true, withNames = true)
        for (previous in contexts + "марины") {
            assertEquals("$previous", before.correct(form, previous).autoCorrection, ru.correct(form, previous).autoCorrection)
            assertEquals("$previous, without the rule", "встретившийся", anyLetter.correct(form, previous).autoCorrection)
        }
    }

    @Test
    fun `a word the user kept stays`() {
        val c = TestData.corrector("ru", withAbbreviations = true, withNames = true)
        assertEquals("дезориентирован", c.correct("дизориентирован", "был").autoCorrection)
        c.addUserWord("дизориентирован")
        assertNull(c.correct("дизориентирован", "был").autoCorrection)
    }

    @Test
    fun `a word with a capital stays, at a sentence start too`() {
        assertNull(ru.correct("Арестократия", "эта").autoCorrection)
        assertNull(ru.correct("Дизориентирован", "был").autoCorrection)
        // Names the dictionary lacks, one slip from a word (#848).
        for (typed in listOf("Алексиевич", "Новосильцев", "Бонковская")) for (previous in listOf(null, BigramModel.START)) {
            assertEquals("$typed $previous", before.correct(typed, previous).autoCorrection, ru.correct(typed, previous).autoCorrection)
        }
    }

    @Test
    fun `a real word one slip from another word stays as typed`() {
        // Each is a word of its own, one spelling slip from a more common one (#848): the dictionary knows
        // them (tools/dict_paradigms), so none is taken for a slip.
        val real = listOf("митрополия", "митрополии", "развевающаяся", "приуменьшать", "приуменьшении",
            "претворяющиеся", "сосредоточивается")
        for (typed in real) for (previous in contexts) {
            assertNull("$typed $previous", ru.correct(typed, previous).autoCorrection)
        }
    }

    @Test
    fun `a real word that writers mean as another is put right`() {
        // Real words, but "в кротчайшие сроки" means "кратчайшие" in 15 of 16 uses, and every "аппозиционный"
        // the second review of #848 met meant "оппозиционный": tools/dict_paradigms/exclude leaves them out. The
        // rarer word "оппозиционный" goes in with no word before only; after a word it stays as typed, as on master.
        assertEquals("кратчайшие", ru.correct("кротчайшие", "в").autoCorrection)
        for (previous in contexts + "в") {
            assertEquals("$previous", "кратчайшие", ru.correct("кротчайшие", previous).autoCorrection)
        }
        assertEquals("оппозиционный", ru.correct("аппозиционный").autoCorrection)
    }

    @Test
    fun `a word of one morphology dictionary only stays as typed`() {
        // OpenCorpora has them, the second dictionary of tools/dict_paradigms does not: they stay out of the
        // dictionary, and the slip table's real words keep them as typed (#848). "окачуриться" is the price:
        // a misspelling of "окочуриться" the morphology has as a word, left as typed too.
        val slips = TestData.spellingSlips("ru")
        val withoutList = TestData.source("ru").open(LanguageEntry.SPELLING)!!.use { r ->
            SpellingSlips.load(r.readLines().takeWhile { !it.startsWith("# Real words") }.joinToString("\n").reader().buffered())
        }
        val unguarded = TestData.corrector("ru", withAbbreviations = true, withNames = true, slips = withoutList)
        for (typed in listOf("перифразировать", "интраверты", "вымалевать", "окачуриться")) {
            assertTrue(typed, typed in slips.realWords)
            for (previous in contexts) assertNull("$typed $previous", ru.correct(typed, previous).autoCorrection)
        }
        // Nine letters: under the rule's length, so not listed, and as typed anyway.
        for (previous in contexts) assertNull("интраверт $previous", ru.correct("интраверт", previous).autoCorrection)
        assertEquals("перефразировать", unguarded.correct("перифразировать").autoCorrection)
        assertEquals("окочуриться", unguarded.correct("окачуриться").autoCorrection)
        // Real words neither dictionary has, kept by hand (tools/dict_paradigms/as_typed, the second review of
        // #848): "токсидермия" (a skin disease), "бритонский" (Brythonic), the surname "алексиевич" typed small.
        for ((typed, slip) in listOf("токсидермия" to "таксидермия", "токсидермии" to "таксидермии", "бритонского" to "британского")) {
            assertTrue(typed, typed in slips.realWords)
            for (previous in contexts) assertNull("$typed $previous", ru.correct(typed, previous).autoCorrection)
            assertEquals(typed, slip, unguarded.correct(typed).autoCorrection)
        }
        // Listed too, but "британский" and "Алексеевич" are common words: the rule for those changes these as on
        // master, and the list is for the rarer words' rule only.
        for (typed in listOf("бритонский", "алексиевич")) {
            assertTrue(typed, typed in slips.realWords)
            for (previous in contexts) assertEquals("$typed $previous", before.correct(typed, previous), ru.correct(typed, previous))
        }
        // Only that rule reads them: such a word is still no word of the dictionary.
        assertFalse(ru.isKnown("перифразировать"))
        assertTrue(withoutList.realWords.isEmpty())
    }

    @Test
    fun `a one-word line of the slip table is a real word, not a slip`() {
        val s = SpellingSlips.load("и\tе\t0.9\n# a comment\nперифразировать\nОкачуриться # note\nх\n".reader().buffered())
        assertEquals(setOf("перифразировать", "окачуриться"), s.realWords)
        assertEquals(1, s.size)
    }

    @Test
    fun `a shorter word, and any English word, is judged as before`() {
        // Eight and nine letters: under the length the rarer word needs.
        for (typed in listOf("пеончики", "кастрюлик", "акворелей")) {
            for (previous in contexts) assertEquals("$typed $previous", before.correct(typed, previous), ru.correct(typed, previous))
        }
        val en = TestData.corrector("en")
        val enBefore = TestData.corrector("en", Corrector.Config(spellingSlipRareLength = Int.MAX_VALUE))
        for (typed in listOf("sergeivich", "enticipating")) for (previous in listOf(null, BigramModel.START)) {
            assertEquals("$typed $previous", enBefore.correct(typed, previous), en.correct(typed, previous))
        }
    }
}
