package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The per-language rules as data (#476): every bundled language gets exactly the rules it had in
 * code before, value for value, and any other language gets none.
 */
class LanguageRulesTest {

    /** The rules as Languages.kt held them in code before #476, copied here to pin them. */
    private object Before {
        val hebrewPrefixes = listOf(
            "ו", "ה", "ב", "כ", "ל", "מ", "ש",
            "וה", "וב", "וכ", "ול", "ומ", "וש", "שה", "שב", "שכ", "של", "שמ", "כש", "מה",
            "וכש", "ושה", "כשה", "ומה", "ושב", "ושל",
        )
        const val HEBREW_NON_FINAL = "כמנפצ"
        val russianParticles = HyphenParticles(suffixes = listOf("то", "либо", "нибудь"), prefixes = listOf("кое"))

        fun wordPrefixes(lang: String): List<String> = if (lang == "he") hebrewPrefixes else emptyList()

        fun isPlausibleSpelling(lang: String, word: String): Boolean =
            if (lang == "he") word.isEmpty() || word.last() !in HEBREW_NON_FINAL else true

        fun hyphenParticles(lang: String): HyphenParticles? = when (lang) {
            "ru" -> russianParticles
            "he" -> null
            else -> HyphenParticles.NONE
        }
    }

    private val languages = listOf("en", "ru", "he", "uk", "de", "ar", "")

    @Test
    fun `every language gets the prefixes and hyphen particles it had in code`() {
        for (lang in languages) {
            val rules = LanguageRules.builtIn(lang)
            assertEquals(lang, Before.wordPrefixes(lang), rules.wordPrefixes)
            assertEquals(lang, Before.hyphenParticles(lang), rules.hyphenParticles)
        }
    }

    @Test
    fun `Hebrew keeps its exact rules`() {
        val he = LanguageRules.builtIn("he")
        assertSame(LanguageRules.HEBREW, he)
        assertEquals(26, he.wordPrefixes.size)
        assertEquals(Before.hebrewPrefixes, he.wordPrefixes) // the same order too
        assertEquals(Before.HEBREW_NON_FINAL, he.nonFinalLetters)
        assertNull(he.hyphenParticles) // no maqaf put back
    }

    @Test
    fun `Russian keeps its hyphen particles and nothing else`() {
        val ru = LanguageRules.builtIn("ru")
        assertSame(LanguageRules.RUSSIAN, ru)
        assertEquals(listOf("то", "либо", "нибудь"), ru.hyphenParticles!!.suffixes)
        assertEquals(listOf("кое"), ru.hyphenParticles!!.prefixes)
        assertEquals(emptyList<String>(), ru.wordPrefixes)
        assertEquals("", ru.nonFinalLetters)
    }

    @Test
    fun `English and every language without rules get none`() {
        for (lang in listOf("en", "uk", "de", "ar", "xx")) {
            assertSame(lang, LanguageRules.DEFAULT, LanguageRules.builtIn(lang))
        }
        assertEquals(LanguageRules(emptyList(), "", HyphenParticles.NONE), LanguageRules.DEFAULT)
    }

    @Test
    fun `spelling is judged as before, for every word of every dictionary`() {
        val samples = listOf("", "a", "ש", "של", "שלום", "כ", "תוכ", "תוך", "מלכ", "מלך", "ספר", "סופ", "אמן", "אמנ", "ארצ", "ארץ")
        for (lang in TestData.shippedLanguages) {
            val rules = LanguageRules.builtIn(lang)
            val lexicon = TestData.lexicon(lang)
            val words = samples + (0 until lexicon.size).map(lexicon::word)
            for (word in words) {
                assertEquals("$lang '$word'", Before.isPlausibleSpelling(lang, word), rules.isPlausibleSpelling(word))
            }
        }
    }

    @Test
    fun `a Hebrew regular letter cannot end a word, its final form can`() {
        val he = LanguageRules.HEBREW
        for (letter in "כמנפצ") assertFalse("$letter", he.isPlausibleSpelling("א$letter"))
        for (letter in "ךםןףץ") assertTrue("$letter", he.isPlausibleSpelling("א$letter"))
        assertTrue(he.isPlausibleSpelling("כא")) // only the last letter counts
        assertTrue(LanguageRules.DEFAULT.isPlausibleSpelling("תוכ"))
    }
}
