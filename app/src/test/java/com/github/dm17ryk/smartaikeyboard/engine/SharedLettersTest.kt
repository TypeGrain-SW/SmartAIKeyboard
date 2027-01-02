package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answers of several languages with the same letters become one (#980). Both word lists here are small made-up ones. */
class SharedLettersTest {

    private val rows = TestData.letterRows("en")

    private fun corrector(vararg words: Pair<String, Long>): Corrector =
        Languages.buildCorrector(TestData.source("en").rules, Lexicon.build(FILLER + words), rows, true)

    private val english = corrector(
        "the" to 90_000, "house" to 9_000, "very" to 9_000, "nice" to 8_000, "banana" to 3_000, "no" to 9_000, "hand" to 5_000, "cancion" to 1,
        "form" to 5_000, "from" to 50_000, "where" to 9_000, "solo" to 900,
    )
    private val spanish = corrector(
        "casa" to 9_000, "muy" to 9_000, "bonita" to 8_000, "mañana" to 9_000, "también" to 9_000, "no" to 9_000, "canción" to 50_000, "teh" to 1,
        "cuchara" to 900, "sólo" to 9_000, "mesa" to 5_000,
    )
    private val both = SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("es", spanish)))

    private fun after(shared: SharedLetters, vararg words: String, chosen: Boolean = false): SharedLetters.Reading {
        val nearest = words.reversed()
        return shared.reading(nearest.firstOrNull() ?: BigramModel.START, nearest.firstOrNull(), nearest, nearest, chosen)
    }

    private fun fix(typed: String, vararg before: String) = after(both, *before).correct(typed).result.autoCorrection

    @Test
    fun `a right word of either language is left alone`() {
        assertNull(fix("cuchara"))
        val kept = after(both, "the", "house").correct("cuchara")
        assertEquals(Corrector.Kept.OTHER_LANGUAGE to "es", kept.result.kept to kept.part.lang)
        assertTrue("a known word, so no offer from another page (#982)", kept.result.typedIsKnown)
        assertNull(fix("house", "casa", "muy"))
        assertNull("known in both", fix("no", "casa"))
    }

    /** "прийду" is "приду" misspelled in Russian and a right word in Ukrainian (#1236): the table of the one leaves the other alone. */
    @Test
    fun `a listed misspelling that is a word of another language in use stays as typed`() {
        val russian = TestData.corrector("ru")
        val ukrainian = Languages.buildCorrector(
            TestData.source("ru").rules, Lexicon.build(FILLER + listOf("сьогодні" to 9_000, "увечері" to 3_000, "прийду" to 2_000, "додому" to 5_000)),
            TestData.letterRows("ru"), true,
        )
        fun parts(vararg languages: Pair<String, Corrector>) = SharedLetters(languages.map { (lang, corrector) -> SharedLetters.Part(lang, corrector) })
        for (before in listOf(arrayOf("сьогодні"), arrayOf("сьогодні", "увечері"), emptyArray())) {
            assertNull("after ${before.toList()}", after(parts("ru" to russian, "uk" to ukrainian), *before).correct("прийду").result.autoCorrection)
            assertEquals("Russian alone", "приду", after(parts("ru" to russian), *before).correct("прийду").result.autoCorrection)
        }
    }

    @Test
    fun `a slip is put right in the language it was meant in`() {
        assertEquals("house", fix("houze"))
        assertEquals("cuchara", fix("cuchsra"))
        assertEquals("cuchara", fix("cuchsra", "casa", "muy"))
        assertEquals("house", fix("houze", "casa", "muy"))
    }

    @Test
    fun `a word without its accent becomes no word of the other language`() {
        assertEquals("the page alone", "banana", english.correct("manana", "very", cue = "very").autoCorrection)
        for (before in listOf("casa", "very")) {
            val answer = after(both, before).correct("manana").result
            assertTrue("$before: $answer", answer.autoCorrection in listOf(null, "mañana") && answer.suggestions.any { it.text == "mañana" })
        }
        assertNull("an English word is not given a Spanish accent", fix("solo", "the", "very"))
    }

    @Test
    fun `a stray of a long list does not hold a correction up`() {
        assertEquals("the", fix("teh", "very"))
        assertEquals("canción", fix("cancion", "muy", "casa"))
    }

    @Test
    fun `the last words choose the language that leads`() {
        assertEquals("en", after(both).lead.lang)
        assertEquals("en", after(both, "casa", "muy", "the", "house").lead.lang)
        assertEquals("es", after(both, "the", "house", "casa", "muy").lead.lang)
        assertEquals("a word of both says nothing", "es", after(both, "casa", "no").lead.lang)
        assertEquals("a word of neither says nothing", "es", after(both, "casa", "zzxq").lead.lang)
        assertEquals("the page was switched for this word", "en", after(both, "casa", "muy", chosen = true).lead.lang)
        assertTrue(after(both, "the").isElsewhere("casa"))
        assertFalse(after(both, "the").isElsewhere("no"))
    }

    @Test
    fun `a word the leading language knows is that language's answer alone`() {
        val alone = english.correct("house", "very", cue = "very")
        assertSame(alone, after(both, "very").correct("house").result)
    }

    @Test
    fun `the letters of another page are only offered`() {
        val apart = SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("xx", corrector("cuchжra" to 900), ownPage = true) { it != 'ж' }))
        val answer = after(apart).correct("cuchzra").result
        assertNull(answer.autoCorrection)
        assertTrue("$answer", answer.suggestions.any { it.text == "cuchжra" })
        val fits = SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("es", spanish, ownPage = true) { it in 'a'..'z' }))
        assertTrue("an accent is no other letter", after(fits).correct("manana").result.autoCorrection in listOf(null, "mañana"))
        assertEquals("cuchara", after(fits).correct("cuchsra").result.autoCorrection)
    }

    @Test
    fun `a stray of one language does not hide a right word of a third`() {
        val stray = corrector("houze" to 1)
        val right = corrector("houze" to 9_000)
        // The third has a page of its own, so the stray of the second would count as nearer were both as rare.
        fun three(third: Corrector) = after(SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("aa", stray), SharedLetters.Part("bb", third, ownPage = true)),
            SharedLetters.Rules(ownPage = 30.0))).correct("houze")
        assertEquals("only strays", "house", three(stray).result.autoCorrection)
        assertNull(three(right).result.autoCorrection)
        assertEquals("bb", three(right).part.lang)
    }

    @Test
    fun `a short form that is only offered keeps its place and does not count as the best word`() {
        val shipped = TestData.corrector("en", withAbbreviations = true)
        val alone = shipped.correct("thu", BigramModel.START)
        val at = alone.suggestions.indexOfFirst { it.offeredOnly }
        assertTrue("$alone", at >= 0)
        val answer = after(SharedLetters(listOf(SharedLetters.Part("en", shipped), SharedLetters.Part("es", spanish)))).correct("thu").result
        assertEquals(alone.suggestions[at].text, answer.suggestions[1].text)
        assertEquals(alone.suggestions.first { !it.offeredOnly }.text, answer.suggestions[0].text)
        // Spanish has a clearly better word: the short form of English does not hold it back.
        val tuvo = corrector("thuy" to 900_000)
        val other = after(SharedLetters(listOf(SharedLetters.Part("es", tuvo), SharedLetters.Part("en", shipped))), "thuy").correct("thu").result
        assertTrue("$other", !other.suggestions[0].offeredOnly)
    }

    @Test
    fun `a word the user taught well counts, however high its score`() {
        val taught = corrector("cuchara" to 900_000).also { c ->
            c.personal = PersonalModel("es").apply { repeat(60) { learnWord(null, "cuchara"); learnFix("cuchsra", "cuchara") } }
        }
        val alone = taught.correct("cuchsra", BigramModel.START)
        assertTrue("$alone", alone.suggestions.first { it.text == "cuchara" }.score >= 0.0)
        val answer = after(SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("es", taught)))).correct("cuchsra")
        assertEquals("cuchara" to "es", answer.result.autoCorrection to answer.part.lang)
        assertEquals("cuchara", answer.result.suggestions[0].text)
    }

    @Test
    fun `the answering language keeps its own words apart from those of the strip`() {
        val near = corrector("houzes" to 9_000, "houzer" to 8_000)
        val answer = after(SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("xx", near)))).correct("houze")
        assertEquals("en", answer.part.lang)
        assertTrue("${answer.result.suggestions}", answer.result.suggestions.any { it.text.startsWith("houze") })
        assertEquals(english.correct("houze", BigramModel.START).suggestions, answer.own.suggestions)
        assertEquals(answer.result.autoCorrection to answer.result.kept, answer.own.autoCorrection to answer.own.kept)
    }

    @Test
    fun `a known word is not changed into one the page cannot write either`() {
        val shipped = TestData.corrector("en")
        assertEquals("how", shipped.correct("hoe", "see", cue = "see").autoCorrection)
        fun onPageOf(fits: (Char) -> Boolean) = after(SharedLetters(listOf(SharedLetters.Part("es", spanish), SharedLetters.Part("en", shipped, ownPage = true, fits))), "see").correct("hoe")
        assertEquals("how", onPageOf { true }.result.autoCorrection)
        val kept = onPageOf { it != 'w' }.result
        assertNull(kept.autoCorrection)
        assertTrue("${kept.suggestions}", kept.suggestions.any { it.text == "how" })
    }

    @Test
    fun `each language is read after the last word of its own`() {
        val parts = listOf(SharedLetters.Part("en", english), SharedLetters.Part("es", spanish))
        val reading = after(SharedLetters(parts), "casa", "the")
        assertEquals(listOf(null, "casa"), parts.map(reading::saidIn))
    }

    @Test
    fun `what the leading language would put in is offered first when the word stays`() {
        // French "dont" is a right word, so it stays in an English text too; "don't" is one tap away.
        val shipped = TestData.corrector("en")
        val french = corrector("dont" to 90_000, "sont" to 90_000, "font" to 50_000)
        assertEquals("don't", shipped.correct("dont", "i", cue = "i").autoCorrection)
        val answer = after(SharedLetters(listOf(SharedLetters.Part("en", shipped), SharedLetters.Part("fr", french))), "i").correct("dont")
        assertNull(answer.result.autoCorrection)
        assertEquals("fr", answer.part.lang)
        assertEquals("${answer.result.suggestions}", "don't", answer.result.suggestions[0].text)
    }

    @Test
    fun `a word right in another language is not changed later on either`() {
        val also = corrector("casa" to 9_000, "form" to 9_000, "al" to 9_000, "go" to 9_000)
        fun reading(second: Corrector) = after(SharedLetters(listOf(SharedLetters.Part("en", english), SharedLetters.Part("es", second))), "the", "very")
        assertEquals("en", reading(also).lead.lang)
        assertTrue(reading(spanish).mayPutIn("from", listOf("form")))
        assertFalse("form is right there", reading(also).mayPutIn("from", listOf("form")))
        assertFalse("so are both halves", reading(also).mayPutIn("algo", listOf("al", "go")))
        assertTrue("only one half is", reading(also).mayPutIn("house", listOf("al", "use")))
    }

    @Test
    fun `a word of a language that takes no part is no context for these`() {
        val parts = listOf(SharedLetters.Part("en", english), SharedLetters.Part("es", spanish))
        fun said(langs: List<String?>) = SharedLetters(parts).reading("ссылка", "ссылка", listOf("ссылка", "casa"), listOf("ссылка", "casa"), langs = langs).let { r -> parts.map(r::saidIn) }
        assertEquals(listOf(null, "casa"), said(listOf("ru", "es")))
        assertEquals("a name no list has may be of any", listOf(null, null), said(listOf("en", "es")))
        assertEquals(listOf(null, null), said(emptyList()))
    }

    private companion object {
        /** So that a count of one is rare. */
        val FILLER = (0 until 6_000).associate { n -> "qx" + n.toString().map { 'a' + (it - '0') }.joinToString("") + "zq" to 100L }
    }
}
