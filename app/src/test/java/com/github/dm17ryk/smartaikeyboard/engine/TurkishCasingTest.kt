package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A small Turkish pack made here: its words with i and ı are found, and get their own capitals back (#1100). */
class TurkishCasingTest {

    private val phone = Locale.getDefault()

    @After
    fun tearDown() = Locale.setDefault(phone)

    private fun onEachPhone(check: () -> Unit) {
        for (tag in listOf("tr-TR", "en-US")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            check()
        }
    }

    // ---- words

    @Test
    fun `a word typed with its capital is known, at a sentence start and all in capitals too`() = onEachPhone {
        val tr = Turkish.corrector()
        for (typed in listOf("istanbul", "İstanbul", "İSTANBUL", "ışık", "Işık", "IŞIK", "ısparta", "Isparta", "ISPARTA", "iyi", "İyi")) {
            for (before in listOf(null, BigramModel.START, "çok")) {
                val result = tr.correct(typed, before)
                assertTrue("$typed after $before", result.typedIsKnown)
                assertTrue("$typed after $before: ${result.autoCorrection}", result.autoCorrection == null || Turkish.casing.same(typed, result.autoCorrection!!))
            }
            assertTrue(typed, tr.inDictionary(typed))
        }
    }

    @Test
    fun `a correction has the capitals of Turkish`() = onEachPhone {
        val tr = Turkish.corrector()
        assertEquals("kitap", tr.correct("kitsp", null).autoCorrection)
        assertEquals("İnsan", tr.correct("İnsam", BigramModel.START).autoCorrection)
        assertEquals("only offered in capitals", "İNSAN", tr.correct("İNSAM", BigramModel.START).suggestions.first().text)
        assertEquals("Işık", tr.correct("Işıl", BigramModel.START).autoCorrection)
        assertEquals("IŞIK", tr.correct("IŞIL", BigramModel.START).suggestions.first().text)
    }

    @Test
    fun `the case of the typed word is given in the language of the word`() {
        val turkish = Turkish.casing
        assertEquals("İstanbul", Corrector.matchCase("Istanbul", "istanbul", turkish))
        assertEquals("İSTANBUL", Corrector.matchCase("ISTAMBUL", "istanbul", turkish))
        assertEquals("İki-Işık", Corrector.matchCase("İkiIşık", "iki-ışık", turkish))
        assertEquals("Internet", Corrector.matchCase("Intenet", "internet"))
    }

    // ---- the lists of the pack

    @Test
    fun `names, abbreviations, misspellings and spelling slips are found in any case`() = onEachPhone {
        val casing = Turkish.casing
        val names = Turkish.names
        for (typed in listOf("istanbul", "İstanbul", "İSTANBUL")) assertEquals(typed, "İstanbul", names.lookup(typed)?.form)
        for (typed in listOf("ısparta", "Isparta", "ISPARTA")) assertTrue(typed, names.isName(typed))
        assertEquals("İstanbul", Turkish.corrector().correct("istanbul", "çok").autoCorrection)
        assertEquals("Isparta", Turkish.corrector().correct("ısparta", "çok").autoCorrection)

        val short = Abbreviations.load("İTÜ\nIBAN\n".reader().buffered(), casing)
        for (typed in listOf("itü", "İTÜ", "İtü")) assertEquals(typed, "İTÜ", short.lookup(typed)?.form)
        assertEquals("IBAN", short.lookup("ıban")?.form)

        val wrong = Misspellings.load("yanlız\tyalnız\nIşik\tIşık\n".reader().buffered(), casing)
        assertEquals("yalnız", wrong.fixOf("YANLIZ"))
        assertEquals("ışık", wrong.fixOf("IŞİK"))
        assertEquals("Işık", wrong.written("ışık"))

        val slips = SpellingSlips.load("I\tİ\t0.5\n".reader().buffered(), casing)
        assertEquals(0.5, slips.cost(meant = 'i', typed = 'ı')!!, 0.0)
    }

    @Test
    fun `the word pairs are found after a word with a capital`() {
        val lexicon = Turkish.lexicon
        val pairs = BigramModel.load("ışık var\t9\niyi insan\t5\n".reader().buffered(), lexicon, Turkish.casing)
        for ((typed, small) in listOf("Işık" to "ışık", "IŞIK" to "ışık", "İyi" to "iyi", "İYİ" to "iyi")) {
            assertNotNull(typed, pairs.contextId(typed))
            assertEquals(typed, pairs.contextId(small), pairs.contextId(typed))
        }
    }

    @Test
    fun `a list with capitals is read by the rules of its language`() {
        val lexicon = Lexicon.load("İyi\t9\nIşık\t5\n".reader().buffered(), casing = Turkish.casing)
        assertTrue(lexicon.contains("iyi") && lexicon.contains("ışık"))
    }

    @Test
    fun `a phrase is finished with the capital of its language`() {
        val phrases = Phrases(listOf("iyi günler", "ışık var mı"), Turkish.casing)
        assertEquals("İyi günler", phrases.complete(emptyList(), "İyi"))
        assertEquals("Işık var mı", phrases.complete(emptyList(), "Işı"))
        assertEquals("var mı", phrases.complete(listOf("Işık"), "v"))
    }

    // ---- the user's own words

    @Test
    fun `a learned word is found again however it is written`() = onEachPhone {
        val tr = Turkish.corrector()
        val learned = ArrayList<String>()
        tr.onWordLearned = { word, _, _ -> learned += word }
        assertTrue(tr.addUserWord("Irmakçı"))
        assertTrue(tr.addUserWord("İpekçi"))
        assertEquals(listOf("ırmakçı", "ipekçi"), learned)
        for (typed in listOf("ırmakçı", "Irmakçı", "IRMAKÇI", "ipekçi", "İpekçi", "İPEKÇİ")) {
            assertTrue(typed, tr.isOwnWord(typed))
            assertNull(typed, tr.correct(typed, null).autoCorrection)
        }
        assertFalse("another word", tr.isOwnWord("irmakçi"))
        assertTrue(tr.removeUserWord("IRMAKÇI"))
        assertFalse(tr.isOwnWord("ırmakçı"))
    }

    // ---- the lists of the plain rules

    @Test
    fun `a word never to suggest is held back in any case`() {
        for (listed in listOf("istanbul", "İstanbul", "ISTANBUL")) {
            val tr = Turkish.corrector().apply { blocked = BlockedWords.of(listOf(listed)) }
            for (text in listOf("istanbul", "İstanbul", "İSTANBUL")) assertTrue("$listed: $text", tr.withheld(text))
        }
        val tr = Turkish.corrector().apply { blocked = BlockedWords.of(listOf("ışık")) }
        for (text in listOf("ışık", "Işık", "IŞIK")) assertTrue(text, tr.withheld(text))
    }

    @Test
    fun `a word put on the Never suggest list with a capital I is held back`() {
        val tr = Turkish.corrector().apply { blocked = BlockedWords.of(listOf("Işık")) }
        for (text in listOf("ışık", "Işık", "IŞIK", "var ışık")) assertTrue(text, tr.withheld(text))
        assertFalse("nor learned", tr.apply { blocked = BlockedWords.of(listOf("Irmakçı")) }.addUserWord("ırmakçı"))
        val model = PersonalModel("tr").apply { blocked = BlockedWords.of(listOf("Irmak")) }
        model.learnWord(null, "ırmak")
        assertEquals(0.0, model.wordCount("ırmak"), 0.0)
        val other = Turkish.corrector().apply { blocked = BlockedWords.of(listOf("kitip")) }
        assertFalse("only a first letter was read otherwise", other.withheld("kıtıp"))
    }

    @Test
    fun `a rude word is no reason to hold back the word with the other i`() {
        val tr = Turkish.corrector().apply { rude = RudeWords.load("kitip\nkıtıp\n".reader()) }
        for (text in listOf("kitip", "Kitip", "KİTİP", "KITIP")) assertTrue(text, tr.withheld(text))
        val other = Turkish.corrector().apply { rude = RudeWords.load("kitip\n".reader()) }
        for (text in listOf("kıtıp", "KITIP")) assertFalse(text, other.withheld(text))
    }

    // ---- several languages

    private val turkishPlaces = LetterPlaces.of("tr", Turkish.rows)
    private val english = Languages.buildCorrector(
        TestData.source("en").rules, Lexicon.build(mapOf("internet" to 900L, "is" to 9_000L, "this" to 9_000L, "in" to 9_000L, "house" to 700L)), TestData.letterRows("en"), true,
    )

    @Test
    fun `the language of a word is told with the capitals of each language`() {
        val tr = Turkish.lexicon
        val languages = WordLanguage(
            WordLanguage.Page("en", LetterPlaces.of("en", TestData.letterRows("en")), lexicon = Lexicon.build(mapOf("internet" to 9L, "in" to 9L))),
            listOf(WordLanguage.Page("tr", turkishPlaces, lexicon = tr, taught = { it == "ırmak" })),
        ) { english.logProbOf(it) }
        assertEquals("tr", languages.of("Isparta"))
        assertEquals("en", languages.of("In"))
        assertEquals("tr", languages.taughtIn("Irmak"))
    }

    @Test
    fun `on a shared page each language reads the word by its own rules`() {
        val both = SharedLetters(listOf(SharedLetters.Part("tr", Turkish.corrector()), SharedLetters.Part("en", english)))
        fun read(typed: String, vararg before: String) = before.reversed().let { both.reading(it.firstOrNull() ?: BigramModel.START, it.firstOrNull(), it, it) }.correct(typed)
        for (typed in listOf("Isparta", "ISPARTA", "Işık", "İyi")) read(typed).let { answer ->
            assertEquals(typed, "tr", answer.part.lang)
            assertTrue("$typed: ${answer.result}", answer.result.typedIsKnown)
        }
        read("INTERNET", "this", "house").let { answer ->
            assertEquals("en", answer.part.lang)
            assertNull(answer.result.autoCorrection)
        }
        assertEquals("Internet", read("Intermet", "this", "house").result.autoCorrection)
    }

    @Test
    fun `a word typed on the wrong page gets the capital of its own language`() {
        val russian = TestData.corrector("ru")
        val ru = LetterPlaces.of("ru", TestData.letterRows("ru"))
        val typed = checkNotNull(turkishPlaces.retype("insanlar", ru))
        val capital = typed.replaceFirstChar(Char::uppercaseChar)
        val offer = WrongLetters.offer(capital, ru, listOf(WrongLetters.Page("tr", turkishPlaces, Turkish.lexicon)), russian, russian.correct(capital, null))
        assertEquals(WrongLetters.Offer("tr", "İnsanlar"), offer)
    }
}

/** A few Turkish words as a language of the keyboard, on the real Turkish layout. */
internal object Turkish {
    val casing = Casing.of("tr")

    val rows: List<List<String>> =
        TestData.letterRows(File(TestData.moduleDir.absoluteFile.normalize().parentFile, "tools/langpacks/layouts/qwerty-tr.xml"))

    val lexicon: Lexicon = Lexicon.build(
        listOf("bir", "ve", "çok", "iyi", "var", "insan", "ışık", "kitap", "insanlar", "istanbul", "ısparta", "günler", "ev", "gün", "su", "yol")
            .withIndex().associate { (i, w) -> w to 90_000L / (i + 1) },
    )

    val names: ProperNouns = ProperNouns.load("İstanbul\nIsparta\n".reader().buffered(), casing)

    /** A new one, with nothing learned. */
    fun corrector(): Corrector = Languages.buildCorrector(LanguageRules.DEFAULT, lexicon, rows, true, properNouns = names, casing = casing)
}
