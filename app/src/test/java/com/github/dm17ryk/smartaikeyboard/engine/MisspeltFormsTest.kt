package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A form the corrector makes up for a known word (missingForms) is never put in when it is a common word with one
 * spelling slip (#829): "несколька" is "несколько" written as heard, not a form the dictionary lacks, and it took
 * the place of the right word. It stays among the readings, so it still keeps a farther word out: the next reading
 * goes in where it is that common word, otherwise what was typed stays. A real form the dictionary lacks whose slip
 * twins are rare ("перемешана") is still made, and a form typed just as it is stays as typed.
 */
class MisspeltFormsTest {
    private val ru = TestData.corrector("ru", withAbbreviations = true, withNames = true)
    private val before = TestData.corrector("ru", Corrector.Config(formSpellingSlipCheck = false), withAbbreviations = true, withNames = true)

    @Test
    fun `a made-up form one spelling slip from a common word no longer goes in`() {
        // typed, the word before, the made-up form that went in, the word meant
        val rows = listOf(
            listOf("еесколька", "нужно", "несколька", "несколько"),
            listOf("английчкам", "на", "английскам", "английском"),
            listOf("настооька", "не", "настолька", "настолько"),
        )
        for ((typed, previous, madeUp, meant) in rows) {
            assertEquals("$typed before", madeUp, before.correct(typed, previous).autoCorrection)
            assertEquals(typed, meant, ru.correct(typed, previous).autoCorrection)
        }
    }

    @Test
    fun `where the next reading is another word the typed word stays and the common word leads the strip`() {
        // "молодосте" went in; the next reading, "молодость", is not the word it misspells ("молодости").
        assertEquals("молодосте", before.correct("мооодосте", "ошибки").autoCorrection)
        val result = ru.correct("мооодосте", "ошибки")
        assertNull(result.autoCorrection)
        assertEquals("молодости", result.suggestions.first().text)
    }

    @Test
    fun `the form still keeps a farther word out`() {
        // Taken out of the readings, the form let "индустрией" and "репутацией" go in (review of #875).
        // Without the check nothing goes in for the first; for the second the made-up "репутацие" does,
        // since the paradigms were filled (#703).
        for ((typed, withoutCheck) in listOf("инжустрие" to null, "рнпутпцие" to "репутацие")) {
            assertNull(typed, ru.correct(typed, "после").autoCorrection)
            assertEquals("$typed before", withoutCheck, before.correct(typed, "после").autoCorrection)
        }
        assertEquals("индустрии", ru.correct("инжустрие", "после").suggestions.first().text)
    }

    @Test
    fun `a real form the dictionary lacks is still made`() {
        // "перемешана" is one slip from "перемешано" and "перемешаны", both rare: it is still offered.
        for (typed in listOf("пкремешана", "перемешпна")) {
            assertEquals(typed, "перемешана", ru.correct(typed, "ласка").autoCorrection)
        }
    }

    @Test
    fun `a form typed as it is stays`() {
        // Real forms the dictionary lacks, one vowel from another form of the word.
        for (typed in listOf("недоплачивало", "перемешана", "небоскрёбам", "небоскребам")) {
            for (previous in listOf(null, BigramModel.START)) {
                assertEquals("$typed $previous", before.correct(typed, previous).autoCorrection, ru.correct(typed, previous).autoCorrection)
            }
        }
        assertNull(ru.correct("недоплачивало").autoCorrection)
    }

    @Test
    fun `a misspelling the dictionary held is put right`() {
        assertFalse(ru.isKnown("говоритс"))
        assertEquals("говорите", ru.correct("говоритс", "вы").autoCorrection)
    }
}
