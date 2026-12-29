package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.sim.SimKeyboard
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
     * [word] typed on the page of [here] by a finger that hits the middle of each key of the page of [there] (#982);
     * the last one 0.4 of the way to the key of [toward], beside it.
     */
    private fun byPlace(here: String, there: String, word: String, toward: Char? = null): Pair<String, List<Touch?>> {
        val aimed = SimKeyboard(TestData.letterRows(there), TestData.shiftKey(there), edgeKeysAsLetters = true)
        val shown = SimKeyboard(TestData.letterRows(here), TestData.shiftKey(here), edgeKeysAsLetters = true)
        val hits = word.mapIndexed { i, c ->
            val (middle, y) = aimed.center(c)!!
            val x = if (toward != null && i == word.lastIndex) middle + 0.4 * (aimed.center(toward)!!.first - middle) else middle
            shown.hit(x * shown.width / aimed.width, y) as SimKeyboard.Hit.Key
        }
        return hits.map { it.ch }.joinToString("") to hits.map { it.touch }
    }

    private fun touchOffer(
        here: String, typed: String, touches: List<Touch?>, corrector: Corrector = corrector(here), pages: List<WrongLetters.Page> = pages(here, LANGS),
    ) = WrongLetters.offer(typed, places(here), pages, corrector, corrector.correct(typed, null, touches), touches, touched(here))

    private fun learned(vararg words: String) = LearnedWords().apply { for (w in words) add(w, WordSource.UNKNOWN, 1L) }

    private fun page(lang: String, learned: LearnedWords? = null, lexicon: Lexicon = TestData.lexicon(lang)) =
        WrongLetters.Page(lang, places(lang), lexicon, TestData.rudeWords(lang), touched(lang), learned)

    @Test
    fun `a word typed by the phone's own places is found from the touches`() {
        for ((here, there, word) in listOf(
            Triple("en", "ru", "привет"), Triple("en", "ru", "сегодня"), Triple("ru", "en", "meeting"), Triple("en", "he", "שלום"), Triple("he", "en", "deadline"),
        )) {
            val (typed, touches) = byPlace(here, there, word)
            assertEquals("$word typed as $typed", WrongLetters.Offer(there, word), touchOffer(here, typed, touches))
        }
    }

    @Test
    fun `the touches keep the capitals, and letters without a touch or picked with the lens are not read`() {
        val (typed, touches) = byPlace("en", "ru", "сегодня")
        assertEquals("Сегодня", touchOffer("en", typed.replaceFirstChar(Char::uppercase), touches)?.text)
        assertNull(touchOffer("en", typed, touches.drop(1) + null))
        assertNull(touchOffer("en", typed, touches.dropLast(1)))
        assertNull(touchOffer("en", typed, touches.map { it?.copy(picked = true) }))
    }

    @Test
    fun `a blocked or rude word does not hide the next best one`() {
        val (typed, touches) = byPlace("en", "ru", "привет", toward = 'ь')
        val two = page("ru", lexicon = Lexicon.load("привет\t100\nпривеь\t50\n".reader().buffered()))
        assertEquals("привет", touchOffer("en", typed, touches, pages = listOf(two))?.text)
        val blocked = fresh("en").apply { blocked = BlockedWords.of(listOf("привет")) }
        assertEquals("привеь", touchOffer("en", typed, touches, blocked, listOf(two))?.text)
    }

    @Test
    fun `the learned words of the other language are offered too`() {
        val word = "квазоид"
        assertFalse(TestData.lexicon("ru").contains(word))
        val (typed, touches) = byPlace("en", "ru", word)
        assertNull(touchOffer("en", typed, touches, pages = listOf(page("ru"))))
        assertEquals(word, touchOffer("en", typed, touches, pages = listOf(page("ru", learned(word))))?.text)
        val keys = places("ru").retype(word, places("en"))!!
        assertNull(touchOffer("en", keys, emptyList(), pages = listOf(page("ru"))))
        assertEquals(word, touchOffer("en", keys, emptyList(), pages = listOf(page("ru", learned(word))))?.text)
        val blocked = fresh("en").apply { blocked = BlockedWords.of(listOf(word)) }
        assertNull(touchOffer("en", typed, touches, blocked, listOf(page("ru", learned(word)))))
    }

    @Test
    fun `a word right in another language that is on is left alone`() {
        val (typed, touches) = byPlace("en", "ru", "сегодня")
        val other = Lexicon.load("$typed\t100\nhola\t50\n".reader().buffered())
        val same = WrongLetters.Page("es", places("en"), other, touched = touched("en"))
        assertEquals("сегодня", touchOffer("en", typed, touches, pages = listOf(page("ru")))?.text)
        assertNull(touchOffer("en", typed, touches, pages = listOf(page("ru"), same)))
        val taught = WrongLetters.Page("es", places("en"), Lexicon.load("hola\t50\n".reader().buffered()), touched = touched("en"), learned = learned(typed))
        assertNull(touchOffer("en", typed, touches, pages = listOf(page("ru"), taught)))
    }

    @Test
    fun `a language with the letters on the screen is not guessed at`() {
        val touches = listOf(0f, -0.4f, 0f, 0f).map { Touch(it, 0f) } // the finger was near the "o"
        val spanish = WrongLetters.Page("es", places("en"), Lexicon.load("hola\t50\n".reader().buffered()), touched = touched("en"))
        assertNull(touchOffer("en", "hpla", touches, pages = listOf(spanish)))
        assertTrue(places("en").hasLettersOf(places("en")))
        for (a in LANGS) for (b in LANGS) if (a != b) assertFalse("$a $b", places(a).hasLettersOf(places(b)))
    }

    /**
     * The words that are meant, on their own page: every word of the list, every name and the typo lists. The
     * counts are printed; the limits hold what was measured (#908).
     */
    @Test
    fun `words, names and typos are hardly ever taken for wrong letters`() {
        for (here in LANGS) {
            val corrector = corrector(here)
            fun wrong(words: Collection<String>) = words.filter { places(here).spells(here, it) && offer(here, it, corrector = corrector) != null }
            val known = wrong(TestData.lexicon(here).words())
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

    /** Whether some other page spells a listed word with these letters: of the rest there is nothing to offer, and no corrector is asked. */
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
        private val touchedOf = LANGS.associateWith { TouchedPage(TestData.letterRows(it), TestData.shiftKey(it)) }
        fun touched(lang: String) = touchedOf.getValue(lang)
        val pageOf = LANGS.associateWith { WrongLetters.Page(it, places(it), TestData.lexicon(it), TestData.rudeWords(it), touched(it)) }
        fun pages(here: String, on: List<String>) = on.filter { it != here }.map(pageOf::getValue)

        fun fresh(lang: String) = TestData.corrector(lang, withAbbreviations = true, withNames = true)
        private val correctors = HashMap<String, Corrector>()
        fun corrector(lang: String) = correctors.getOrPut(lang) { fresh(lang) }
    }
}
