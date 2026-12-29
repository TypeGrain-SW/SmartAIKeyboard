package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** A word typed on the wrong letters (#908): what is offered, and how often a word that was meant is taken for one. */
class WrongLettersTest {

    private fun offer(here: String, typed: String, on: List<String> = LANGS, corrector: Corrector = corrector(here)): WrongLetters.Offer? =
        WrongLetters.offer(typed, places(here), pages(here, on), corrector, corrector.correct(typed, null))

    private fun text(here: String, typed: String) = offer(here, typed)?.let { "${it.lang} ${it.text}" }

    @Test
    fun `a word on the letters of another page is found in every direction`() {
        assertEquals("ru привет", text("en", "ghbdtn"))
        assertEquals("en hello", text("ru", "руддщ"))
        assertEquals("he שלום", text("en", "akuo"))
        assertEquals("en hello", text("he", "יקךךם"))
        assertEquals("he שלום", text("ru", "флгщ"))
        assertEquals("ru привет", text("he", "עינגאמ"))
    }

    @Test
    fun `the capitals typed stay`() {
        assertEquals("ru Привет", text("en", "Ghbdtn"))
        assertEquals("ru ПРИВЕТ", text("en", "GHBDTN"))
        assertEquals("en Hello", text("ru", "Руддщ"))
    }

    @Test
    fun `an apostrophe of English is typed with the Russian letter on its key`() {
        assertEquals("en don't", text("ru", "вщтэе"))
    }

    @Test
    fun `another layout of the page is read from its keys`() {
        val azerty = LetterPlaces.of("en", TestData.letterRows(File(TestData.moduleDir, "src/main/assets/layouts/azerty.xml")))
        assertEquals("ый", azerty.retype("sa", places("ru")))
        assertEquals("фц", places("en").retype("aw", places("ru")))
    }

    @Test
    fun `nothing is offered for words, names, code and languages that are off`() {
        for (word in listOf("hello", "world", "London", "the", "NATO")) assertNull(word, offer("en", word))
        for (word in listOf("привет", "Москва", "США")) assertNull(word, offer("ru", word))
        for (code in listOf("ghBdtn", "ghbdtN", "gh1dtn", "g", "gh")) assertNull(code, offer("en", code))
        assertNull(offer("en", "ghbdtn", on = listOf("en", "he")))
        assertNull(offer("en", "ghbdtn", on = listOf("en")))
    }

    @Test
    fun `a learned word is not offered as another, nor a word never to suggest`() {
        val learned = fresh("en").apply { addUserWord("ghbdtn", WordSource.UNKNOWN) }
        assertNull(offer("en", "ghbdtn", corrector = learned))
        val blocked = fresh("en").apply { blocked = BlockedWords.of(listOf("привет")) }
        assertNull(offer("en", "ghbdtn", corrector = blocked))
    }

    @Test
    fun `a rude word is offered only to those who asked for them`() {
        val rude = TestData.rudeWords("en")
        val typed = TestData.lexicon("en").words().take(20_000).filter { it.length >= 5 && it in rude }
            .firstNotNullOf { word -> places("en").retype(word, places("ru"))?.takeIf { t -> offer("ru", t, corrector = fresh("ru").apply { offerRude = true }) != null } }
        assertNull(offer("ru", typed))
    }

    /**
     * The words that are meant, on their own page: every word of the list, every name and the typo lists. The
     * counts are printed; the limits hold what was measured (#908).
     */
    @Test
    fun `words, names and typos are hardly ever taken for wrong letters`() {
        for (here in LANGS) {
            val corrector = corrector(here)
            fun wrong(words: Collection<String>) = words.filter { offer(here, it, corrector = corrector) != null }
            val known = wrong(TestData.lexicon(here).words().filter { places(here).spells(here, it) })
            assertEquals("$here: known words offered as others", emptyList<String>(), known)
            val names = names(here)
            val wrongNames = wrong(names)
            // Another seed than the one the limits were chosen on.
            val typos = CorrectorFootprintTest.evalCases(here, TYPOS, seed = 4711).map { it.typed } + TestData.misspellings(here).words
            val wrongTypos = wrong(typos)
            println("WRONG-LETTERS $here: words ${TestData.lexicon(here).size} -> 0, names ${names.size} -> ${wrongNames.size} $wrongNames, " +
                "typos ${typos.size} -> ${wrongTypos.size} ${wrongTypos.take(20)}")
            assertTrue("$here names: $wrongNames", wrongNames.size <= MOST_NAMES)
            assertTrue("$here: ${wrongTypos.size} of ${typos.size} typos offered as another language", wrongTypos.size <= typos.size * MOST_TYPOS)
        }
    }

    /** The use of it: words of the other languages' sentences typed by place on this page, three letters and more. */
    @Test
    fun `most words typed on the wrong letters are offered`() {
        for (here in LANGS) for (there in LANGS - here) {
            val words = File(TestData.resourceDir, "eval/sentences_$there.txt").readLines()
                .flatMap { line -> NAME.findAll(line.lowercase()).map { it.value } }.filter { it.length >= 3 && TestData.lexicon(there).contains(it) }
                .shuffled(Random(4711)).take(MEANT)
            val typed = words.mapNotNull { word -> places(there).retype(word, places(here))?.takeIf { it.all(Char::isLetter) }?.let { it to word } }
            val offered = typed.count { (letters, word) -> offer(here, letters)?.text == word }
            println("WRONG-LETTERS $there typed on $here: ${words.size} words, ${typed.size} have all their letters there, $offered offered")
            assertTrue("$there on $here: $offered of ${typed.size}", offered >= typed.size * LEAST_MEANT)
        }
    }

    /** Whether some other page spells a listed word with these letters: the others need no corrector to know. */
    private fun LetterPlaces.spells(here: String, word: String) =
        pages(here, LANGS).any { p -> retype(word.lowercase(), p.places)?.let(p.lexicon::contains) == true }

    private fun names(lang: String): List<String> {
        val file = File(TestData.moduleDir, "src/main/assets/names/$lang.txt")
        if (!file.isFile) return emptyList()
        return file.readLines().filterNot { it.startsWith("#") }.flatMap { line -> NAME.findAll(line).map { it.value } }.distinct()
    }

    private companion object {
        val LANGS = listOf("en", "ru", "he")
        val NAME = Regex("[\\p{L}\\p{M}]{2,}")
        const val TYPOS = 4000
        const val MOST_TYPOS = 0.005
        const val MOST_NAMES = 5
        const val MEANT = 1000
        const val LEAST_MEANT = 0.7

        val placesOf = LANGS.associateWith { LetterPlaces.of(it, TestData.letterRows(it)) }
        fun places(lang: String) = placesOf.getValue(lang)
        val pageOf = LANGS.associateWith { WrongLetters.Page(it, places(it), TestData.lexicon(it), TestData.rudeWords(it)) }
        fun pages(here: String, on: List<String>) = on.filter { it != here }.map(pageOf::getValue)

        fun fresh(lang: String) = TestData.corrector(lang, withAbbreviations = true, withNames = true)
        private val correctors = HashMap<String, Corrector>()
        fun corrector(lang: String) = correctors.getOrPut(lang) { fresh(lang) }
    }
}
