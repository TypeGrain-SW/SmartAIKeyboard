package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules a pack switches on for a language that writes its nouns with a capital (#1033): a small German one. */
class NounRulesTest {
    private val german = LanguageRules(
        nounCapitals = true,
        compoundJoints = listOf("s", "n", "en", "es"),
        digraphs = mapOf("ae" to "ä", "oe" to "ö", "ue" to "ü", "ss" to "ß"),
        offeredLetters = "ß",
    )
    private val lexicon = Lexicon.load(WORDS.reader().buffered())
    private val names = ProperNouns.load(NAMES.reader().buffered())
    private val pairs = BigramModel.load(PAIRS.reader().buffered(), lexicon)
    private val slips = SpellingSlips.load("a\tä\t0.3\tkeys\no\tö\t0.3\tkeys\ns\tß\t0.3\tkeys\nu\tü\t0.3\tkeys\n".reader().buffered())

    private fun corrector(rules: LanguageRules, words: Lexicon = lexicon, bigrams: BigramModel = pairs, properNouns: ProperNouns = names) =
        Languages.buildCorrector(rules, words, TestData.letterRows("en"), true, bigrams = bigrams, properNouns = properNouns, spellingSlips = slips)

    private val de = corrector(german)
    private val before = corrector(LanguageRules.DEFAULT)

    @Test
    fun `a slip in a noun is put right though its capital could tell a name`() {
        for ((typed, meant) in listOf("Kuchrn" to "Kuchen", "Fragr" to "Frage", "Nachbat" to "Nachbar", "Gartrn" to "Garten", "Katzr" to "Katze")) {
            assertNull(typed, before.correct(typed, "die").autoCorrection)
            assertEquals(typed, meant, de.correct(typed, "die").autoCorrection)
        }
    }

    @Test
    fun `a noun typed without its umlaut is put right and keeps its capital`() {
        for ((typed, meant) in listOf("Stadte" to "Städte", "Madchen" to "Mädchen", "Tur" to "Tür", "stadte" to "Städte")) {
            assertEquals(typed, meant, de.correct(typed, "die").autoCorrection)
        }
    }

    @Test
    fun `a word and a name of the list stay`() {
        for (word in listOf("Stadt", "Hamburg", "Muller", "schon", "Ware")) assertNull(word, de.correct(word, "die").autoCorrection)
        assertNull(de.correct("DTU", "die").autoCorrection)
    }

    @Test
    fun `letters typed out on a foreign keyboard are put right`() {
        for ((typed, meant) in listOf("Maedchen" to "Mädchen", "Tuer" to "Tür", "fuer" to "für", "schoen" to "schön",
            "Fussgaenger" to "Fußgänger", "Uebung" to "Übung")) {
            assertEquals(typed, meant, de.correct(typed, "die").autoCorrection)
        }
        // In the list by its many uses in names and old texts, and far rarer than the word it stands for.
        assertEquals("grün", de.correct("gruen", "ist").autoCorrection)
        for (word in listOf("neue", "Mueller", "Wasser", "dass")) assertNull(word, de.correct(word, "die").autoCorrection)
    }

    @Test
    fun `the Swiss spelling stays and the other one is offered`() {
        for ((typed, other) in listOf("weiss" to "weiß", "Strasse" to "Straße")) {
            val result = de.correct(typed, "die")
            assertNull(typed, result.autoCorrection)
            assertTrue(typed, result.suggestions.any { it.text == other })
        }
        assertFalse(de.correct("dass", "die").suggestions.any { it.text == "daß" })
        assertNull(de.correct("WEISS", "die").autoCorrection)
    }

    @Test
    fun `a word the user never wants suggested is not offered and not put in`() {
        val own = corrector(german).apply { blocked = BlockedWords.of(listOf("weiß", "Mädchen")) }
        val swiss = own.correct("weiss", "die")
        assertNull(swiss.autoCorrection)
        assertFalse(swiss.suggestions.any { it.text.equals("weiß", ignoreCase = true) })
        val girl = own.correct("Maedchen", "das")
        assertNotEquals("Mädchen", girl.autoCorrection)
        assertFalse(girl.suggestions.any { it.text.equals("Mädchen", ignoreCase = true) })
    }

    @Test
    fun `the Swiss spelling stays when the next word speaks for the other one`() {
        val more = BigramModel.load((PAIRS + "ich weiß\t90000\nweiß nicht\t90000\n").reader().buffered(), lexicon)
        val own = corrector(german, bigrams = more)
        val result = own.correct("weiss", "ich")
        assertNull(result.autoCorrection)
        val again = own.recheckBack(result, "weiss", "ich", "ich", "nicht")
        assertEquals("weiß", again?.word)
        assertFalse(again!!.made)
    }

    @Test
    fun `a name the list marks as one keeps its capital`() {
        val words = Lexicon.load((WORDS + "danke 30000\n".replace(' ', '\t')).reader().buffered())
        val marked = ProperNouns.load((NAMES + "Anke ^\n").reader().buffered())
        val more = BigramModel.load(PAIRS.reader().buffered(), words)
        for (rules in listOf(LanguageRules.DEFAULT, german)) {
            assertNull(corrector(rules, words, more, marked).correct("Anke", "ich", ownCapital = true).autoCorrection)
        }
    }

    @Test
    fun `a very long word is left alone`() {
        val long = "x".repeat(3000) + "ae"
        assertNull(de.correct(long, "die").autoCorrection)
        assertFalse(de.isKnown(long))
    }

    @Test
    fun `an unknown word made of nouns stays whole`() {
        assertEquals("damen umkleide", before.correct("damenumkleide", "die").autoCorrection)
        for (word in listOf("Damenumkleide", "damenumkleide", "Gewichtseinheit", "Türnachbar", "Bananenkuchen", "Bananenkuchenfrage")) {
            assertTrue(word, de.isKnown(word))
            assertFalse(word, de.inDictionary(word))
            assertNull(word, de.correct(word, "die").autoCorrection)
            assertFalse(word, before.isKnown(word))
        }
    }

    @Test
    fun `a missing space is still found`() {
        for ((typed, meant) in listOf("undich" to "und ich", "halbenstadt" to "halben stadt")) {
            assertFalse(typed, de.isKnown(typed))
            assertEquals(typed, meant, de.correct(typed, "die").autoCorrection)
        }
        // An adjective is no first part with a joint: "golden" and "stern" are two words.
        assertFalse(de.isKnown("goldenstern"))
    }

    @Test
    fun `a slip of a word of the list is no compound`() {
        // "stadt" and "seil" are nouns too.
        assertFalse(de.isKnown("stadtseil"))
        assertEquals(before.correct("stadtseil", "die").autoCorrection, de.correct("stadtseil", "die").autoCorrection)
        // A rare part, a part that is no noun, and a short part that is a word as well.
        for (word in listOf("stadtxylem", "schonstadt", "artstadt")) assertFalse(word, de.isKnown(word))
    }

    @Test
    fun `an unknown compound of a language without capitals stays whole`() {
        for (word in listOf("fødselsdagskage", "kreditkortselskab", "Friskbagerbrød", "vandkande", "kageselskabsbrød")) {
            assertTrue(word, danish.isKnown(word))
            assertFalse(word, danish.inDictionary(word))
            assertNull(word, danish.correct(word, "en").autoCorrection)
            assertFalse(word, danishBefore.isKnown(word))
        }
        assertEquals("fødselsdag kage", danishBefore.correct("fødselsdagkage", "en").autoCorrection)
        assertNull(danish.correct("fødselsdagkage", "en").autoCorrection)
    }

    @Test
    fun `a slip of a common word is put right though it reads as a compound`() {
        // "vand" and "kat" are words, and "vandkat" is one letter from "vandkant".
        assertFalse(danish.isKnown("vandkat"))
        assertEquals("vandkant", danish.correct("vandkat", "en").autoCorrection)
    }

    @Test
    fun `a space lost between two ordinary words still goes in`() {
        // Two words known as a pair, and one of the commonest words on either side.
        for ((typed, meant) in listOf("friskkage" to "frisk kage", "ikkebrød" to "ikke brød", "kageikke" to "kage ikke")) {
            assertFalse(typed, danish.isKnown(typed))
            assertEquals(typed, meant, danish.correct(typed, "en").autoCorrection)
        }
        // A name, a rare short word and a word the list lacks are no parts.
        for (word in listOf("hansenbrød", "kageryg", "kagexyl")) assertFalse(word, danish.isKnown(word))
    }

    @Test
    fun `the check of a long word makes few objects`() {
        val rules = NounRules.of(LanguageRules(compoundJoints = List(16) { "s".repeat(it % 4 + 1) }), danishWords, ProperNouns.EMPTY, null)!!
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        for (word in listOf("kage".repeat(10), "s".repeat(40), "kages".repeat(8), "k".repeat(3000))) {
            val before = bean.getThreadAllocatedBytes(Thread.currentThread().id)
            rules.isCompound(word)
            val bytes = bean.getThreadAllocatedBytes(Thread.currentThread().id) - before
            assertTrue("${word.length} letters: $bytes bytes", bytes < 2_000_000)
        }
    }

    @Test
    fun `a language without the rules has none of them`() {
        assertNull(NounRules.of(LanguageRules.DEFAULT, lexicon, names, pairs))
        for (lang in listOf("en", "he", "ru")) assertNull(lang, NounRules.of(LanguageRules.builtIn(lang), lexicon, names, pairs))
        assertNotEquals("Mädchen", before.correct("Maedchen", "die").autoCorrection)
    }

    // Danish: a thousand commoner words stand before the parts, as in a real list.
    private val danishWords = Lexicon.load(((0 until 1000).joinToString("") { "${filler(it)}\t${900_000 - it}\n" } + "en\t990000\nikke\t980000\nvandkant\t950000\n" +
        "kage 9000|frisk 8000|brød 7900|vand 7800|kat 7700|kande 7600|bager 7500|selskab 7000|kreditkort 900|fødselsdag 6000|hansen 5000|"
            .replace(' ', '\t').replace('|', '\n') + (0 until 5000).joinToString("") { "${filler(1000 + it)}\t800\n" } + "ryg\t700\n").reader().buffered())
    private val danishPairs = BigramModel.load("frisk kage\t90\n".reader().buffered(), danishWords)
    private val danishNames = ProperNouns.load("Hansen\n".reader().buffered())
    private val danish = corrector(LanguageRules(compoundJoints = listOf("s", "e")), danishWords, danishPairs, danishNames)
    private val danishBefore = corrector(LanguageRules.DEFAULT, danishWords, danishPairs, danishNames)

    private companion object {
        /** A made-up word that is near none of the others. */
        fun filler(i: Int): String = "zq" + String(CharArray(4) { "bcdfghjlmp"[i / POWERS[it] % 10] }) + "wx"
        val POWERS = intArrayOf(1, 10, 100, 1000)
        val WORDS = """
            die 90000|und 80000|ich 70000|ist 60000|der 60000|das 50000|nicht 40000|für 40000|schon 30000|dass 30000|schön 20000|weiß 25000
            neue 20000|grün 30000|gruen 60|halben 6000|golden 4000|stadt 30000|städte 9000|mädchen 20000|tür 20000|straße 25000|strasse 200|weiss 180
            daß 300|damen 5000|umkleide 400|gewicht 4000|einheit 5000|nachbar 4000|bananen 900|kuchen 3000|frage 20000|müller 9000|mueller 110|muller 90
            fußgänger 900|übung 3000|wasser 20000|hamburg 9000|ware 2000|stern 3000|stadtteil 3000|seil 900|teil 20000|xylem 10|art 20000|haus 30000|zeit 40000
            jahr 40000|buch 20000|geld 20000|mann 30000|frau 30000|kind 20000|hund 9000|katze 8000|tisch 7000|garten 7000|brot 5000|milch 5000|gehen 20000
            kommen 20000|sehen 20000|lesen 9000|schreiben 9000|trinken 8000|essen 9000|heute 20000|morgen 20000|gestern 9000|immer 20000|wieder 20000
        """.trimIndent().split('|', '\n').joinToString("") { it.trim().replace(' ', '\t') + "\n" }
        val NAMES = ("Stadt Städte Mädchen Tür Straße Strasse Damen Umkleide Gewicht Einheit Nachbar Bananen Kuchen Frage Müller Mueller Muller " +
            "Fußgänger Übung Wasser Hamburg Ware Stern Stadtteil Seil Teil Xylem Haus Zeit Jahr Buch Geld Mann Frau Kind Hund Katze Tisch " +
            "Garten Brot Milch").replace(' ', '\n') + "\nArt ?\n"
        const val PAIRS = "und ich\t500\nhalben stadt\t90\ndie stadt\t400\ndie städte\t90\ndas mädchen\t90\n"
    }
}