package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Auto caps after a short form that stays as typed (#801): "и др. " and "approx. " do not turn Shift on,
 * as "e.g. " and "т.е. " never did. The list is the language's ([Corrector.keepsAtPeriod]); without one
 * the answers are the old ones.
 */
class ShortFormCapsTest {
    private val sentences = 0x4000
    private val ru = TestData.corrector("ru", abbreviations = TestData.abbreviations("ru"), withNames = true)
    private val en = TestData.corrector("en", abbreviations = TestData.abbreviations("en"), withNames = true)
    private val he = TestData.corrector("he", abbreviations = TestData.abbreviations("he"), withNames = true)

    private fun caps(c: com.github.dm17ryk.smartaikeyboard.engine.Corrector?, text: String, whole: Boolean = true): Int? =
        capsModeBefore(text, whole, sentences, c?.let { { w: String, own: Boolean -> it.keepsAtPeriod(w, own) } })

    @Test
    fun `a short form that stays leaves Shift off`() {
        assertEquals(0, caps(ru, "Яблоки, груши и др. "))
        assertEquals(0, caps(ru, "см. напр. "))
        assertEquals(0, caps(en, "It costs approx. "))
        assertEquals(0, caps(en, "approx. "))
    }

    @Test
    fun `a word that is no short form still starts a sentence`() {
        assertEquals(sentences, caps(ru, "Мы ушли до. "))
        assertEquals(sentences, caps(en, "We went home. "))
        assertEquals(sentences, caps(ru, "Привет. "))
    }

    @Test
    fun `a form that is only offered is judged as before`() {
        assertEquals(sentences, caps(ru, "Он живёт на кв. "))
        assertEquals(caps(null, "Он живёт на кв. "), caps(ru, "Он живёт на кв. "))
        assertEquals(sentences, caps(en, "See ref. "))
    }

    @Test
    fun `a form marked as a capital one counts only as written with its capital`() {
        assertEquals(0, caps(en, "Dear Mrs. "))
        assertEquals(sentences, caps(en, "Dear mrs. "))
        assertEquals(0, caps(ru, "святой Св. "))
    }

    @Test
    fun `Hebrew has no short form that stays and answers as before`() {
        assertEquals(caps(null, "שלום. "), caps(he, "שלום. "))
        assertEquals(caps(null, "דר. "), caps(he, "דר. "))
    }

    @Test
    fun `without a list the answers are the old ones`() {
        assertEquals(sentences, caps(null, "и др. "))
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
    fun `a short form after a window cut in the middle of a word is not judged from a part of it`() {
        // "др" could be the end of "..пордр."; the answer then waits for the editor's own.
        assertNull(caps(ru, "др. ", whole = false))
        assertEquals(0, caps(ru, "и др. ", whole = false))
    }

    @Test
    fun `the cursor taken back into the text reads what stands before it`() {
        val text = CursorText().also { it.keepsShortForm = { w, own -> ru.keepsAtPeriod(w, own) } }
        // "яблоки и др. | друзья" and, with the cursor back after "яблоки. ", a sentence start.
        assertEquals(0, text.capsMode(sentences, { "яблоки и др. ".takeLast(it) }, { 7 }))
        assertEquals(sentences, text.capsMode(sentences, { "яблоки. ".takeLast(it) }, { 7 }))
    }

    @Test
    fun `a text with no list at the cursor asks the editor as before`() {
        val text = CursorText()
        assertEquals(sentences, text.capsMode(sentences, { "и др. ".takeLast(it) }, { 7 }))
    }
}
