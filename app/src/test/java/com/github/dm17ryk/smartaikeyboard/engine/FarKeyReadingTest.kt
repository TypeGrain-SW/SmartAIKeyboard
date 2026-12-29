package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A letter exchanged for one far from it, against the other readings of the same keys: a rare word one
 * neighbour key away (#924), and the typed letters with the last one lost (#895).
 */
class FarKeyReadingTest {

    private val ru = RegressionSet.corrector("ru")

    /** Every key hit in its middle: the touches point to no neighbour. */
    private fun centred(word: String): List<Touch?> = word.map { Touch(0f, 0f) }

    /** The first key hit towards its left neighbour, but nearer its own middle; the others in theirs. */
    private fun leaning(word: String): List<Touch?> = listOf(Touch(-0.3f, 0f)) + centred(word.drop(1))

    @Test
    fun `a rare word one neighbour key away does not go in over far more common ones (#924)`() {
        // "мома" for "дома" after "из": "сома" (86 in the dictionary, с next to м) went in. "дома" (68664)
        // and "мама" (82770) are a close call there, so the word stays and both are offered.
        val r = ru.correct("мома", "из", leaning("мома"))
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(r.toString(), listOf("дома", "мама"), r.suggestions.take(2).map { it.text })
        // No close call: the common word goes in.
        assertEquals("школу", ru.correct("шкслу", "в", centred("шкслу")).autoCorrection) // not "шкалу"
        assertEquals("тоже", ru.correct("тоие", "я", centred("тоие")).autoCorrection) // not "томе"
    }

    @Test
    fun `nor over a common word written by its sound (#924)`() {
        // Alone "мома" is "мама" with о for а.
        for (context in listOf(null, BigramModel.START, "и")) for (touches in listOf(null, centred("мома"), leaning("мома"))) {
            val r = ru.correct("мома", context, touches)
            assertNotEquals("after $context: $r", "сома", r.autoCorrection)
        }
        for (context in listOf(null, BigramModel.START)) {
            val r = ru.correct("мома", context, leaning("мома"))
            assertEquals("after $context: $r", "мама", r.autoCorrection)
        }
        assertEquals("большого", ru.correct("бальшого", "фигурка", centred("бальшого")).autoCorrection) // not "бального"
    }

    @Test
    fun `a touch next to the neighbour key still reads as that key (#924)`() {
        val r = ru.correct("мамолёт", "на", listOf(Touch(-0.55f, 0f)) + centred("амолёт"))
        assertEquals(r.toString(), "самолёт", r.autoCorrection)
    }

    @Test
    fun `a lost last letter is not read as a far wrong one (#895)`() {
        for (context in listOf(null, BigramModel.START, "на", "и")) for (touches in listOf(null, centred("большу"))) {
            val r = ru.correct("большу", context, touches)
            assertEquals("after $context: $r", "большую", r.autoCorrection)
        }
    }

    @Test
    fun `the longer word needs the score any word needs to replace the typed one (#895)`() {
        fun word(text: String, score: Double, cost: Double, kind: Corrector.Kind = Corrector.Kind.CORRECTION) = Corrector.Suggestion(text, score, cost, kind)
        val far = word("больше", -10.0, 2.5)
        val longer = word("большую", -12.0, 0.0, Corrector.Kind.COMPLETION)
        fun pick(typedScore: Double) = ru.pickForTest("большу", listOf(far, longer), 4.6, typedScore, truncated = true)
        assertEquals("большую" to null, pick(typedScore = -20.0))
        // Below it the word stays as typed: the far letter was not meant there either.
        assertEquals(null to "typed", pick(typedScore = -11.5))
    }
    @Test
    fun `a far wrong letter is still put right where no longer word is near (#895)`() {
        assertEquals("сегодня", ru.correct("сеьодня", null, centred("сеьодня")).autoCorrection)
        assertEquals("больше", ru.correct("больши", "и").autoCorrection) // a slip of spelling, not "большим"
    }

    @Test
    fun `a particle with a letter lost or doubled gives the hyphenated word (#895)`() {
        val cases = listOf("чтотто" to "что-то", "ктотто" to "кто-то", "гдетто" to "где-то", "кактто" to "как-то",
            "гдет" to "где-то", "какт" to "как-то", "когдат" to "когда-то", "Кудат" to "Куда-то")
        for ((typed, meant) in cases) for (context in listOf(BigramModel.START, "и")) {
            if (typed[0].isUpperCase() && context != BigramModel.START) continue // a name there
            val r = ru.correct(typed, context)
            assertEquals("$typed after $context: $r", meant, r.autoCorrection)
            assertEquals("$typed after $context: $r", meant, r.suggestions.first().text)
        }
    }

    @Test
    fun `where the letter left over may be a brushed key the hyphenated word is only offered (#895)`() {
        for ((typed, meant) in listOf("чтот" to "что-то", "ктот" to "кто-то")) for (context in listOf(BigramModel.START, "и")) {
            val r = ru.correct(typed, context)
            assertNotEquals("$typed after $context: $r", meant, r.autoCorrection)
            assertTrue("$typed after $context: $r", r.suggestions.take(3).any { it.text == meant })
        }
        val hyphens = Hyphens(TestData.lexicon("ru"), HyphenParticles(listOf("то", "либо", "нибудь"), listOf("кое")))
        assertEquals("как-то", hyphens.ofJoinedCut("какт"))
        assertNull(hyphens.ofJoinedCut("кот")) // a word
        assertNull(hyphens.ofJoinedCut("домт")) // no particle goes on "дом"
    }

    @Test
    fun `the word that goes in is always among the logged candidates, with its score (#924)`() {
        for (typed in listOf("чеоно", "мома", "большу", "чтотто", "привкт", "улицц", "машиан", "спосибо", "сдесь")) {
            for (size in listOf(1, 2, 8)) {
                val r = TestData.corrector("ru", Corrector.Config(maxResults = size)).correct(typed, "из", centred(typed))
                val word = r.autoCorrection ?: continue
                val logged = r.candidates()
                assertTrue("$typed: $r", logged.any { it.text.equals(word, ignoreCase = true) })
                assertEquals("the strip's own list comes first", r.suggestions, logged.take(r.suggestions.size))
            }
        }
        val put = Corrector.Suggestion("сома", -20.0, 0.9, Corrector.Kind.CORRECTION)
        val first = Corrector.Suggestion("дома", -10.0, 2.5, Corrector.Kind.CORRECTION)
        val result = Corrector.Result("мома", listOf(first), "сома", false, -15.0, unlisted = put)
        assertEquals(listOf(first, put), result.candidates())
        assertEquals(listOf(first), result.copy(autoCorrection = null).candidates())
    }
}
