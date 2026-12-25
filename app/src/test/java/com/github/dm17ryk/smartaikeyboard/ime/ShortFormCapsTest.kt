package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import java.io.BufferedReader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Auto caps after a short form (#801): Shift stays off only after the forms a lower-case word follows far more
 * often than a capital one (marked " ~" in the language's list: "тыс.", "напр.", "approx."); after every other
 * form, "др.", "и пр.", "etc.", "Mrs." and the names and titles included, it goes on as after any period.
 * The list is the language's ([Corrector.lowerFollowsShortForm]); without one the answers are the old ones.
 */
class ShortFormCapsTest {
    private val sentences = 0x4000
    private val ru = TestData.corrector("ru", abbreviations = TestData.abbreviations("ru"), withNames = true)
    private val en = TestData.corrector("en", abbreviations = TestData.abbreviations("en"), withNames = true)
    private val he = TestData.corrector("he", abbreviations = TestData.abbreviations("he"), withNames = true)

    private fun caps(c: Corrector?, text: String, whole: Boolean = true): Int? =
        capsModeBefore(text, whole, sentences, c?.let { { w: String, own: Boolean -> it.lowerFollowsShortForm(w, own) } })

    @Test
    fun `Shift stays off after a short form a lower-case word follows`() {
        for (text in listOf("Яблоки, груши, 5 тыс. ", "см. напр. ", "из 3 млн. ", "акад. ", "Он родился в обл. ")) assertEquals(text, 0, caps(ru, text))
        for (text in listOf("It costs approx. ", "approx. ", "the avg. ", "the dept. ", "Acme inc. ")) assertEquals(text, 0, caps(en, text))
    }

    @Test
    fun `Shift goes on after the other short forms, though they stay as typed`() {
        for (text in listOf("Яблоки, груши и др. ", "Это и пр. ", "ул. ", "проф. ", "Св. ", "кг. ", "Он живёт на кв. ", "Мы ушли до. ")) {
            assertEquals(text, sentences, caps(ru, text))
        }
        for (text in listOf("Dear Mrs. ", "and so on, etc. ", "Rev. ", "We went home. ", "See ref. ")) assertEquals(text, sentences, caps(en, text))
    }

    @Test
    fun `a form marked as a capital one counts only as written with its capital`() {
        assertEquals(0, caps(en, "Main Blvd. "))
        assertEquals(sentences, caps(en, "main blvd. "))
    }

    @Test
    fun `Hebrew has no capitals, so the list changes nothing there`() {
        // Its short forms (עמ., וכו.) stay as typed, but no capital is due after any of them.
        for (text in listOf("שלום. ", "עמ. ", "וכו. ", "דר. ")) assertEquals(text, caps(null, text), caps(he, text))
    }

    @Test
    fun `without a list the answers are the old ones`() {
        assertEquals(sentences, caps(null, "5 тыс. "))
        assertEquals(sentences, capsModeBefore("approx. ", whole = true, reqModes = sentences))
        assertEquals(0, capsModeBefore("e.g. ", whole = true, reqModes = sentences))
    }

    @Test
    fun `a period in the word and the start of a text are still read as before`() {
        assertEquals(0, caps(en, "e.g. "))
        assertEquals(0, caps(ru, "т.е. "))
        assertEquals(0x2000, caps(ru, "   "))
        assertEquals(sentences, caps(ru, "Привет! "))
    }

    @Test
    fun `a window cut in the middle of a word is not judged from a part of it`() {
        assertNull(caps(ru, "тыс. ", whole = false))
        assertEquals(0, caps(ru, "и тыс. ", whole = false))
    }

    @Test
    fun `the cursor taken back into the text reads what stands before it`() {
        val text = CursorText().also { it.lowerAfterShortForm = { w, own -> ru.lowerFollowsShortForm(w, own) } }
        assertEquals(0, text.capsMode(sentences, { "их было 5 тыс. ".takeLast(it) }, { 7 }))
        assertEquals(sentences, text.capsMode(sentences, { "яблоки и др. ".takeLast(it) }, { 7 }))
        assertEquals(sentences, text.capsMode(sentences, { "яблоки. ".takeLast(it) }, { 7 }))
    }

    @Test
    fun `a text with no list at the cursor asks the editor as before`() {
        assertEquals(sentences, CursorText().capsMode(sentences, { "5 тыс. ".takeLast(it) }, { 7 }))
    }

    @Test
    fun `the Translate panel follows the same list`() {
        val lower = { w: String, own: Boolean -> ru.lowerFollowsShortForm(w, own) }
        assertFalse(TranslateLogic.startsSentence("их было 5 тыс. ", lower))
        assertTrue(TranslateLogic.startsSentence("яблоки и др. ", lower))
        // A new line starts a sentence after any form, as in the field.
        assertTrue(TranslateLogic.startsSentence("их было 5 тыс.\n", lower))
        assertEquals(0x2000, caps(ru, "их было 5 тыс.\n"))
        assertTrue(TranslateLogic.startsSentence("5 тыс. "))
        assertTrue(TranslateLogic.startsSentence("Привет. ", lower))
    }

    @Test
    fun `the mark is read together with the others`() {
        val list = Abbreviations.load(BufferedReader(StringReader("Blvd. ^ ~\nкв. ? ~\nтыс. ~\nUSA\n")))
        assertEquals(setOf("Blvd.", "кв.", "тыс."), list.shortForms.map { it.form }.toSet())
        val blvd = list.shortForms.first { it.form == "Blvd." }
        assertTrue(blvd.capitalOnly && blvd.lowerAfter)
        // Only a form that stays lets Shift stay off: one only offered (" ?") is judged as before.
        val c = TestData.corrector("en", abbreviations = list, withNames = true)
        assertTrue(c.lowerFollowsShortForm("Blvd", true))
        assertFalse(c.lowerFollowsShortForm("blvd", false))
        assertFalse(c.lowerFollowsShortForm("кв", false))
    }
}
