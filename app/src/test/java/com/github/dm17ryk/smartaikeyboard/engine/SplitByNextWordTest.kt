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
        assertEquals("Так ты", made(ru, "Такты", BigramModel.START, "думаешь"))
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
    fun `a name of the list typed with its capital stays whole (#1081)`() {
        // Rare beside its two halves, as the Czech pack counts them: "Včera jsem viděl Toma v parku".
        val words = Lexicon.load("tom\t24000000\na\t30000000\nv\t20000000\nviděl\t200000\ntoma\t8311\nparku\t30000\n".reader().buffered())
        val pairs = BigramModel.load("tom a\t9000\na v\t90000\nv parku\t5000\nviděl tom\t50\n".reader().buffered(), words)
        val cs = Languages.buildCorrector(LanguageRules.DEFAULT, words, TestData.letterRows("en"), true, bigrams = pairs,
            properNouns = ProperNouns.load("Toma\n".reader().buffered()))
        assertEquals("tom a", made(cs, "toma", "viděl", "v"))
        assertNull(made(cs, "Toma", "viděl", "v"))
        // At the start of a sentence every word has a capital.
        assertEquals("Tom a", made(cs, "Toma", BigramModel.START, "v"))
        // Names of the English and Russian lists.
        val enNames = TestData.corrector("en", withNames = true)
        val ruNames = TestData.corrector("ru", withNames = true)
        for ((c, word, around) in listOf(Triple(enNames, "Justin", "what" to "the"), Triple(enNames, "Isis", "what" to "the"),
            Triple(ruNames, "Нина", "его" to "втором"), Triple(ruNames, "Яна", "что" to "день"))) {
            assertTrue(word, made(c, word.lowercase(), around.first, around.second) != null)
            assertNull(word, made(c, word, around.first, around.second))
        }
    }

    @Test
    fun `a word the user kept is never split`() {
        val c = TestData.corrector("ru")
        assertEquals("так ты", made(c, "такты", null, "думаешь"))
        c.addUserWord("такты")
        assertNull(c.splitBack("такты", null, "думаешь"))
    }

    @Test
    fun `a word no list has is split only by what the corrector gave for it, and never one the user kept (#414)`() {
        val c = TestData.corrector("ru")
        val result = c.correct("значатв", "многое")
        assertNull(result.autoCorrection)
        assertNull(c.splitBack("значатв", "многое", "политических"))
        assertNull(c.splitBack("значатв", "многое", "вобщеее", result))
        assertEquals("значат в", c.splitBack("значатв", "многое", "политических", result)!!.takeIf { it.made }?.split)
        c.addUserWord("значатв")
        assertNull(c.splitBack("значатв", "многое", "политических", result))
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
