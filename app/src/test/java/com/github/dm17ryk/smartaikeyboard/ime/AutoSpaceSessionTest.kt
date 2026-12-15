package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The spaces the keyboard adds by itself can each be turned off or on (#40): after a comma (with ; ! ?),
 * after a period, after a picked suggestion. By default the keyboard types as before: a comma, ; ! and ?
 * typed right after a word get a space when the next letter comes, a period gets none, and a pick gets
 * its space at once. The same in English, Russian and Hebrew.
 */
class AutoSpaceSessionTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
    private class Editor : TextTarget {
        private val text = StringBuilder()
        private var composingStart = -1
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        /** Text the caller has selected: the next commit replaces it (the toolbar's Undo, #367). */
        var selected: IntRange? = null
        override fun commit(text: CharSequence) {
            clear()
            val range = selected
            selected = null
            if (range != null) this.text.replace(range.first, range.last + 1, text.toString()) else this.text.append(text)
        }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val en = TestData.corrector("en")
    private val ru = TestData.corrector("ru")
    private val he = TestData.corrector("he")

    /** Types [text] into [session], key by key, as the keyboard sends it: letters, Space, everything else a separator. */
    private fun typeInto(session: AutocorrectSession, text: String) {
        for (ch in text) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    private fun session(editor: Editor, c: Corrector, autoSpace: AutoSpace) =
        AutocorrectSession(editor) { c }.also { it.autoSpace = autoSpace }

    /** Types [text] into a fresh session over [c] with [autoSpace]; returns what the editor holds. */
    private fun type(c: Corrector, text: String, autoSpace: AutoSpace = AutoSpace()): String {
        val editor = Editor()
        typeInto(session(editor, c, autoSpace), text)
        return editor.toString()
    }

    // ------------------------------------------------------------------ the default: as before

    @Test
    fun `by default the switches are as the keyboard always typed`() {
        assertEquals(AutoSpace(afterComma = true, afterPeriod = false, afterPick = true), AutoSpace())
        assertEquals(AutoSpace(), AutocorrectSession(Editor()) { en }.autoSpace)
    }

    @Test
    fun `by default a comma, semicolon, ! and ? get a space at the next letter, in every language`() {
        assertEquals("yes, no", type(en, "yes,no"))
        assertEquals("да; нет", type(ru, "да;нет"))
        assertEquals("כן! לא", type(he, "כן!לא"))
        assertEquals("שלום? מה", type(he, "שלום?מה"))
    }

    @Test
    fun `by default a period gets no space`() {
        assertEquals("site.com", type(en, "site.com"))
        assertEquals("да.нет", type(ru, "да.нет"))
        assertEquals("כן.לא", type(he, "כן.לא"))
    }

    @Test
    fun `by default a picked suggestion gets its space at once`() {
        val editor = Editor()
        val s = session(editor, ru, AutoSpace())
        typeInto(s, "привкт")
        s.pick("привет")
        assertEquals("привет ", editor.toString())
        typeInto(s, ",")
        assertEquals("the comma still takes the space's place (#84)", "привет,", editor.toString())
    }

    // ------------------------------------------------------------------ after a comma

    @Test
    fun `with the comma switch off a comma, semicolon, ! and ? get no space, in every language`() {
        val off = AutoSpace(afterComma = false)
        assertEquals("yes,no", type(en, "yes,no", off))
        assertEquals("да;нет", type(ru, "да;нет", off))
        assertEquals("כן!לא", type(he, "כן!לא", off))
        assertEquals("שלום?מה", type(he, "שלום?מה", off))
    }

    @Test
    fun `with the comma switch off a space typed before a comma still moves after it`() {
        assertEquals("yes, no", type(en, "yes , no", AutoSpace(afterComma = false)))
    }

    // ------------------------------------------------------------------ after a period

    @Test
    fun `with the period switch on a period after a word gets a space at the next letter, in every language`() {
        val on = AutoSpace(afterPeriod = true)
        assertEquals("Yes. no", type(en, "Yes.no", on))
        assertEquals("Да. нет", type(ru, "Да.нет", on))
        assertEquals("כן. לא", type(he, "כן.לא", on))
    }

    @Test
    fun `with the period switch on numbers stay whole`() {
        val on = AutoSpace(afterPeriod = true)
        assertEquals("3.5", type(en, "3.5", on))
        assertEquals("pi 3.14", type(en, "pi 3.14", on))
    }

    @Test
    fun `the period switch leaves the comma alone and the other way round`() {
        assertEquals("yes, no. ok", type(en, "yes,no.ok", AutoSpace(afterPeriod = true)))
        assertEquals("yes,no. ok", type(en, "yes,no.ok", AutoSpace(afterComma = false, afterPeriod = true)))
    }

    @Test
    fun `a word corrected at a period stays corrected when the period gets its space`() {
        // Glued, a letter after "the." makes it an address and puts back "teh" (#370, #411); with a space
        // it is the next sentence.
        assertEquals("the.", type(en, "teh."))
        assertEquals("teh.next", type(en, "teh.next"))
        assertEquals("the. next", type(en, "teh.next", AutoSpace(afterPeriod = true)))
    }

    @Test
    fun `no space is added where correction is off`() {
        val editor = Editor()
        val s = session(editor, en, AutoSpace(afterPeriod = true))
        s.correctionEnabled = false
        typeInto(s, "name.surname,x")
        assertEquals("name.surname,x", editor.toString())
    }

    @Test
    fun `the space due after a period is told for the capital of the next sentence`() {
        val editor = Editor()
        val s = session(editor, en, AutoSpace(afterPeriod = true))
        typeInto(s, "Yes.")
        assertTrue(s.spaceDueAfterPeriod)
        typeInto(s, "n")
        assertFalse("the space is in", s.spaceDueAfterPeriod)
        typeInto(s, "o,")
        assertFalse("a comma starts no sentence", s.spaceDueAfterPeriod)

        val before = Editor()
        val asBefore = session(before, en, AutoSpace())
        typeInto(asBefore, "Yes.")
        assertFalse("no space is due by default", asBefore.spaceDueAfterPeriod)
    }

    @Test
    fun `a field change while a period space is due drops it`() {
        val editor = Editor()
        val s = session(editor, en, AutoSpace(afterPeriod = true))
        typeInto(s, "Yes.")
        assertTrue(s.spaceDueAfterPeriod)
        s.reset() // the field changed or started again (onStartInput)
        assertFalse(s.spaceDueAfterPeriod)
        typeInto(s, "n")
        assertEquals("no space comes after the reset", "Yes.n", editor.toString())
    }

    @Test
    fun `backspace right after a period that waits for its space deletes it, and no space comes`() {
        val editor = Editor()
        val s = session(editor, en, AutoSpace(afterPeriod = true))
        typeInto(s, "No.")
        s.onBackspace { editor.deleteBefore(1) }
        assertEquals("No", editor.toString())
        assertFalse(s.spaceDueAfterPeriod)
        typeInto(s, "w")
        assertEquals("the letter goes on the word", "Now", editor.toString())
        typeInto(s, ".n")
        assertEquals("a new period gets its space again", "Now. n", editor.toString())
    }

    @Test
    fun `undo of a correction while a period space is due drops the space`() {
        val editor = Editor()
        val s = session(editor, en, AutoSpace(afterPeriod = true))
        typeInto(s, "teh.")
        assertEquals("the.", editor.toString())
        assertTrue(s.spaceDueAfterPeriod)
        assertEquals("the" to "teh", s.correctionToTakeBack)
        editor.selected = 0 until 3 // the caller selects what the correction put in
        assertTrue(s.undoCorrection())
        assertEquals("teh.", editor.toString())
        assertFalse("the space is no longer due", s.spaceDueAfterPeriod)
    }

    // ------------------------------------------------------------------ after a picked suggestion

    @Test
    fun `with the pick switch off a picked word goes in alone, ready for punctuation`() {
        val editor = Editor()
        val s = session(editor, ru, AutoSpace(afterPick = false))
        typeInto(s, "привкт")
        s.pick("привет")
        assertEquals("привет", editor.toString())
        typeInto(s, ",как")
        assertEquals("привет, как", editor.toString())
    }

    @Test
    fun `with the pick switch off a space after the pick is a plain space, the word kept as picked`() {
        val editor = Editor()
        val s = session(editor, en, AutoSpace(afterPick = false))
        typeInto(s, "qwz")
        s.pick("qwz")
        typeInto(s, " ")
        assertEquals("qwz ", editor.toString())
    }

    @Test
    fun `with the pick switch off a Hebrew pick goes in alone`() {
        val editor = Editor()
        val s = session(editor, he, AutoSpace(afterPick = false))
        typeInto(s, "שלומ")
        s.pick("שלום")
        assertEquals("שלום", editor.toString())
        typeInto(s, ".")
        assertEquals("שלום.", editor.toString())
    }

    @Test
    fun `with the pick switch off a phrase or an emoji tapped in the suggestions goes in alone`() {
        val phrase = Editor()
        val s = session(phrase, en, AutoSpace(afterPick = false))
        typeInto(s, "good")
        s.replaceWord("good morning")
        assertEquals("good morning", phrase.toString())

        val code = Editor()
        val c = session(code, en, AutoSpace(afterPick = false))
        typeInto(c, ":rose")
        assertTrue(c.replaceEmojiCode("🌹"))
        assertEquals("🌹", code.toString())
    }

    @Test
    fun `by default a phrase or an emoji tapped in the suggestions gets its space`() {
        val phrase = Editor()
        val s = session(phrase, en, AutoSpace())
        typeInto(s, "good")
        s.replaceWord("good morning")
        assertEquals("good morning ", phrase.toString())

        val code = Editor()
        val c = session(code, en, AutoSpace())
        typeInto(c, ":rose")
        assertTrue(c.replaceEmojiCode("🌹"))
        assertEquals("🌹 ", code.toString())
    }
}
