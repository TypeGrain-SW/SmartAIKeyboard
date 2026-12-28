package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hebrew loan words that end in the plain letter פ (#868): "טיפ", "קליפ", "סטארטאפ". The rule that a regular
 * letter never ends a Hebrew word keeps judging every word the list does not have: "סופ" is a typo of "סוף".
 */
class HebrewLoanPeTest {
    private val he = TestData.corrector("he")
    private val lexicon = TestData.lexicon("he")
    private val before: Corrector by lazy { TestData.correctorLeaving("he", lexicon.words().filter { it.endsWith('פ') }.toSet()) }

    private val loanWords = listOf("טיפ", "קליפ", "סטארטאפ", "מייקאפ", "קטשופ", "סקייפ", "פופ", "היפ", "הופ", "טרמפ", "פיליפ", "ג'יפ", "צ'יפ")

    @Test
    fun `the loan words are in the list and known, with a prefix too`() {
        for (w in loanWords) for (form in listOf(w, "ה$w", "ב$w", "ל$w")) {
            assertTrue("$form known", he.isKnown(form))
        }
        for (w in loanWords) assertTrue("$w in the list", lexicon.contains(w))
        assertTrue("with the geresh sign", he.isKnown("ג׳יפ"))
        assertTrue("with the geresh sign", he.isKnown("צ׳יפ"))
    }

    @Test
    fun `a loan word typed right is not changed`() {
        for (w in loanWords) for (typed in listOf(w, "ה$w", "ל$w")) for (p in listOf("אכלתי", BigramModel.START)) {
            val r = he.correct(typed, p)
            assertTrue("$typed known after $p", r.typedIsKnown)
            assertNull("$typed after $p is not changed", r.autoCorrection)
        }
    }

    @Test
    fun `the words that were changed to other words before are not`() {
        for ((typed, was) in listOf("טיפ" to "טיפש", "קליפ" to "קליף", "ג'יפ" to "ג'ים", "צ'יפ" to "צ'יף")) {
            assertEquals("$typed was changed before", was, before.correct(typed, "אכלתי").autoCorrection)
            assertNull("$typed now", he.correct(typed, "אכלתי").autoCorrection)
        }
    }

    @Test
    fun `a word with the final ף typed with a פ is put right, as before`() {
        val words = listOf("סוף", "כסף", "עייף", "אלוף", "חלוף", "נסוף", "חרוף", "עוף", "רעף")
        var checked = 0
        for (w in words) for (prefix in listOf("", "ב")) {
            val right = prefix + w
            if (!lexicon.contains(w)) continue
            val typed = right.dropLast(1) + 'פ'
            if (lexicon.contains(typed)) continue
            for (p in listOf("אכלתי", BigramModel.START)) {
                checked++
                assertEquals("$typed after $p: as before", before.correct(typed, p).autoCorrection, he.correct(typed, p).autoCorrection)
                assertFalse("$typed is not a word", he.isKnown(typed))
            }
        }
        assertTrue("some checked: $checked", checked > 10)
        for (w in listOf("סוף", "כסף", "עייף")) {
            val typed = w.dropLast(1) + 'פ'
            assertEquals(w, he.correct(typed, "אכלתי").autoCorrection)
        }
    }

    @Test
    fun `the list holds no word that ends in a non-final letter but the loan words`() {
        // The list's own cleaning: a word ending in כ מ נ צ is a typo; only פ has loan words.
        val bad = lexicon.words().filter { it.last() in "כמנצ" }
        assertEquals("words ending in כ מ נ צ", emptyList<String>(), bad)
        val pe = lexicon.words().filter { it.endsWith('פ') }
        assertTrue("loan words ending in פ: ${pe.size}", pe.size in 150..400)
        // Never a typo of a common word with the final ף ("סופ", "בסופ", "אפ").
        for (typo in listOf("סופ", "בסופ", "האפ", "אפ", "כספ", "עייפ")) assertFalse("$typo not in the list", lexicon.contains(typo))
    }
}
