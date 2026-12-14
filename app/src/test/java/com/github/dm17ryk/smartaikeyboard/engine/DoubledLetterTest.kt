package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One of two identical letters typed once ("корекция" for "коррекция", #403): the word put right
 * on its own is put right after a word before it as well.
 */
class DoubledLetterTest {

    private val ru = TestData.corrector("ru")
    private val en = TestData.corrector("en")

    private fun assertAuto(c: Corrector, expected: String?, typed: String, previous: String? = null) {
        val r = c.correct(typed, previous)
        assertEquals("$previous $typed: $r", expected, r.autoCorrection)
    }

    @Test
    fun `a doubled letter typed once is put right after a word before it (#403)`() {
        // Kept as typed before #403 after each of these: the word before took less off the
        // unknown word than off the dictionary word.
        for (previous in listOf(BigramModel.START, "и", "это", "нужна", "без")) {
            assertAuto(ru, "коррекция", "корекция", previous)
        }
        for (previous in listOf("нужна", "без")) assertAuto(ru, "классный", "класный", previous)
    }

    @Test
    fun `a doubled letter typed once is put right in Russian and English`() {
        for (previous in listOf(null, BigramModel.START, "и", "это")) {
            assertAuto(ru, "коллекция", "колекция", previous)
            assertAuto(ru, "программа", "програма", previous)
        }
        for (previous in listOf(null, BigramModel.START, "it", "the")) {
            assertAuto(en, "occurred", "ocurred", previous)
            assertAuto(en, "beginning", "begining", previous)
            assertAuto(en, "coming", "comming", previous) // a letter doubled by mistake
        }
    }

    @Test
    fun `an unknown word whose neighbour is no doubled letter keeps its weight after a word`() {
        // "мешала" is one key away (г for ш), not a doubled letter typed once: after a word the
        // unknown word keeps its usual share of the context, and stays.
        for (previous in listOf(BigramModel.START, "и", "это")) assertAuto(ru, null, "мегала", previous)
        assertAuto(ru, null, "виспер", "и") // "виппер": с for п, not a п typed once
    }

    @Test
    fun `a doubled letter typed once stays in a close call with another word (#403)`() {
        // After "и", "красный" (л for р, two keys away) scores within the auto margin of "классный":
        // "и красный" is a common pair. Two dictionary words that close are a close call, and the
        // word is kept as typed, with "классный" first in the strip.
        val r = ru.correct("класный", "и")
        assertEquals(r.toString(), null, r.autoCorrection)
        assertEquals(r.toString(), "классный", r.suggestions.first().text)
    }

    @Test
    fun `a doubled letter typed once is told from other slips in any script`() {
        assertTrue(Corrector.isDoubledLetterTypedOnce("корекция", "коррекция"))
        assertTrue(Corrector.isDoubledLetterTypedOnce("ocurred", "occurred"))
        assertTrue(Corrector.isDoubledLetterTypedOnce("חוית", "חווית"))
        assertTrue(Corrector.isDoubledLetterTypedOnce("tomorow", "tomorrow"))
        assertFalse(Corrector.isDoubledLetterTypedOnce("мегала", "мешала")) // a key typed for another
        assertFalse(Corrector.isDoubledLetterTypedOnce("корекци", "коррекция")) // two letters missing
        assertFalse(Corrector.isDoubledLetterTypedOnce("слово", "словао")) // a single letter missing
        assertFalse(Corrector.isDoubledLetterTypedOnce("comming", "coming")) // the other way round
    }
}
