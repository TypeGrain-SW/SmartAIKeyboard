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

        /** Corrector.EQUIVALENT: pairs that are practically the same key, in every language. */
        val EQUIVALENT = mapOf('ё' to 'е', 'ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')
        /** Inflections.FINAL_FORMS: a letter -> its form at the end of a word. */
        val INFLECTION_FINAL_FORMS = mapOf('כ' to 'ך', 'מ' to 'ם', 'נ' to 'ן', 'פ' to 'ף', 'צ' to 'ץ')
        /** AutocorrectSession.HEBREW_MARKS and LearnRule.HEBREW_MARKS. */
        const val HEBREW_MARKS = "׳״"

        /** Corrector.spellingKey, the same in every language. */
        fun spellingKey(word: String): String = word.lowercase().replace('ё', 'е')

        fun wordPrefixes(lang: String): List<String> = if (lang == "he") hebrewPrefixes else emptyList()

        fun isPlausibleSpelling(lang: String, word: String): Boolean =
            if (lang == "he") word.isEmpty() || word.last() !in HEBREW_NON_FINAL else true

        fun hyphenParticles(lang: String): HyphenParticles? = when (lang) {
            "ru" -> russianParticles
            "he" -> null
            else -> HyphenParticles.NONE
        }

        /** LanguageRules.builtIn("he") as code held it before its manifest (#476 step 1). */
        val HEBREW = LanguageRules(
            wordPrefixes = hebrewPrefixes,
            nonFinalLetters = HEBREW_NON_FINAL,
            hyphenParticles = null,
            finalForms = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ'),
            wordMarks = HEBREW_MARKS,
        )

        /** LanguageRules.builtIn("ru") as code held it before its manifest, and the rule added since (#803). */
        val RUSSIAN = LanguageRules(hyphenParticles = russianParticles, equivalentLetters = mapOf('ё' to 'е'), rareSpellingSlipLength = 10, gluedParticles = "жб")
    }

    @Test
    fun `the bundled manifests give exactly the rules code held, in the same order`() {
        val he = LanguageRules.builtIn("he")
        assertEquals(Before.HEBREW, he)
        assertEquals(Before.HEBREW.finalForms.entries.toList(), he.finalForms.entries.toList())
        assertEquals(Before.HEBREW.sameKeyLetters.entries.toList(), he.sameKeyLetters.entries.toList())
        assertEquals(Before.RUSSIAN, LanguageRules.builtIn("ru"))
        assertSame(LanguageRules.DEFAULT, LanguageRules.builtIn("en"))
        for (lang in KnownLanguages.ids) assertSame(lang, KnownLanguages.byId(lang)!!.rules, LanguageRules.builtIn(lang))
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
        assertEquals(Before.HEBREW, he)
        assertEquals(26, he.wordPrefixes.size)
        assertEquals(Before.hebrewPrefixes, he.wordPrefixes) // the same order too
        assertEquals(Before.HEBREW_NON_FINAL, he.nonFinalLetters)
        assertNull(he.hyphenParticles) // no maqaf put back
    }

    @Test
    fun `Russian keeps its hyphen particles and nothing else`() {
        val ru = LanguageRules.builtIn("ru")
        assertEquals(Before.RUSSIAN, ru)
        assertEquals(listOf("то", "либо", "нибудь"), ru.hyphenParticles!!.suffixes)
        assertEquals(listOf("кое"), ru.hyphenParticles!!.prefixes)
        assertEquals(emptyList<String>(), ru.wordPrefixes)
        assertEquals("", ru.nonFinalLetters)
        assertEquals(mapOf('ё' to 'е'), ru.equivalentLetters)
        assertEquals(emptyMap<Char, Char>(), ru.finalForms)
        assertEquals("", ru.wordMarks)
        assertEquals(10, ru.rareSpellingSlipLength)
        assertEquals("жб", ru.gluedParticles)
    }

    @Test
    fun `Russian ё and е are one spelling and practically one key`() {
        val ru = LanguageRules.builtIn("ru")
        assertEquals("все", ru.spellingKey("всё"))
        assertEquals("все", ru.spellingKey("ВСЁ"))
        assertEquals(ru.spellingKey("ещё"), ru.spellingKey("еще"))
        assertEquals(mapOf('ё' to 'е'), ru.sameKeyLetters)
        // Other languages keep ё apart: the rule is Russian, not global.
        assertEquals("всё", LanguageRules.DEFAULT.spellingKey("Всё"))
    }

    @Test
    fun `Hebrew final forms are its non-final letters' end forms`() {
        val he = LanguageRules.builtIn("he")
        assertEquals(mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ'), he.finalForms)
        assertEquals(he.nonFinalLetters.toSet(), he.finalForms.values.toSet())
        assertEquals(he.finalForms, he.sameKeyLetters)
        assertEquals(emptyMap<Char, Char>(), he.equivalentLetters)
        // A final form is not another spelling of a word: "מלך" and "מלכ" stay apart, as before.
        assertEquals("מלכ", he.spellingKey("מלכ"))
        assertEquals("מלך", he.spellingKey("מלך"))
    }

    @Test
    fun `Hebrew geresh and gershayim are its word marks`() {
        assertEquals("׳״", LanguageRules.builtIn("he").wordMarks)
        assertEquals("", LanguageRules.builtIn("ru").wordMarks)
        assertEquals("", LanguageRules.builtIn("en").wordMarks)
    }

    @Test
    fun `a language without rules has no letter equivalences, final forms or word marks`() {
        val rules = LanguageRules.builtIn("de")
        assertSame(LanguageRules.DEFAULT, rules)
        assertEquals(emptyMap<Char, Char>(), rules.equivalentLetters)
        assertEquals(emptyMap<Char, Char>(), rules.finalForms)
        assertEquals(emptyMap<Char, Char>(), rules.sameKeyLetters)
        assertEquals("", rules.wordMarks)
        assertEquals("straße", rules.spellingKey("Straße"))
    }

    @Test
    fun `the letter pairs the corrector held in code are the bundled languages' rules`() {
        val sameKey = KnownLanguages.bundled.flatMap { it.rules.sameKeyLetters.entries }.associate { it.toPair() }
        assertEquals(Before.EQUIVALENT, sameKey)
        val finalOf = LanguageRules.builtIn("he").finalForms.entries.associate { (final, regular) -> regular to final }
        assertEquals(Before.INFLECTION_FINAL_FORMS, finalOf)
        assertEquals(Before.HEBREW_MARKS, KnownLanguages.wordMarks)
    }

    @Test
    fun `spelling keys are as before, for every word of every dictionary`() {
        for (lang in TestData.shippedLanguages) {
            val rules = LanguageRules.builtIn(lang)
            val lexicon = TestData.lexicon(lang)
            for (id in 0 until lexicon.size) {
                val word = lexicon.word(id)
                assertEquals("$lang '$word'", Before.spellingKey(word), rules.spellingKey(word))
            }
        }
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
        val he = LanguageRules.builtIn("he")
        for (letter in "כמנפצ") assertFalse("$letter", he.isPlausibleSpelling("א$letter"))
        for (letter in "ךםןףץ") assertTrue("$letter", he.isPlausibleSpelling("א$letter"))
        assertTrue(he.isPlausibleSpelling("כא")) // only the last letter counts
        assertTrue(LanguageRules.DEFAULT.isPlausibleSpelling("תוכ"))
    }
}
