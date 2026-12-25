package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Words of the 2026-12-24 Russian log the dictionary lacked (#802): "будильники" was split into
 * "будильник и", "халопы" and "Тролинг" stayed, "проэкт" counted as a word. The forms come from
 * tools/dict_paradigms seeds; a missed space before a one-letter word is still read ("домаи").
 */
class LogWordsTest {
    private val ru = TestData.corrector("ru", withAbbreviations = true, withNames = true)
    private val contexts = listOf(null, BigramModel.START, "мои")

    @Test
    fun `the words of the log are known`() {
        val lexicon = TestData.lexicon("ru")
        val missing = listOf(
            "будильники", "холопы", "отрывкам", "троллинг", "нажарил", "чипсиков", "пранк", "отрисовывает",
        ).filterNot(lexicon::contains)
        assertTrue("not in ru.txt: $missing", missing.isEmpty())
        assertTrue("проэкт is a misspelling, no word", !lexicon.contains("проэкт"))
    }

    @Test
    fun `a plural typed right stays, not split`() {
        for (previous in contexts) {
            assertNull("$previous будильники", ru.correct("будильники", previous).autoCorrection)
            assertNull("$previous отрывкам", ru.correct("отрывкам", previous).autoCorrection)
            assertNull("$previous троллинг", ru.correct("троллинг", previous).autoCorrection)
        }
    }

    @Test
    fun `a slip in the new words is offered the word`() {
        for (previous in contexts) {
            assertEquals("$previous халопы", "холопы", ru.correct("халопы", previous).suggestions.first().text)
            assertEquals("$previous Тролинг", "Троллинг", ru.correct("Тролинг", previous).suggestions.first().text)
        }
    }

    @Test
    fun `проэкт and прожкт become проект`() {
        for (previous in contexts) {
            assertEquals("$previous проэкт", "проект", ru.correct("проэкт", previous).autoCorrection)
            assertEquals("$previous прожкт", "проект", ru.correct("прожкт", previous).autoCorrection)
        }
    }

    @Test
    fun `the forms of проэкт become the forms of проект`() {
        for (ending in listOf("а", "у", "ом", "е", "ы", "ов", "ам", "ами", "ах")) for (previous in contexts) {
            assertEquals("$previous проэкт$ending", "проект$ending", ru.correct("проэкт$ending", previous).autoCorrection)
        }
    }

    @Test
    fun `a real missed space before a one-letter word is still read`() {
        for (previous in contexts + "и") assertEquals("$previous домаи", "дома и", ru.correct("домаи", previous).autoCorrection)
    }
}
