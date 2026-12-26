package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A form the corrector makes up for a known word (missingForms) is left out when it is a common word with one
 * spelling slip (#829): "несколька" is "несколько" written as heard, not a form the dictionary lacks, and it took
 * the place of the right word. A real form the dictionary lacks whose slip twins are rare ("перемешана") is still
 * made, and a form typed just as it is stays as typed.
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
