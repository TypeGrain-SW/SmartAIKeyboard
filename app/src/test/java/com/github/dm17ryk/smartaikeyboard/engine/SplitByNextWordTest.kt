package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dictionary word that should have been two ("такты" for "так ты"), told by the word after it
 * ([Corrector.splitBack], #190): split only when the two words, read with the words on both sides,
 * are far more likely than the word as typed.
 */
class SplitByNextWordTest {

    private val en = TestData.corrector("en")
    private val ru = TestData.corrector("ru")
    private val he = TestData.corrector("he")

    private fun made(c: Corrector, word: String, context: String?, next: String): String? =
        c.splitBack(word, context, next)?.takeIf { it.made }?.split

    @Test
    fun `a known word is split when the next word shows it was two (#190)`() {
        // Glued pairs the dictionary has as words of their own, in every language alike.
        assertEquals("так ты", made(ru, "такты", BigramModel.START, "думаешь"))
        assertEquals("так ты", made(ru, "такты", null, "думаешь"))
        assertEquals("я с", made(ru, "яс", "отношении", "вами"))
        assertEquals("how we", made(en, "howwe", "is", "do"))
        // No words of the lists since #931 and #954: they are split at their own space, without the next word.
        assertEquals("in the", en.correct("inthe", "creatures").autoCorrection)
        assertEquals("как ты", ru.correct("какты", BigramModel.START).autoCorrection)
        assertEquals("אני לא", he.correct("אנילא", BigramModel.START).autoCorrection)
        assertEquals("it is", made(en, "itis", BigramModel.START, "wrong"))
        assertEquals("הוא שם", made(he, "הואשם", BigramModel.START, "לב"))
    }

    @Test
    fun `the split keeps the case typed`() {
        assertEquals("Как ты", made(ru, "Какты", BigramModel.START, "думаешь"))
    }

    @Test
    fun `words that are often meant as one stay as typed`() {
        val cases = listOf(
            // The issue's own cases, and the pairs it names where both readings are common.
            Triple(ru, "итак", "начнём"), Triple(ru, "потом", "пойдём"), Triple(ru, "зато", "быстро"),
            Triple(ru, "атак", "было"), Triple(ru, "итак", "понятно"), Triple(ru, "также", "можно"),
            Triple(ru, "нато", "расширяется"), Triple(ru, "потом", "что"), Triple(ru, "зато", "что"),
            Triple(ru, "также", "как"), Triple(ru, "нато", "и"),
            Triple(en, "into", "the"), Triple(en, "maybe", "we"), Triple(en, "maybe", "it"), Triple(en, "anyway", "i"),
            Triple(en, "together", "with"), Triple(en, "another", "day"), Triple(en, "cannot", "be"),
            Triple(en, "without", "a"), Triple(en, "already", "done"), Triple(en, "away", "from"),
        )
        for ((c, word, next) in cases) {
            for (context in listOf(null, BigramModel.START, "раз", "and")) {
                assertNull("$context $word $next", made(c, word, context, next))
            }
        }
    }

    @Test
    fun `hebrew words stay whole in their own sentences`() {
        // Common words the dictionary also has as two words, each followed by a word it goes with.
        val cases = listOf("בסדר" to "גמור", "אולי" to "נלך", "יותר" to "טוב", "באמת" to "לא", "היום" to "בבוקר", "שלום" to "לכולם")
        for ((word, next) in cases) {
            for (context in listOf(null, BigramModel.START)) assertNull("$word $next", made(he, word, context, next))
        }
    }

    @Test
    fun `nothing is split without the word after it known, nor into a half that never stands alone`() {
        assertNull(ru.splitBack("такты", null, "вобщеее"))
        // Hebrew prefixes are written onto the next word, never apart (Languages: wordPrefixes).
        val prefixed = he.splitBack("והבית", BigramModel.START, "שלנו")
        assertTrue(prefixed == null || prefixed.split.split(' ').none { it.length == 1 })
    }

    @Test
    fun `a word the user kept is never split`() {
        val c = TestData.corrector("ru")
        assertEquals("так ты", made(c, "такты", null, "думаешь"))
        c.addUserWord("такты")
        assertNull(c.splitBack("такты", null, "думаешь"))
    }

    @Test
    fun `the lead says how far the split is ahead of the word`() {
        val s = ru.splitBack("такты", null, "думаешь")!!
        assertTrue(s.made)
        assertTrue(s.lead > Corrector.Config().splitBackMargin)
        // The issue's own "атак вообще" reads better as "а так вообще", but not by the margin: the word
        // pair data has no pair at all after "атак", so "вообще" after it is as likely as anywhere,
        // and "атак было" (attacks were) leads by almost as much. Logged as a near miss, kept.
        for (context in listOf(null, BigramModel.START)) {
            val near = ru.splitBack("атак", context, "вообще")!!
            assertEquals("а так", near.split)
            assertTrue(near.lead > 0)
            assertFalse(near.made)
        }
    }
}
