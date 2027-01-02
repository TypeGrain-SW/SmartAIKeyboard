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

    /** Czech as its pack counts it: [pairs] are the word pairs, the list of them cut at their least count. */
    private fun small(words: String, pairs: String, layout: String = "en"): Corrector {
        val list = Lexicon.load(words.trimIndent().replace(' ', '\t').reader().buffered())
        val model = BigramModel.load(pairs.trim().lines().joinToString("\n") { it.trim().substringBeforeLast(' ') + "\t" + it.substringAfterLast(' ') }
            .reader().buffered(), list)
        return Languages.buildCorrector(LanguageRules.DEFAULT, list, TestData.letterRows(layout), true, bigrams = model)
    }

    /** Counts of the Czech pack; "ostatní" stands for all the other words. */
    private val czechWords = """
        ostatní 912000000
        tom 24226634
        v 18778982
        a 15959477
        už 3064857
        viděl 620980
        toma 8311
    """

    private val czechPairs = """
        <s> ostatní 8479181
        <s> tom 620131
        tom ostatní 810423
        tom a 13499
        a ostatní 2094930
        a v 95557
        a už 1559
        viděl ostatní 15479
        viděl tom 120
        toma ostatní 117
        toma a 34
    """

    @Test
    fun `a rare listed word that is two very common ones stays where the pairs were cut (#1081)`() {
        // The pack's list of pairs ends at 25: "viděl toma" and "toma už" may have been seen 24 times and not be in it.
        val cs = small(czechWords, "$czechPairs    v ostatní 25")
        for (context in listOf(BigramModel.START, "viděl")) for (next in listOf("už", "v")) {
            val split = cs.splitBack("toma", context, next, keyboardCapital = true)!!
            assertEquals("tom a", split.split)
            assertFalse("$context toma $next: ${split.lead}", split.made)
        }
        assertNull(made(cs, "Toma", BigramModel.START, "už"))
        // As it is finished it stays, and the two words are in the strip.
        for ((typed, context) in listOf("Toma" to BigramModel.START, "toma" to "viděl")) {
            val result = cs.correct(typed, context, autoCapital = typed == "Toma")
            assertNull(result.autoCorrection)
            assertTrue("${result.suggestions}", result.suggestions.any { it.text.equals("tom a", ignoreCase = true) })
        }
    }

    @Test
    fun `the same in cyrillic letters (#1081)`() {
        // Counts of the Serbian pack, its pairs cut at 11.
        val sr = small("""
            остало 937000000
            је 49221447
            то 10587631
            рекао 1424686
            му 1124401
            кажи 113573
            тому 5444
        """, """
            <s> остало 4852024
            <s> то 64999
            то остало 217119
            то му 385
            му остало 26460
            му је 24645
            му рекао 225
            кажи остало 1516
            кажи му 216
            тому остало 26
            је остало 11
        """, "ru")
        for (next in listOf("је", "рекао")) for (context in listOf(BigramModel.START, "кажи")) {
            assertNull("$context $next", made(sr, "тому", context, next))
        }
    }

    @Test
    fun `where the list has every pair seen, the same word is still split (#1081)`() {
        // One pair was seen once, so nothing was cut: "toma už" was never seen at all.
        val cs = small(czechWords, "$czechPairs    v ostatní 1")
        assertEquals("tom a", made(cs, "toma", BigramModel.START, "už"))
        assertEquals("tom a", made(cs, "toma", BigramModel.START, "v"))
    }

    @Test
    fun `the pairs of the app's own lists count as not cut (#1081)`() {
        for (lang in listOf("en", "ru", "he")) assertFalse(
            "$lang: no pair of the list has the count 1 any more, so a pair it lacks now counts as perhaps seen (BigramModel.isCut). " +
                "Fewer listed words are then split by the next word, and more splits are offered: run ContextEvalTest and look at " +
                "the glued pairs split back before you take the new list, or keep the pairs with the count 1.",
            TestData.bigrams(lang).isCut,
        )
    }

    @Test
    fun `a far rarer word is still split where the pairs were cut (#1081)`() {
        val cs = small(czechWords.trimIndent() + "\ntomv 90", "$czechPairs    tom v 9000\n        v už 9000\n        v ostatní 25")
        assertEquals("tom v", made(cs, "tomv", BigramModel.START, "už"))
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
