package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A frequent word that drops or adds a letter does not beat a word of the typed length that needs
 * only slips to neighbouring keys, unless it leads it clearly (#444).
 */
class NeighbourSlipTest {

    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 8))
    private val en = TestData.corrector("en", Corrector.Config(maxResults = 8))
    private val he = TestData.corrector("he", Corrector.Config(maxResults = 8))

    /** A touch on the left half of a key, towards its left neighbour. */
    private val towardsLeft = Touch(-0.6f, 0f)

    private fun score(r: Corrector.Result, word: String) = r.suggestions.first { it.text == word }.score

    @Test
    fun `a word with two neighbour slips beats a more frequent word with a letter dropped`() {
        // "Сесьоам" at the start of a sentence: ь hit towards т and о towards р, as on the phone.
        // "Сестра" (м dropped) scored above "Сестрам" by more than autoMargin and replaced it.
        for (typed in listOf("Сесьоам", "сесьоам")) {
            val touches = listOf(null, null, null, towardsLeft, towardsLeft, null, null)
            val r = ru.correct(typed, BigramModel.START, touches)
            val wanted = Corrector.matchCase(typed, "сестрам")
            val dropped = Corrector.matchCase(typed, "сестра")
            assertTrue(r.toString(), score(r, dropped) - score(r, wanted) > Corrector.Config().autoMargin)
            assertEquals(r.toString(), wanted, r.autoCorrection)
            // Without the touches the slips cost more, but the dropped letter still costs more than both.
            assertEquals(wanted, ru.correct(typed, BigramModel.START).autoCorrection)
        }
    }

    @Test
    fun `a word with one neighbour slip beats a word the user types often with an extra letter`() {
        // "Жемть" (#444): the user often starts a message with "Есть", which lifted it above
        // "Жесть" (м for с, neighbours) by about as much as on the phone (2.73).
        val corrector = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        corrector.personal = PersonalModel("ru").apply { repeat(6) { learnWord(BigramModel.START, "есть") } }
        for (typed in listOf("Жемть", "жемть")) {
            val r = corrector.correct(typed, BigramModel.START, listOf(null, null, towardsLeft, null, null))
            val wanted = Corrector.matchCase(typed, "жесть")
            val extra = Corrector.matchCase(typed, "есть")
            assertTrue(r.toString(), score(r, extra) - score(r, wanted) > 2.0)
            assertEquals(r.toString(), wanted, r.autoCorrection)
        }
    }

    @Test
    fun `the same in context and in other languages`() {
        // From the context eval (#444): before, the word with a letter dropped won.
        assertEquals("пройду", ru.correct("рройду", "я").autoCorrection) // not "пойду"
        assertEquals("менее", ru.correct("мннее", "погибло").autoCorrection) // not "мне"
        assertEquals("savages", en.correct("savagds", "as").autoCorrection) // not "savage"
        assertEquals("מכירה", he.correct("מכירב", "כבר").autoCorrection) // not "מכיר"
    }

    @Test
    fun `a Hebrew letter in its other form is no neighbour slip`() {
        // "תוך" is "תוכ" with its final form, but the word was not finished: "תוכל" stays the fix.
        assertEquals("תוכל", he.correct("תוכ", BigramModel.START).autoCorrection)
        assertEquals("שותה", he.correct("שוןתה").autoCorrection) // an extra letter, not "שונתה"
    }

    @Test
    fun `a letter dropped or added is still put right where no word of the typed length is close`() {
        // Guards: the length-changing reading is the one meant (#110 is the other way).
        assertEquals("пожалуйста", ru.correct("пожлуйста").autoCorrection)
        assertEquals("спасибо", ru.correct("спассибо").autoCorrection)
        assertEquals("норм", ru.correct("нлрм", "все").autoCorrection)
        assertEquals("the", en.correct("teh").autoCorrection)
        assertEquals("because", en.correct("becuse").autoCorrection)
        assertEquals("tomorrow", en.correct("tommorow").autoCorrection)
        assertEquals("שלום", he.correct("שלוום").autoCorrection)
    }
}
