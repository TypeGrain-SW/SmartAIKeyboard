package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hyphenated words typed without the hyphen or with a space for it (#177). */
class HyphensTest {

    private val ru = TestData.corrector("ru")
    private val en = TestData.corrector("en")

    @Test
    fun `a hyphenated word typed as one word gets its hyphen back`() {
        val cases = listOf(
            "ктото" to "кто-то", "гдето" to "где-то", "изза" to "из-за", "вопервых" to "во-первых",
            "чтото" to "что-то", "коечто" to "кое-что", "когдалибо" to "когда-либо",
            "гденибудь" to "где-нибудь", "попрежнему" to "по-прежнему", "Ктото" to "Кто-то",
        )
        for ((typed, expected) in cases) for (context in listOf(null, BigramModel.START, "и")) {
            val result = ru.correct(typed, context)
            assertEquals("$typed after $context", expected, result.autoCorrection)
            assertEquals("$typed after $context", expected, result.suggestions.first().text)
        }
    }

    @Test
    fun `a missing hyphen next to a typo is put back too`() {
        assertEquals("по-русски", ru.correct("поруски").autoCorrection)
        assertEquals("кто-то", ru.correct("ктотл").autoCorrection)
    }

    @Test
    fun `words split by a space are joined with a hyphen`() {
        val cases = listOf(
            listOf("кто", "то") to "кто-то", listOf("где", "то") to "где-то", listOf("из", "за") to "из-за",
            listOf("по", "русски") to "по-русски", listOf("во", "первых") to "во-первых",
            listOf("Кто", "то") to "Кто-то",
        )
        for ((parts, expected) in cases) for (context in listOf(null, BigramModel.START, "он")) {
            assertEquals("$parts after $context", expected, ru.tryMerge(parts, context))
        }
    }

    @Test
    fun `real-word pairs stay as typed and so-called так-же is never produced`() {
        for (word in listOf("также", "тоже", "чтобы", "зато")) for (context in listOf(null, "я", "и")) {
            val result = ru.correct(word, context)
            assertNull("$word after $context", result.autoCorrection)
            assertTrue("$word after $context: ${result.suggestions}", result.suggestions.none { it.text.contains('-') })
        }
        for (pair in listOf(listOf("так", "же"), listOf("то", "же"), listOf("что", "бы"), listOf("за", "то"))) {
            // Joining two real words into one ("я то же" -> "я тоже") stays the bigram model's
            // real-word choice, as before; a hyphen never comes into it.
            for (context in listOf(null, BigramModel.START, "я")) {
                val merged = ru.tryMerge(pair, context)
                assertTrue("$pair after $context: $merged", merged == null || merged == pair.joinToString(""))
            }
            assertNull("$pair", ru.hyphenWord(pair))
        }
        assertNull(ru.tryMerge(listOf("так", "же"), "я"))
        // Typos around "также" still find "также", never the subtitle typo "так-же" of the dictionary.
        for (typo in listOf("такде", "тпкже", "тагже", "такжн")) {
            val result = ru.correct(typo, "я")
            assertTrue("$typo: ${result.suggestions}", result.suggestions.none { it.text == "так-же" })
            assertFalse(result.autoCorrection == "так-же")
        }
    }

    @Test
    fun `english follows its dictionary`() {
        // "e-mail" (8903) and "email" (6010) are both common: the dictionary does not prefer one.
        assertNull(en.correct("email").autoCorrection)
        assertEquals("x-ray", en.correct("xray").autoCorrection)
        assertEquals("t-shirt", en.correct("tshirt").autoCorrection)
        // "e mail" may still be an accidental space in "email", never "e-mail" the dictionary does not prefer.
        assertTrue(en.tryMerge(listOf("e", "mail")) != "e-mail")
        // "broke down" and "well known" ("it is well known") are real words apart.
        assertNull(en.tryMerge(listOf("broke", "down"), "car"))
    }

    @Test
    fun `a one-letter part next to a word is a stray key, not a hyphen left out`() {
        // #586: "a-here" (25 in the subtitles) took "ahere" at a sentence start, ahead of "here".
        // The letters read better as a far more common word with one key too many, so the
        // hyphenated word only competes. Likewise a space left out after "i" or before "a".
        val hyphens = Hyphens(TestData.lexicon("en"), LanguageRules.builtIn("en").hyphenParticles)
        for (typed in listOf("ahere", "ican", "witha", "havea", "athe", "agoing")) {
            assertNull(typed, hyphens.ofJoined(typed))
            for (context in listOf(BigramModel.START, null, "and")) {
                val result = en.correct(typed, context)
                assertFalse("$typed after $context: ${result.autoCorrection}", result.autoCorrection.orEmpty().contains('-'))
            }
        }
        for (typed in listOf("ahere", "Ahere")) {
            val result = en.correct(typed, BigramModel.START)
            // A real word ("here", "where": a and w are neighbours) or the letters as typed.
            val fix = result.autoCorrection?.lowercase()
            assertTrue("$typed: $fix", fix == null || fix in setOf("here", "there", "where"))
            assertTrue("$typed: ${result.suggestions}", result.suggestions.first().text.lowercase() != "a-here")
        }
        // A one-letter part still makes its word where that word is not far rarer than the other
        // part ("t-shirt" 5219, "shirt" 30183), and letters the dictionary has as a word ("xray") are
        // judged as before.
        for (context in listOf(BigramModel.START, null, "a")) {
            assertEquals("tshirt after $context", "t-shirt", en.correct("tshirt", context).autoCorrection)
        }
        assertEquals("x-ray", hyphens.ofJoined("xray"))
        val ruHyphens = Hyphens(TestData.lexicon("ru"), LanguageRules.builtIn("ru").hyphenParticles)
        assertEquals("в-третьих", ruHyphens.ofJoined("втретьих"))
        assertEquals("в-третьих", ru.correct("втретьих", BigramModel.START).autoCorrection)
        // "так-с" (89) is 11000 times rarer than "так": "такс" is "так" with a stray key first.
        assertNull(ruHyphens.ofJoined("такс"))
    }

    @Test
    fun `a hyphenated word about as common as its joined spelling is still offered`() {
        // "e-mail" 8903 / "email" 6010, "co-worker" 798 / "coworker" 654, "веб-сайт" 239 / "вебсайт"
        // 155: both spellings are fine, so the hyphenated one completes a prefix and fixes a typo.
        val cases = listOf(
            Triple(en, "e-ma", "e-mail"), Triple(en, "e-mial", "e-mail"), Triple(en, "co-wroker", "co-worker"),
            Triple(ru, "веб-са", "веб-сайт"), Triple(ru, "веб-сафт", "веб-сайт"),
        )
        for ((corrector, typed, expected) in cases) {
            val suggestions = corrector.correct(typed).suggestions.map { it.text }
            assertTrue("$typed: $suggestions", expected in suggestions)
        }
        assertEquals("co-worker", en.correct("co-wroker").autoCorrection)
        assertEquals("веб-сайт", ru.correct("веб-сафт").autoCorrection)
    }

    @Test
    fun `a dictionary word is replaced by its hyphenated spelling only when that is far more common`() {
        // "wifi" (318) against "wi-fi" (1419), "timeout" (312) against "time-out" (1236): both are
        // words, so the hyphenated one is only offered, first.
        for ((typed, hyphenated) in listOf("wifi" to "wi-fi", "timeout" to "time-out", "standup" to "stand-up")) {
            for (context in listOf(null, BigramModel.START, "the")) {
                val result = en.correct(typed, context)
                assertNull("$typed after $context", result.autoCorrection)
                assertEquals("$typed after $context", hyphenated, result.suggestions.first().text)
            }
        }
        // "чтото" (89) against "что-то" (162833): 1800 times, a typo. Likewise "изза" (1300 times),
        // "помоему" (140 times) and "дайка" (32 times).
        for ((typed, hyphenated) in listOf("чтото" to "что-то", "изза" to "из-за", "помоему" to "по-моему", "дайка" to "дай-ка")) {
            assertEquals(typed, hyphenated, ru.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `the strength setting moves the bar for a hyphenated spelling of a dictionary word`() {
        val gentle = TestData.corrector("ru").apply { strength = AutocorrectStrength.GENTLE.boldness }
        // "дайка" is 32 times rarer than "дай-ка": enough for the normal setting, not for the gentle one.
        assertNull(gentle.correct("дайка").autoCorrection)
        assertEquals("дай-ка", gentle.correct("дайка").suggestions.first().text)
        // Far rarer typos are still fixed gently.
        for ((typed, hyphenated) in listOf("чтото" to "что-то", "изза" to "из-за", "помоему" to "по-моему")) {
            assertEquals(typed, hyphenated, gentle.correct(typed).autoCorrection)
        }
        val gentleEn = TestData.corrector("en").apply { strength = AutocorrectStrength.GENTLE.boldness }
        assertNull(gentleEn.correct("wifi").autoCorrection)
        val strongEn = TestData.corrector("en").apply { strength = AutocorrectStrength.STRONG.boldness }
        assertNull(strongEn.correct("wifi").autoCorrection)
    }

    @Test
    fun `the dash typed for a hyphen is looked up by parts`() {
        assertEquals("кто-то", ru.hyphenWord(listOf("кто", "то")))
        assertEquals("Из-за", ru.hyphenWord(listOf("Из", "за")))
        assertNull(ru.hyphenWord(listOf("москва", "петербург")))
        // Each letter keeps the case it was typed in.
        assertEquals("Нью-Йорк", ru.hyphenWord(listOf("Нью", "Йорк")))
        assertEquals("Нью-Йорк", ru.correct("НьюЙорк").autoCorrection)
        assertEquals("КТО-ТО", ru.correct("КТОТО").autoCorrection)
    }

    @Test
    fun `stammers are not hyphenated and Hebrew gets no hyphens back`() {
        assertEquals("нет", ru.correct("ннет", "его").autoCorrection)
        assertEquals("меня", ru.correct("мменя", "прошу").autoCorrection)
        assertEquals("will", en.correct("wwill", "he").autoCorrection)
        assertTrue(ru.correct("чтоо", "думаете").suggestions.none { it.text == "что-о" })
        assertNull(Hyphens(TestData.lexicon("ru"), null).ofJoined("ктото"))
        assertNull(LanguageRules.builtIn("he").hyphenParticles)
    }

    @Test
    fun `the hyphen index is quick to build and to ask`() {
        for (lang in listOf("ru", "en")) {
            val lexicon = TestData.lexicon(lang)
            val particles = LanguageRules.builtIn(lang).hyphenParticles
            Hyphens(lexicon, particles) // warm-up
            val t0 = System.nanoTime()
            val hyphens = Hyphens(lexicon, particles)
            val buildMs = (System.nanoTime() - t0) / 1e6
            val inputs = (0 until minOf(QUERIES, lexicon.size)).map { lexicon.word(it).replace("-", "") }
            val t1 = System.nanoTime()
            inputs.forEach { hyphens.ofJoined(it); hyphens.isDominated(it) }
            val perWordUs = (System.nanoTime() - t1) / 1e3 / inputs.size
            println("HYPHENS %s: index built in %.1f ms (on the loader thread), %.2f us per typed word".format(lang, buildMs, perWordUs))
            assertTrue("$lang build $buildMs ms", buildMs < MAX_BUILD_MS)
            assertTrue("$lang $perWordUs us per word", perWordUs < MAX_WORD_US)
        }
    }

    private companion object {
        const val QUERIES = 20000
        /** Desktop JVM guards with a wide margin for slow CI machines. */
        const val MAX_BUILD_MS = 1000.0
        const val MAX_WORD_US = 50.0
    }

    @Test
    fun `particles go on a base the dictionary writes with two particles`() {
        val lexicon = Lexicon.build(mapOf(
            "кто" to 5000L, "то" to 5000L, "кто-нибудь" to 100L, "кто-либо" to 50L, "ктото" to 1L,
            "чьего" to 50L, "чьего-нибудь" to 5L, "чьего-либо" to 3L,
            "за" to 5000L, "зато" to 300L, "за-то" to 1L,
            "так" to 3000L, "же" to 2000L, "также" to 800L, "так-же" to 2L,
            "кое-что" to 40L, "что-либо" to 30L, "что" to 6000L, "лето" to 400L,
            "это" to 9000L, "это-то" to 20L, "вот" to 4000L, "вот-вот" to 30L,
            "веб-сайт" to 239L, "вебсайт" to 155L,
        ))
        val hyphens = Hyphens(lexicon, LanguageRules.builtIn("ru").hyphenParticles)
        assertEquals("кто-то", hyphens.ofJoined("ктото")) // a rare typo of a known base
        assertEquals("чьего-то", hyphens.ofJoined("чьегото"))
        assertEquals("кое-кто", hyphens.ofJoined("коекто"))
        assertEquals("кое-что", hyphens.ofJoined("коечто"))
        assertEquals("что-нибудь", hyphens.ofJoined("чтонибудь"))
        // A common word is never split into a base and a particle, and the dictionary's typos lose.
        assertNull(hyphens.ofJoined("зато"))
        assertNull(hyphens.ofJoined("также"))
        assertNull(hyphens.ofJoined("лето"))
        assertNull(hyphens.ofJoined("абвгто"))
        assertNull(hyphens.ofParts(listOf("так", "же")))
        assertTrue(hyphens.isDominated("так-же"))
        assertFalse(hyphens.isDominated("кто-нибудь"))
        // Two fine spellings of about the same frequency: neither replaces the other, both are offered.
        assertFalse(hyphens.isDominated("веб-сайт"))
        assertNull(hyphens.ofJoined("вебсайт"))
        // The emphatic "-то" goes on any word: "это" takes one particle only and is no base.
        assertNull(hyphens.ofJoined("этолибо"))
        assertTrue(hyphens.isSpaceMisspelling(listOf("кто", "нибудь"), "кто-нибудь"))
        assertTrue(hyphens.isSpaceMisspelling(listOf("кое", "что"), "кое-что"))
        assertFalse(hyphens.isSpaceMisspelling(listOf("это", "то"), "это-то"))
        assertFalse(hyphens.isSpaceMisspelling(listOf("вот", "вот"), "вот-вот"))
        // Other languages have no particles: only the dictionary's own words.
        assertNull(Hyphens(lexicon, HyphenParticles.NONE).ofJoined("чьегото"))
        assertEquals("чьего-либо", Hyphens(lexicon, HyphenParticles.NONE).ofJoined("чьеголибо"))
    }
}
