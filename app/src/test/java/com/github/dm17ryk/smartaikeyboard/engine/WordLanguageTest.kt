package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The language of a word of a message in several languages (#978): its letters, then the word lists, then the words before it. */
class WordLanguageTest {

    private fun places(lang: String, layout: String = lang) = LetterPlaces.of(lang, TestData.letterRows(layout))

    private fun page(lang: String) = WordLanguage.Page(lang, places(lang), lexicon = TestData.lexicon(lang))

    private fun from(here: String, vararg others: String) = WordLanguage(page(here), others.map(::page), TestData.corrector(here)::logProbOf)

    private fun list(vararg words: String) = Lexicon.build(words.associateWith { 10L })

    /** English with a language of the same letters. */
    private val latin = list("hello", "no", "hotel").let { en ->
        WordLanguage(
            WordLanguage.Page("en", places("en"), lexicon = en),
            listOf(WordLanguage.Page("es", places("es", "en"), lexicon = list("hola", "no", "hotel"))),
        ) { en.logProb(it) }
    }

    @Test
    fun `the letters tell the language when the pages differ`() {
        val languages = from("en", "ru", "he")
        assertEquals("ru", languages.of("Привет"))
        assertEquals("he", languages.of("שלום"))
        assertEquals("en", languages.of("meeting"))
        assertEquals("a word nobody knows too", "ru", languages.of("ъъщ", before = "en"))
        assertNull(languages.of("15"))
        assertNull(languages.of(""))
        // A letter of another page in a word: most of the letters tell.
        assertEquals("ru", languages.of("пpивет"))
    }

    @Test
    fun `with the same letters the word lists tell, then the word before`() {
        assertEquals("es", latin.of("hola"))
        assertEquals("en", latin.of("Hello", before = "es"))
        assertEquals("known to both", "es", latin.of("no", before = "es"))
        assertEquals("known to both, the page's own first", "en", latin.of("no"))
        assertEquals("known to none", "es", latin.of("xyzzy", before = "es"))
        assertEquals("known to none", "en", latin.of("xyzzy"))
    }

    @Test
    fun `the words the user taught or deleted in a language are of that language`() {
        val en = list("hello")
        val es = WordLanguage.Page("es", places("es", "en"), holds = { it == "zorbix" || it == "gone" }, taught = { it == "zorbix" || it == "hello" })
        val ru = WordLanguage.Page("ru", places("ru"), holds = { true }, taught = { true })
        val languages = WordLanguage(WordLanguage.Page("en", places("en"), lexicon = en), listOf(ru, es)) { en.logProb(it) }
        assertEquals("es", languages.of("Zorbix", before = "en"))
        assertEquals("deleted there", "es", languages.of("gone", before = "en"))
        assertEquals("es", languages.taughtIn("Zorbix"))
        assertNull("deleted is not taught", languages.taughtIn("gone"))
        assertNull("a word of this page too", languages.taughtIn("hello"))
        assertNull("other letters", WordLanguage(WordLanguage.Page("en", places("en")), listOf(ru)) { null }.taughtIn("zorbix"))
    }

    @Test
    fun `each word is read after the one before it`() {
        assertEquals("the nearest word first", listOf("es", "es", "es", "en"), latin.ofAll(listOf("xyzzy", "no", "hola", "hello")))
    }

    @Test
    fun `a list that is not at hand leaves the letters`() {
        val languages = WordLanguage(page("en"), listOf(WordLanguage.Page("ru", places("ru"))), TestData.corrector("en")::logProbOf)
        assertEquals("ru", languages.of("мне"))
        assertNull(languages.meantIn("yf", emptyList(), listOf("en", "ru")))
    }

    @Test
    fun `a common word typed on the page left on the screen is of its own language`() {
        val en = from("en", "ru", "he")
        for (word in listOf("на", "в", "привет", "сегодня")) {
            val typed = places("ru").retype(word, places("en"))!!
            assertEquals("$word: $typed", "ru", en.meantIn(typed, emptyList(), listOf("en", "ru")))
        }
        val ru = from("ru", "en")
        assertEquals("en", ru.meantIn(places("en").retype("hello", places("ru"))!!, emptyList(), listOf("en")))
    }

    @Test
    fun `without a word of that language before, or for a word of the page, it is not`() {
        val en = from("en", "ru", "he")
        assertNull("no Russian in the message", en.meantIn("yf", emptyList(), listOf("en", "en")))
        assertNull("the message is mostly English", en.meantIn("yf", emptyList(), listOf("en", "ru", "en")))
        assertNull("no word before", en.meantIn("yf", emptyList(), emptyList()))
        for (word in listOf("the", "a", "I", "no", "it", "on", "link", "teh", "meetign", "15", "")) {
            assertNotEquals(word, "ru", en.meantIn(word, emptyList(), listOf("en", "ru")))
        }
        assertNull("the same letters are not guessed at", latin.meantIn("hola", emptyList(), listOf("es")))
    }
}
